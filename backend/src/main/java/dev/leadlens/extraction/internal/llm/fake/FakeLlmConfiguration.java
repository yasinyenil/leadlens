package dev.leadlens.extraction.internal.llm.fake;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Activated by {@code LEADLENS_LLM_PROFILE=fake} (docs/04). The Ollama beans still exist, so the fakes are
 * {@code @Primary} and win injection. ≈ replacing a registration in the DI container for one environment.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "leadlens.llm.profile", havingValue = "fake")
class FakeLlmConfiguration {

    /**
     * A complete but empty answer for the structured extraction call of docs/09 §2, so the conversion succeeds
     * without any test setup and the rules alone decide the outcome. Tests that want the model to say something
     * queue it with {@link FakeChatModel#enqueue(String)}.
     */
    private static final String DEFAULT_RESPONSE = """
            {"legalName": null, "legalForm": null, "address": null, "registerCourt": null,
             "registerNumber": null, "vatId": null, "managingDirectors": [], "phones": [],
             "emails": [], "shortDescription": null, "employeeRangeGuess": null,
             "isStaffingAgency": false}
            """;

    /** The embedding dimension is fixed by the vector(768) column in docs/07. */
    private static final int EMBEDDING_DIMENSIONS = 768;

    @Bean
    @Primary
    FakeChatModel fakeChatModel() {
        return new FakeChatModel(DEFAULT_RESPONSE);
    }

    @Bean
    @Primary
    FakeEmbeddingModel fakeEmbeddingModel() {
        return new FakeEmbeddingModel(EMBEDDING_DIMENSIONS);
    }
}
