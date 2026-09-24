package dev.leadlens.extraction.internal.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import dev.leadlens.extraction.llm.LlmGateway;
import dev.leadlens.extraction.llm.LlmStatus;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * Web slice test: only the controller and the web layer start, the gateway is mocked.
 * ≈ testing a controller with a mocked service and a TestServer, without the rest of the app.
 */
@WebMvcTest(controllers = SystemLlmController.class)
class SystemLlmControllerTest {

    private final MockMvcTester mvc;

    @MockitoBean
    private LlmGateway llmGateway;

    SystemLlmControllerTest(MockMvcTester mvc) {
        this.mvc = mvc;
    }

    @Test
    @WithMockUser
    void llm_ollamaReachable_returnsProfileModelsAndLatency() {
        given(llmGateway.status())
                .willReturn(new LlmStatus(
                        "small",
                        "qwen3.5:4b",
                        "nomic-embed-text",
                        true,
                        List.of("nomic-embed-text:latest", "qwen3.5:4b"),
                        842.0,
                        12,
                        null));

        assertThat(mvc.get().uri("/api/v1/system/llm")).hasStatusOk().bodyJson().isEqualTo("""
                        {
                          "profile": "small",
                          "chatModel": "qwen3.5:4b",
                          "embeddingModel": "nomic-embed-text",
                          "available": true,
                          "installedModels": ["nomic-embed-text:latest", "qwen3.5:4b"],
                          "averageLatencyMs": 842.0,
                          "callsLast24h": 12,
                          "detail": null
                        }
                        """);
    }

    @Test
    @WithMockUser
    void llm_ollamaDown_reportsUnavailableWithDetail() {
        given(llmGateway.status())
                .willReturn(new LlmStatus(
                        "small", "qwen3.5:4b", "nomic-embed-text", false, List.of(), null, 0, "Connection refused"));

        assertThat(mvc.get().uri("/api/v1/system/llm"))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.available")
                .isEqualTo(false);
    }
}
