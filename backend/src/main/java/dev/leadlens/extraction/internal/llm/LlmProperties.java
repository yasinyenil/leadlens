package dev.leadlens.extraction.internal.llm;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Binds the {@code leadlens.llm} block of application.yml (docs/04 profile map).
 * {@code @ConfigurationProperties} ≈ {@code services.Configure<T>(config.GetSection("leadlens:llm"))}.
 */
@ConfigurationProperties("leadlens.llm")
record LlmProperties(String profile, Map<String, ModelProfile> profiles) {

    record ModelProfile(String chatModel, String embeddingModel) {}

    static final String FAKE_PROFILE = "fake";

    ModelProfile activeProfile() {
        ModelProfile active = profiles.get(profile);
        if (active == null) {
            throw new IllegalStateException(
                    "Unknown LLM profile '" + profile + "'. Known profiles: " + profiles.keySet());
        }
        return active;
    }

    boolean isFake() {
        return FAKE_PROFILE.equals(profile);
    }
}
