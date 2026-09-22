/**
 * Extraction: HTML to text, rule extractors, LLM gateway, categorization and embeddings.
 *
 * <p>See docs/02-architecture.md. Only this top-level package is the module's API; sub-packages such as
 * {@code internal} are private to the module and verified by {@code ModularityTests}.
 */
@ApplicationModule(displayName = "Extraction")
package dev.leadlens.extraction;

import org.springframework.modulith.ApplicationModule;
