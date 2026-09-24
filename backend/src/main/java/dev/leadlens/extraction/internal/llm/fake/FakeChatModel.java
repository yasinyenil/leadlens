package dev.leadlens.extraction.internal.llm.fake;

import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

/**
 * Deterministic {@link ChatModel} for CI, e2e and cloud sessions, where Ollama never exists (CLAUDE.md).
 *
 * <p>Tests queue answers with {@link #enqueue(String)} or {@link #failNext(RuntimeException)}. When the queue is empty,
 * {@code defaultResponse} is returned, so an e2e run needs no setup.
 */
public class FakeChatModel implements ChatModel {

    private final Deque<Object> responses = new ConcurrentLinkedDeque<>();
    private final Deque<String> receivedPrompts = new ConcurrentLinkedDeque<>();
    private final String defaultResponse;

    public FakeChatModel(String defaultResponse) {
        this.defaultResponse = defaultResponse;
    }

    /** Queues the next answer. JSON when the caller asks for structured output. */
    public void enqueue(String response) {
        responses.addLast(response);
    }

    /** Queues a failure, to exercise the error path. */
    public void failNext(RuntimeException failure) {
        responses.addLast(failure);
    }

    public void reset() {
        responses.clear();
        receivedPrompts.clear();
    }

    /** Prompts seen so far, so tests can assert what was sent. */
    public List<String> receivedPrompts() {
        return List.copyOf(receivedPrompts);
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        receivedPrompts.addLast(prompt.getContents());
        Object next = responses.pollFirst();
        if (next instanceof RuntimeException failure) {
            throw failure;
        }
        String content = next instanceof String text ? text : defaultResponse;
        return new ChatResponse(List.of(new Generation(new AssistantMessage(content), ChatGenerationMetadata.NULL)));
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        return Flux.just(call(prompt));
    }
}
