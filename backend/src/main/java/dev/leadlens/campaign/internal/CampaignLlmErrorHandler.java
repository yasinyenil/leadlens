package dev.leadlens.campaign.internal;

import dev.leadlens.extraction.llm.LlmException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Keyword expansion (S1-11) and taxonomy proposals (S2-03) wait for the local model. When it is down that is not the
 * client's fault, and retrying later can work: 503 rather than 500. Scoped to this package's controllers, because
 * {@code shared} cannot know about {@code extraction}. ≈ an exception filter registered for one area.
 */
@RestControllerAdvice(basePackageClasses = CampaignLlmErrorHandler.class)
class CampaignLlmErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(CampaignLlmErrorHandler.class);

    @ExceptionHandler(LlmException.class)
    ProblemDetail handleLlmUnavailable(LlmException exception) {
        log.warn("The language model did not answer: {}", exception.getMessage());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE, "The language model is not reachable right now");
        problem.setTitle("LLM unavailable");
        return problem;
    }
}
