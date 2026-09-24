package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

/**
 * Checks the LLM profile map in application.yml (docs/04): LEADLENS_LLM_PROFILE selects the Ollama models through
 * nested property placeholders, without code changes.
 */
class LlmProfileConfigTest {

    private static final String CHAT_MODEL = "spring.ai.ollama.chat.model";
    private static final String EMBEDDING_MODEL = "spring.ai.ollama.embedding.model";

    private MockEnvironment environment;

    @BeforeEach
    void loadSharedApplicationYml() throws IOException {
        // MockEnvironment has no OS environment variables, so a LEADLENS_LLM_PROFILE set on the machine cannot leak in.
        environment = new MockEnvironment();
        List<PropertySource<?>> documents =
                new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml"));
        documents.stream()
                .filter(document -> !document.containsProperty("spring.config.activate.on-profile"))
                .forEach(document -> environment.getPropertySources().addLast(document));
    }

    @Test
    void chatModel_noProfileSet_defaultsToSmallProfile() {
        assertThat(environment.getProperty(CHAT_MODEL)).isEqualTo("qwen3.5:2b-q4_K_M");
        assertThat(environment.getProperty(EMBEDDING_MODEL)).isEqualTo("nomic-embed-text");
    }

    @ParameterizedTest
    @CsvSource({"tiny, qwen3.5:0.8b", "small, qwen3.5:2b-q4_K_M", "medium, qwen3.5:4b", "large, qwen3.5:9b"})
    void chatModel_profileSet_switchesModel(String profile, String expectedModel) {
        environment.setProperty("LEADLENS_LLM_PROFILE", profile);

        assertThat(environment.getProperty(CHAT_MODEL)).isEqualTo(expectedModel);
    }

    @ParameterizedTest
    @ValueSource(strings = {"tiny", "small", "medium", "large"})
    void embeddingModel_anyOllamaProfile_staysNomicBecauseSchemaIs768d(String profile) {
        environment.setProperty("LEADLENS_LLM_PROFILE", profile);

        assertThat(environment.getProperty(EMBEDDING_MODEL)).isEqualTo("nomic-embed-text");
    }

    @Test
    void chatModel_unknownProfile_failsFast() {
        environment.setProperty("LEADLENS_LLM_PROFILE", "huge");

        assertThatThrownBy(() -> environment.getProperty(CHAT_MODEL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("leadlens.llm.profiles.huge.chat-model");
    }
}
