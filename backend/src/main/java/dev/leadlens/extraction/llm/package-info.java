/**
 * Public LLM capability of the {@code extraction} module: {@link dev.leadlens.extraction.llm.LlmGateway} and its DTOs.
 *
 * <p>Published as the named interface {@code llm} (ADR-0012), so other modules may depend on this sub-package while the
 * rest of {@code extraction} stays private. ≈ making one namespace of an assembly public and the rest internal.
 */
@NamedInterface("llm")
package dev.leadlens.extraction.llm;

import org.springframework.modulith.NamedInterface;
