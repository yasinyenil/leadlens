package dev.leadlens.extraction.internal.web;

import dev.leadlens.extraction.llm.LlmGateway;
import dev.leadlens.extraction.llm.LlmStatus;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** {@code GET /api/v1/system/llm} (docs/10): active profile, models, Ollama health and recent latency. */
@RestController
@RequestMapping("/api/v1/system")
class SystemLlmController {

    private final LlmGateway llmGateway;

    SystemLlmController(LlmGateway llmGateway) {
        this.llmGateway = llmGateway;
    }

    @GetMapping("/llm")
    @Operation(summary = "LLM runtime status: profile, models, availability and recent latency")
    LlmStatus llm() {
        return llmGateway.status();
    }
}
