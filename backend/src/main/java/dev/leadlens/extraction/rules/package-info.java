/**
 * Deterministic extractors (docs/09 §1): phone, email, register entry, VAT ID, address, legal form and managing
 * directors, read straight out of the text with rules.
 *
 * <p>Published as the named interface {@code rules} (ADR-0012). "Rules first, LLM second" (ADR-0010) means this
 * package runs on every document, and the LLM is only asked about what is left.
 */
@NamedInterface("rules")
package dev.leadlens.extraction.rules;

import org.springframework.modulith.NamedInterface;
