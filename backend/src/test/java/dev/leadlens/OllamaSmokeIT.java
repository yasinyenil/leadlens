package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;

import dev.leadlens.extraction.llm.LlmCall;
import dev.leadlens.extraction.llm.LlmGateway;
import dev.leadlens.extraction.llm.LlmStatus;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * The S0-07 manual check, as a repeatable test: {@code ./gradlew llmSmoke} on the PC, with Ollama running.
 *
 * <p>Tagged {@code llm}, so it never runs in {@code test}, {@code integrationTest} or CI — Ollama does not exist there
 * (CLAUDE.md). It overrides the test profile's fake models with the real {@code small} profile.
 */
@Tag("llm")
@SpringBootTest(properties = "leadlens.llm.profile=small")
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class OllamaSmokeIT {

    private final LlmGateway gateway;
    private final JdbcTemplate jdbc;

    OllamaSmokeIT(LlmGateway gateway, JdbcTemplate jdbc) {
        this.gateway = gateway;
        this.jdbc = jdbc;
    }

    @Test
    void status_realOllama_isAvailableAndKnowsTheConfiguredModels() {
        LlmStatus status = gateway.status();

        assertThat(status.available())
                .as("Ollama reachable at LEADLENS_OLLAMA_BASE_URL")
                .isTrue();
        assertThat(status.profile()).isEqualTo("small");
        assertThat(status.installedModels())
                .as("pull the models from docs/05 first")
                .anyMatch(model -> model.startsWith(status.chatModel()))
                .anyMatch(model -> model.startsWith(status.embeddingModel()));
    }

    @Test
    void text_realOllama_answersAndIsLogged() {
        String answer = gateway.text(LlmCall.of(
                "smoke", "smoke@v1", "Antworte mit genau einem Wort: Wie heisst die Hauptstadt von Deutschland?"));

        assertThat(answer).containsIgnoringCase("Berlin");

        Integer logged =
                jdbc.queryForObject("select count(*) from llm_call where purpose = 'smoke' and success", Integer.class);
        assertThat(logged).isPositive();
    }

    @Test
    void structured_realOllama_returnsAParsedRecord() {
        Company company = gateway.structured(
                LlmCall.of(
                                "smoke-structured",
                                "smoke@v1",
                                "Extrahiere Firmenname und Stadt: 'Muster Logistik GmbH, Bahnstr. 4, 47800 Krefeld'")
                        .withSystemText("Du extrahierst Firmendaten. Antworte nur mit JSON."),
                Company.class);

        assertThat(company.city()).containsIgnoringCase("Krefeld");
        assertThat(company.legalName()).containsIgnoringCase("Muster");
    }

    @Test
    void embed_realOllama_returnsTheSchemaDimension() {
        float[] embedding = gateway.embed("Muster Logistik GmbH, Lagerhalle in Krefeld");

        assertThat(embedding).hasSize(768);
    }

    record Company(String legalName, String city) {}
}
