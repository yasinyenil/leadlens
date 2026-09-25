package dev.leadlens.extraction.internal.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.leadlens.extraction.internal.llm.fake.FakeChatModel;
import dev.leadlens.extraction.internal.llm.fake.FakeEmbeddingModel;
import dev.leadlens.extraction.llm.LlmCall;
import dev.leadlens.extraction.llm.LlmException;
import dev.leadlens.extraction.llm.LlmStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

/** Unit tests for the gateway: no Spring context, no database, no Ollama. */
class OllamaLlmGatewayTest {

    private static final LlmProperties PROPERTIES = new LlmProperties(
            "fake",
            Map.of(
                    "fake", new LlmProperties.ModelProfile("fake-chat", "fake-embed"),
                    "small", new LlmProperties.ModelProfile("qwen3.5:4b", "nomic-embed-text")));

    private FakeChatModel chatModel;
    private RecordingCallLog callLog;
    private OllamaLlmGateway gateway;

    @BeforeEach
    void setUp() {
        chatModel = new FakeChatModel("{}");
        callLog = new RecordingCallLog();
        gateway = new OllamaLlmGateway(chatModel, new FakeEmbeddingModel(768), callLog, PROPERTIES, noOllamaApi());
    }

    @Test
    void text_modelAnswers_returnsContentAndLogsSuccess() {
        chatModel.enqueue("Guten Tag");

        String answer = gateway.text(LlmCall.of("smoke", "smoke@v1", "Sag Hallo"));

        assertThat(answer).isEqualTo("Guten Tag");
        assertThat(callLog.entries).hasSize(1);
        LoggedCall logged = callLog.entries.getFirst();
        assertThat(logged.purpose()).isEqualTo("smoke");
        assertThat(logged.model()).isEqualTo("fake-chat");
        assertThat(logged.success()).isTrue();
        assertThat(logged.latencyMs()).isGreaterThanOrEqualTo(0);
    }

    @Test
    void structured_modelReturnsJson_convertsToRecord() {
        chatModel.enqueue("{\"legalName\":\"Muster Logistik GmbH\",\"city\":\"Krefeld\"}");

        Company company =
                gateway.structured(LlmCall.of("extract-org", "extract-org@v1", "Impressum ..."), Company.class);

        assertThat(company.legalName()).isEqualTo("Muster Logistik GmbH");
        assertThat(company.city()).isEqualTo("Krefeld");
        assertThat(callLog.entries)
                .singleElement()
                .extracting(LoggedCall::success)
                .isEqualTo(true);
    }

    @Test
    void structured_promptSent_includesSystemTextAndUserText() {
        chatModel.enqueue("{}");

        gateway.structured(
                LlmCall.of("extract-org", "extract-org@v1", "Impressum Muster GmbH")
                        .withSystemText("Du bist ein Extraktor"),
                Company.class);

        assertThat(chatModel.receivedPrompts())
                .singleElement(org.assertj.core.api.InstanceOfAssertFactories.STRING)
                .contains("Du bist ein Extraktor")
                .contains("Impressum Muster GmbH");
    }

    @Test
    void text_modelFails_logsFailureAndThrowsLlmException() {
        chatModel.failNext(new IllegalStateException("connection refused"));

        assertThatThrownBy(() -> gateway.text(LlmCall.of("smoke", "smoke@v1", "Sag Hallo")))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("smoke")
                .hasMessageContaining("fake-chat");

        LoggedCall logged = callLog.entries.getFirst();
        assertThat(logged.success()).isFalse();
        assertThat(logged.validationErrors()).contains("connection refused");
    }

    @Test
    void embed_anyText_returns768DimensionsAndLogsTheEmbeddingModel() {
        float[] embedding = gateway.embed("Muster Logistik GmbH, Krefeld");

        assertThat(embedding).hasSize(768);
        assertThat(callLog.entries)
                .singleElement()
                .extracting(LoggedCall::model)
                .isEqualTo("fake-embed");
    }

    @Test
    void embed_blankText_isRejectedBeforeCallingTheModel() {
        assertThatThrownBy(() -> gateway.embed(" ")).isInstanceOf(IllegalArgumentException.class);

        assertThat(callLog.entries).isEmpty();
    }

    @Test
    void status_fakeProfile_reportsAvailableWithoutAskingOllama() {
        callLog.averageLatency = OptionalDouble.of(1234.5);
        callLog.count = 7;

        LlmStatus status = gateway.status();

        assertThat(status.available()).isTrue();
        assertThat(status.profile()).isEqualTo("fake");
        assertThat(status.chatModel()).isEqualTo("fake-chat");
        assertThat(status.embeddingModel()).isEqualTo("fake-embed");
        assertThat(status.installedModels()).containsExactly("fake");
        assertThat(status.averageLatencyMs()).isEqualTo(1234.5);
        assertThat(status.callsLast24h()).isEqualTo(7);
    }

    @Test
    void status_unknownProfile_failsFast() {
        var broken = new OllamaLlmGateway(
                chatModel,
                new FakeEmbeddingModel(768),
                callLog,
                new LlmProperties("huge", PROPERTIES.profiles()),
                noOllamaApi());

        assertThatThrownBy(broken::status)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("huge");
    }

    /** No OllamaApi bean, as in a cloud session. */
    private static ObjectProvider<org.springframework.ai.ollama.api.OllamaApi> noOllamaApi() {
        return new StaticListableBeanFactory().getBeanProvider(org.springframework.ai.ollama.api.OllamaApi.class);
    }

    record Company(String legalName, String city) {}

    private record LoggedCall(
            String purpose,
            String model,
            long latencyMs,
            boolean success,
            @Nullable String validationErrors) {}

    private static final class RecordingCallLog implements LlmCallLog {

        private final List<LoggedCall> entries = new ArrayList<>();
        private final List<String> attached = new ArrayList<>();
        private OptionalDouble averageLatency = OptionalDouble.empty();
        private long count;

        @Override
        public void record(
                LlmCall call,
                String model,
                long latencyMs,
                boolean success,
                @Nullable Integer inputTokens,
                @Nullable Integer outputTokens,
                @Nullable String validationErrors) {
            entries.add(new LoggedCall(call.purpose(), model, latencyMs, success, validationErrors));
        }

        @Override
        public void attachValidationErrors(LlmCall call, String validationErrors) {
            attached.add(validationErrors);
        }

        @Override
        public OptionalDouble averageLatencyMsLast24h() {
            return averageLatency;
        }

        @Override
        public long countLast24h() {
            return count;
        }
    }
}
