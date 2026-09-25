package dev.leadlens.extraction;

import java.util.List;

/**
 * The outcome of reading one page (docs/09).
 *
 * @param candidate what survived validation
 * @param usedLlm false when the rules alone were enough, or when the model could not be reached
 * @param validationErrors fields the model returned that could not be confirmed in the text; they were dropped and
 *     are logged to {@code llm_call.validation_errors} (docs/09 §2)
 */
public record ExtractionResult(OrganizationCandidate candidate, boolean usedLlm, List<String> validationErrors) {

    public ExtractionResult {
        validationErrors = List.copyOf(validationErrors);
    }
}
