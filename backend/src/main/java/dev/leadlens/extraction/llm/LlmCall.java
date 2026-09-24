package dev.leadlens.extraction.llm;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One request to the LLM. {@code record} ≈ a C# {@code record}: immutable, with generated constructor, accessors,
 * {@code equals} and {@code toString}.
 *
 * @param purpose why we call the model, e.g. "extract-org" — stored in {@code llm_call.purpose}
 * @param promptVersion versioned prompt id, e.g. "extract-org@v1" (docs/09 §2)
 * @param systemText optional system prompt
 * @param userText the user prompt, usually cleaned document text plus rule hints
 * @param rawDocumentId the document this call is about, for provenance. May be null for non-document calls such as
 *     keyword expansion
 */
public record LlmCall(
        String purpose,
        String promptVersion,
        @Nullable String systemText,
        String userText,
        @Nullable UUID rawDocumentId) {

    /** Compact constructor ≈ validating inside a C# record's primary constructor body. */
    public LlmCall {
        requireText(purpose, "purpose");
        requireText(promptVersion, "promptVersion");
        requireText(userText, "userText");
    }

    public static LlmCall of(String purpose, String promptVersion, String userText) {
        return new LlmCall(purpose, promptVersion, null, userText, null);
    }

    public LlmCall withSystemText(String system) {
        return new LlmCall(purpose, promptVersion, system, userText, rawDocumentId);
    }

    public LlmCall forRawDocument(UUID id) {
        return new LlmCall(purpose, promptVersion, systemText, userText, id);
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
    }
}
