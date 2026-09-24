package dev.leadlens.collection.internal.web;

import dev.leadlens.shared.http.FetchResponse;
import dev.leadlens.shared.http.PoliteHttpClient;
import dev.leadlens.shared.http.PoliteHttpException;
import dev.leadlens.shared.http.RobotsDisallowedException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Fetches a company website (docs/08 §2): the seed page, then at most four same-domain links that look like the
 * Impressum, contact, about or careers page.
 *
 * <p>Politeness is not this class's job — {@link PoliteHttpClient} enforces robots.txt, the per-host delay and the
 * identifying User-Agent for every call made here.
 */
@Component
class WebsiteCrawler {

    private static final Logger log = LoggerFactory.getLogger(WebsiteCrawler.class);

    private final PoliteHttpClient http;
    private final WebsiteCrawlProperties properties;

    WebsiteCrawler(PoliteHttpClient http, WebsiteCrawlProperties properties) {
        this.http = http;
        this.properties = properties;
    }

    /**
     * @return the pages that could be fetched, seed first; empty when the site refuses us or is not reachable
     */
    List<CrawledPage> crawl(URI seed) {
        FetchResponse home = fetch(seed);
        if (home == null) {
            return List.of();
        }

        List<CrawledPage> pages = new ArrayList<>();
        pages.add(toPage(seed, PageKind.HOME, home.body()));

        Document document = Jsoup.parse(home.body(), seed.toString());
        for (LinkSelector.Candidate candidate : LinkSelector.select(document, seed, properties.maxFollowedLinks())) {
            FetchResponse response = fetch(candidate.url());
            if (response != null) {
                pages.add(toPage(candidate.url(), candidate.kind(), response.body()));
            }
        }
        log.info("Crawled {} page(s) of {}", pages.size(), seed.getHost());
        return List.copyOf(pages);
    }

    private CrawledPage toPage(URI url, PageKind kind, String html) {
        String cleanText = CleanText.from(html, url.toString());
        if (cleanText.length() < properties.minTextLength()) {
            // Most likely a JavaScript-rendered site. Rendering it needs Playwright, which is off by default
            // (docs/08 §2); the short text is still stored, because an Impressum can legitimately be short.
            log.debug("{} yielded only {} characters of text", url, cleanText.length());
        }
        return new CrawledPage(url, kind, html, cleanText);
    }

    /** @return null when the page must not or cannot be fetched; one bad page never fails the whole crawl */
    private FetchResponse fetch(URI url) {
        try {
            FetchResponse response = http.get(url);
            if (!response.isSuccess()) {
                log.debug("{} answered {}", url, response.status());
                return null;
            }
            String contentType = response.contentType().orElse("").toLowerCase(Locale.ROOT);
            if (!contentType.isEmpty() && !contentType.contains("html")) {
                log.debug("{} is {}, not HTML", url, contentType);
                return null;
            }
            return response;
        } catch (RobotsDisallowedException disallowed) {
            log.info("robots.txt of {} disallows {}", url.getHost(), url.getPath());
            return null;
        } catch (PoliteHttpException unreachable) {
            log.info("Could not fetch {}: {}", url, unreachable.getMessage());
            return null;
        }
    }
}
