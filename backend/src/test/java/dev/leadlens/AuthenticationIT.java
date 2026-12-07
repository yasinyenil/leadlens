package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * S0-05 over real HTTP (ADR-0009): session cookie, CSRF cookie plus header, and the public health endpoint.
 *
 * <p>MockMvc cannot be used here: it has no servlet container, so it never emits a JSESSIONID cookie. A cookie-aware
 * {@link HttpClient} behaves like the browser does.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class AuthenticationIT {

    private static final String USERNAME = "operator";
    private static final String PASSWORD = "correct-horse-battery";

    /** Hashing here beats a hard-coded hash nobody can verify by reading. Cost 4 keeps the test fast. */
    @DynamicPropertySource
    static void adminCredentials(DynamicPropertyRegistry registry) {
        registry.add("leadlens.admin.username", () -> USERNAME);
        registry.add("leadlens.admin.password-hash", () -> new BCryptPasswordEncoder(4).encode(PASSWORD));
    }

    private final String baseUrl;
    private CookieManager cookies;
    private HttpClient http;

    AuthenticationIT(@Value("${local.server.port}") int port) {
        this.baseUrl = "http://localhost:" + port;
    }

    @BeforeEach
    void freshBrowser() {
        cookies = new CookieManager();
        CookieHandler.setDefault(cookies);
        http = HttpClient.newBuilder().cookieHandler(cookies).build();
    }

    @Test
    void health_anonymous_isPublic() throws Exception {
        assertThat(get("/actuator/health").statusCode()).isEqualTo(200);
    }

    @Test
    void api_anonymous_isUnauthorizedWithProblemDetail() throws Exception {
        HttpResponse<String> response = get("/api/v1/system/llm");

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValueSatisfying(type -> assertThat(type).contains("application/problem+json"));
    }

    @Test
    void anyRequest_beforeLogin_setsAnXsrfCookieTheSpaCanRead() throws Exception {
        get("/api/v1/auth/me");

        HttpCookie xsrf = cookie("XSRF-TOKEN").orElseThrow();
        assertThat(xsrf.isHttpOnly())
                .as("Angular reads it to send X-XSRF-TOKEN")
                .isFalse();
        assertThat(xsrf.getValue()).isNotBlank();
    }

    @Test
    void login_withoutCsrfHeader_isRejected() throws Exception {
        get("/api/v1/auth/me"); // obtains the XSRF cookie, but we do not echo it

        HttpResponse<String> response = post("/api/v1/auth/login", credentials(USERNAME, PASSWORD), false);

        // The caller is still anonymous, so the entry point answers 401 rather than 403. Either way: no session.
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(cookie("JSESSIONID")).isEmpty();
    }

    @Test
    void mutation_afterLoginButWithoutCsrfHeader_isForbidden() throws Exception {
        login(USERNAME, PASSWORD);

        HttpResponse<String> response = post("/api/v1/auth/logout", "", false);

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(get("/api/v1/auth/me").statusCode())
                .as("the session survives")
                .isEqualTo(200);
    }

    @Test
    void login_correctCredentials_startsASession() throws Exception {
        HttpResponse<String> response = login(USERNAME, PASSWORD);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body())
                .contains("\"username\":\"" + USERNAME + "\"")
                .contains("ROLE_ADMIN");
        assertThat(cookie("JSESSIONID")).isPresent();
    }

    @Test
    void login_wrongPassword_isUnauthorizedAndLeaksNothing() throws Exception {
        HttpResponse<String> response = login(USERNAME, "wrong-password");

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.body()).contains("Invalid username or password").doesNotContain("wrong-password");
        assertThat(cookie("JSESSIONID")).isEmpty();
    }

    @Test
    void me_afterLogin_returnsTheOperator() throws Exception {
        login(USERNAME, PASSWORD);

        HttpResponse<String> response = get("/api/v1/auth/me");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains(USERNAME);
    }

    @Test
    void protectedEndpoint_afterLogin_isAccessible() throws Exception {
        login(USERNAME, PASSWORD);

        assertThat(get("/api/v1/system/llm").statusCode()).isEqualTo(200);
    }

    @Test
    void logout_afterLogin_endsTheSession() throws Exception {
        login(USERNAME, PASSWORD);

        HttpResponse<String> logout = post("/api/v1/auth/logout", "", true);

        assertThat(logout.statusCode()).isEqualTo(204);
        assertThat(get("/api/v1/auth/me").statusCode()).isEqualTo(401);
    }

    @Test
    void login_newSession_getsANewSessionIdAgainstFixation() throws Exception {
        get("/api/v1/auth/me");
        Optional<String> before = cookie("JSESSIONID").map(HttpCookie::getValue);

        login(USERNAME, PASSWORD);

        assertThat(cookie("JSESSIONID").map(HttpCookie::getValue)).isPresent().isNotEqualTo(before);
    }

    @Test
    void login_tooManyFailuresFromOneClient_isLockedOutEvenWithTheRightPassword() throws Exception {
        // Its own client address (nginx passes it as X-Forwarded-For), so the lockout does not leak into other tests.
        String client = "203.0.113.7";
        for (int attempt = 0; attempt < 5; attempt++) {
            assertThat(loginFrom(client, USERNAME, "guess-" + attempt).statusCode())
                    .isEqualTo(401);
        }

        HttpResponse<String> locked = loginFrom(client, USERNAME, PASSWORD);

        assertThat(locked.statusCode()).isEqualTo(429);
        assertThat(locked.headers().firstValue("Retry-After")).isPresent();
        assertThat(loginFrom("203.0.113.8", USERNAME, PASSWORD).statusCode()).isEqualTo(200);
    }

    // --- helpers ---------------------------------------------------------------

    private HttpResponse<String> loginFrom(String clientAddress, String username, String password) throws Exception {
        get("/api/v1/auth/me");
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/auth/login"))
                .header("Content-Type", "application/json")
                .header("X-Forwarded-For", clientAddress)
                .POST(HttpRequest.BodyPublishers.ofString(credentials(username, password)));
        cookie("XSRF-TOKEN").ifPresent(token -> request.header("X-XSRF-TOKEN", token.getValue()));
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> login(String username, String password) throws Exception {
        get("/api/v1/auth/me"); // the browser's first call; hands us the XSRF cookie
        return post("/api/v1/auth/login", credentials(username, password), true);
    }

    private static String credentials(String username, String password) {
        return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return http.send(
                HttpRequest.newBuilder(URI.create(baseUrl + path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String body, boolean withCsrfHeader)
            throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (withCsrfHeader) {
            cookie("XSRF-TOKEN").ifPresent(token -> request.header("X-XSRF-TOKEN", token.getValue()));
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private Optional<HttpCookie> cookie(String name) {
        List<HttpCookie> stored = cookies.getCookieStore().getCookies();
        return stored.stream().filter(cookie -> cookie.getName().equals(name)).findFirst();
    }
}
