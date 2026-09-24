package dev.leadlens.extraction.llm;

/** The LLM was unreachable, timed out, or returned something unusable. */
public class LlmException extends RuntimeException {

    public LlmException(String message, Throwable cause) {
        super(message, cause);
    }

    public LlmException(String message) {
        super(message);
    }
}
