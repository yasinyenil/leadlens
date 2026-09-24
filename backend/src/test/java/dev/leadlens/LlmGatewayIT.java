package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.leadlens.extraction.internal.llm.fake.FakeChatModel;
import dev.leadlens.extraction.llm.LlmCall;
import dev.leadlens.extraction.llm.LlmException;
import dev.leadlens.extraction.llm.LlmGateway;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * S0-07 end to end with the fake models: calls go through the gateway and land in the {@code llm_call} table, and
 * {@code /api/v1/system/llm} reports the profile.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class LlmGatewayIT {

    private final LlmGateway gateway;
    private final FakeChatModel chatModel;
    private final JdbcTemplate jdbc;
    private final MockMvcTester mvc;

    LlmGatewayIT(LlmGateway gateway, FakeChatModel chatModel, JdbcTemplate jdbc, MockMvcTester mvc) {
        this.gateway = gateway;
        this.chatModel = chatModel;
        this.jdbc = jdbc;
        this.mvc = mvc;
    }

    @AfterEach
    void cleanUp() {
        chatModel.reset();
        jdbc.update("delete from llm_call");
    }

    @Test
    void text_successfulCall_isLoggedToLlmCall() {
        chatModel.enqueue("Guten Tag");

        String answer = gateway.text(LlmCall.of("smoke", "smoke@v1", "Sag Hallo auf Deutsch"));

        assertThat(answer).isEqualTo("Guten Tag");
        Map<String, Object> row =
                jdbc.queryForMap("select purpose, model, prompt_version, success, latency_ms from llm_call");
        assertThat(row)
                .containsEntry("purpose", "smoke")
                .containsEntry("model", "fake")
                .containsEntry("prompt_version", "smoke@v1")
                .containsEntry("success", true);
        assertThat((Integer) row.get("latency_ms")).isNotNegative();
    }

    @Test
    void text_failedCall_isLoggedWithTheError() {
        chatModel.failNext(new IllegalStateException("ollama unreachable"));

        assertThatThrownBy(() -> gateway.text(LlmCall.of("smoke", "smoke@v1", "Sag Hallo")))
                .isInstanceOf(LlmException.class);

        Map<String, Object> row = jdbc.queryForMap("select success, validation_errors::text from llm_call");
        assertThat(row).containsEntry("success", false);
        assertThat(row.get("validation_errors").toString()).contains("ollama unreachable");
    }

    @Test
    void embed_fakeModel_storesA768DimensionVector() {
        float[] embedding = gateway.embed("Muster Logistik GmbH, Krefeld");

        assertThat(embedding).hasSize(768);
        // the vector fits the schema column, which is what S2-04 will rely on
        jdbc.update(
                "insert into organization (id, name, name_normalized, embedding) values (?, 'Muster', 'muster', ?::vector)",
                dev.leadlens.shared.Uuids.v7(),
                toVectorLiteral(embedding));
        assertThat(jdbc.queryForObject("select count(*) from organization where embedding is not null", Integer.class))
                .isEqualTo(1);
        jdbc.update("delete from organization");
    }

    @Test
    @WithMockUser
    void systemLlmEndpoint_fakeProfile_reportsAvailable() {
        assertThat(mvc.get().uri("/api/v1/system/llm"))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.profile")
                .isEqualTo("fake");
    }

    private static String toVectorLiteral(float[] embedding) {
        StringBuilder literal = new StringBuilder("[");
        for (int i = 0; i < embedding.length; i++) {
            literal.append(i == 0 ? "" : ",").append(embedding[i]);
        }
        return literal.append("]").toString();
    }
}
