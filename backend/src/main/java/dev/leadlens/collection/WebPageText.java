package dev.leadlens.collection;

import dev.leadlens.collection.internal.web.CleanText;

/**
 * Turns a fetched page into the readable text that is stored as {@code raw_document.clean_text} (docs/08 §2).
 *
 * <p>Published so that anything reading a page outside the crawler - the extraction eval of S1-08, and the CSV and
 * manual imports later - sees exactly the same text the pipeline sees. A second implementation would quietly
 * measure something other than production.
 */
public final class WebPageText {

    private WebPageText() {}

    /**
     * @param baseUri the page URL, used to resolve relative links while parsing
     */
    public static String of(String html, String baseUri) {
        return CleanText.from(html, baseUri);
    }
}
