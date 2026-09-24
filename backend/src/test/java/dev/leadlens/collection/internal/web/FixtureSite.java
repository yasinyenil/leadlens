package dev.leadlens.collection.internal.web;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * The local company website the crawler tests run against: five pages from
 * {@code src/test/resources/fixtures/website}, served by WireMock. No internet, no real company.
 */
final class FixtureSite implements AutoCloseable {

    private static final Map<String, String> PAGES = Map.of(
            "/", "index.html",
            "/impressum", "impressum.html",
            "/kontakt", "kontakt.html",
            "/ueber-uns", "ueber-uns.html",
            "/karriere", "karriere.html");

    private final WireMockServer server;

    private FixtureSite(WireMockServer server) {
        this.server = server;
    }

    static FixtureSite start() {
        WireMockServer server =
                new WireMockServer(WireMockConfiguration.options().dynamicPort());
        server.start();
        server.stubFor(get(urlEqualTo("/robots.txt"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/plain")
                        .withBody("User-agent: *\nDisallow: /intern\nAllow: /\n")));
        PAGES.forEach((path, file) -> server.stubFor(get(urlEqualTo(path))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/html; charset=UTF-8")
                        .withBody(read(file)))));
        return new FixtureSite(server);
    }

    WireMockServer server() {
        return server;
    }

    URI seed() {
        return URI.create("http://localhost:" + server.port() + "/");
    }

    URI url(String path) {
        return URI.create("http://localhost:" + server.port() + path);
    }

    @Override
    public void close() {
        server.stop();
    }

    private static String read(String file) {
        try (var in = FixtureSite.class.getResourceAsStream("/fixtures/website/" + file)) {
            if (in == null) {
                throw new IllegalStateException("Missing fixture " + file);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
