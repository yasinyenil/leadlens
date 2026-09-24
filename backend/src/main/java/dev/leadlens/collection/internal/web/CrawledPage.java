package dev.leadlens.collection.internal.web;

import java.net.URI;

/**
 * One fetched page.
 *
 * @param html the raw response body, stored as {@code raw_document.content}
 * @param cleanText the main text with the boilerplate removed, stored as {@code raw_document.clean_text} and fed to
 *     the rule extractors and the LLM (docs/09)
 */
record CrawledPage(URI url, PageKind kind, String html, String cleanText) {}
