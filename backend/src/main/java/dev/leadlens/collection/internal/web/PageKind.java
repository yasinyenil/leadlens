package dev.leadlens.collection.internal.web;

/**
 * Which of the pages of docs/08 §2 this is. The order is the crawl priority: the Impressum carries the legal name,
 * the register entry and the managing directors, so it is always fetched first if it exists.
 */
enum PageKind {
    IMPRESSUM,
    KONTAKT,
    ABOUT,
    KARRIERE,
    HOME
}
