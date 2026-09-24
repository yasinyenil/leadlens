package dev.leadlens.extraction.llm;

/**
 * The only way into the local LLM (ADR-0004, ADR-0010). Every call is timed, logged to the {@code llm_call} table and
 * bounded by a timeout, so prompt cost and failures are always visible.
 *
 * <p>The gateway is stateless and knows nothing about campaigns or organizations: callers pass in everything the model
 * needs (ADR-0012).
 */
public interface LlmGateway {

    /**
     * Calls the chat model and converts its answer into {@code responseType} (a record), using Spring AI structured
     * output. ≈ deserializing a strongly typed response from an API client.
     *
     * @throws LlmException if the model is unreachable, times out or returns something unconvertible
     */
    <T> T structured(LlmCall call, Class<T> responseType);

    /**
     * Calls the chat model and returns its raw answer.
     *
     * @throws LlmException if the model is unreachable or times out
     */
    String text(LlmCall call);

    /**
     * Embeds a text with the configured embedding model. The result has 768 dimensions (docs/07).
     *
     * @throws LlmException if the model is unreachable or times out
     */
    float[] embed(String text);

    /** Current profile, models, Ollama reachability and recent latency, for {@code GET /api/v1/system/llm}. */
    LlmStatus status();
}
