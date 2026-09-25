package dev.leadlens.extraction.internal.llm;

import dev.leadlens.extraction.llm.LlmCall;
import dev.leadlens.extraction.llm.LlmException;
import dev.leadlens.extraction.llm.LlmGateway;
import dev.leadlens.extraction.llm.LlmStatus;
import java.util.List;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Default {@link LlmGateway}: Spring AI {@code ChatClient} over Ollama, or over the fake models when the LLM profile is
 * {@code fake}. The read timeout (120 s, docs S0-07) is configured on the HTTP client in application.yml.
 */
@Component
class OllamaLlmGateway implements LlmGateway {

    private static final Logger log = LoggerFactory.getLogger(OllamaLlmGateway.class);

    private final ChatClient chatClient;
    private final EmbeddingModel embeddingModel;
    private final LlmCallLog callLog;
    private final LlmProperties properties;
    private final ObjectProvider<OllamaApi> ollamaApi;

    /**
     * docs/09 §2. Null with the fake profile, where there is no Ollama to configure. The ChatClient takes a
     * builder rather than built options and calls build() per request, so this is only read, never mutated.
     */
    private final OllamaChatOptions.@Nullable Builder chatOptions;

    OllamaLlmGateway(
            ChatModel chatModel,
            EmbeddingModel embeddingModel,
            LlmCallLog callLog,
            LlmProperties properties,
            ObjectProvider<OllamaApi> ollamaApi) {
        this.chatClient = ChatClient.create(chatModel);
        this.embeddingModel = embeddingModel;
        this.callLog = callLog;
        this.properties = properties;
        this.ollamaApi = ollamaApi;
        this.chatOptions = properties.isFake() ? null : extractionOptions();
    }

    @Override
    public <T> T structured(LlmCall call, Class<T> responseType) {
        return invoke(call, () -> prompt(call).call().entity(responseType));
    }

    @Override
    public String text(LlmCall call) {
        return invoke(call, () -> prompt(call).call().content());
    }

    @Override
    public float[] embed(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("text must not be blank");
        }
        LlmCall call = LlmCall.of("embed", "embed@v1", text);
        String model = properties.activeProfile().embeddingModel();
        long startedAt = System.nanoTime();
        try {
            float[] embedding = embeddingModel.embed(text);
            callLog.record(call, model, elapsedMs(startedAt), true, null, null, null);
            return embedding;
        } catch (RuntimeException e) {
            callLog.record(call, model, elapsedMs(startedAt), false, null, null, errorJson(e));
            throw new LlmException("Embedding failed with model " + model, e);
        }
    }

    @Override
    public void recordValidationErrors(LlmCall call, List<String> errors) {
        if (errors.isEmpty()) {
            return;
        }
        // Only the reason, never the value: a dropped field can be personal data (CLAUDE.md).
        String json = errors.stream()
                .map(error -> "\"" + error.replace("\"", "") + "\"")
                .collect(java.util.stream.Collectors.joining(",", "[", "]"));
        callLog.attachValidationErrors(call, json);
    }

    @Override
    public LlmStatus status() {
        LlmProperties.ModelProfile active = properties.activeProfile();
        OptionalDouble averageLatency = callLog.averageLatencyMsLast24h();
        long calls = callLog.countLast24h();

        if (properties.isFake()) {
            return new LlmStatus(
                    properties.profile(),
                    active.chatModel(),
                    active.embeddingModel(),
                    true,
                    List.of("fake"),
                    averageLatency.isPresent() ? averageLatency.getAsDouble() : null,
                    calls,
                    "fake models, no Ollama runtime");
        }

        try {
            OllamaApi api = ollamaApi.getObject();
            List<String> installed = api.listModels().models().stream()
                    .map(OllamaApi.Model::name)
                    .sorted()
                    .toList();
            return new LlmStatus(
                    properties.profile(),
                    active.chatModel(),
                    active.embeddingModel(),
                    true,
                    installed,
                    averageLatency.isPresent() ? averageLatency.getAsDouble() : null,
                    calls,
                    null);
        } catch (RuntimeException e) {
            log.warn("Ollama is not reachable", e);
            return new LlmStatus(
                    properties.profile(),
                    active.chatModel(),
                    active.embeddingModel(),
                    false,
                    List.of(),
                    averageLatency.isPresent() ? averageLatency.getAsDouble() : null,
                    calls,
                    e.getMessage());
        }
    }

    /**
     * The options docs/09 §2 prescribes. {@code disableThinking()} is the one that matters most here: qwen3.5 is a
     * reasoning model, and with thinking on it spends a minute or more talking to itself before the JSON, which on
     * 4 GB of VRAM runs straight into the read timeout.
     */
    private static OllamaChatOptions.Builder extractionOptions() {
        OllamaChatOptions.Builder builder = OllamaChatOptions.builder();
        builder.temperature(0.0d); // extraction is not a creative task
        builder.numCtx(8192);
        builder.numPredict(2048); // a bounded answer: the schema is small, a longer reply is a runaway
        builder.disableThinking();
        return builder;
    }

    private ChatClient.ChatClientRequestSpec prompt(LlmCall call) {
        ChatClient.ChatClientRequestSpec spec = chatClient.prompt().user(call.userText());
        if (chatOptions != null) {
            spec = spec.options(chatOptions);
        }
        return call.systemText() == null ? spec : spec.system(call.systemText());
    }

    /** Times the call, logs it to {@code llm_call} and turns any failure into an {@link LlmException}. */
    private <T> T invoke(LlmCall call, Supplier<T> operation) {
        String model = properties.activeProfile().chatModel();
        long startedAt = System.nanoTime();
        try {
            T result = operation.get();
            callLog.record(call, model, elapsedMs(startedAt), true, null, null, null);
            return result;
        } catch (RuntimeException e) {
            long latencyMs = elapsedMs(startedAt);
            callLog.record(call, model, latencyMs, false, null, null, errorJson(e));
            // purpose and prompt version only: the prompt itself may contain personal data (CLAUDE.md)
            log.warn(
                    "LLM call failed purpose={} prompt={} model={} after {} ms",
                    call.purpose(),
                    call.promptVersion(),
                    model,
                    latencyMs);
            throw new LlmException(
                    "LLM call '" + call.purpose() + "' failed with model " + model + ": " + e.getMessage(), e);
        }
    }

    private static long elapsedMs(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }

    private static String errorJson(RuntimeException e) {
        String message = String.valueOf(e.getMessage()).replace("\\", "\\\\").replace("\"", "\\\"");
        return "{\"error\":\"" + e.getClass().getSimpleName() + "\",\"message\":\"" + message + "\"}";
    }
}
