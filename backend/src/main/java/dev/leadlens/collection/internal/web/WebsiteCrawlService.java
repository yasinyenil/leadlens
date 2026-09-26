package dev.leadlens.collection.internal.web;

import com.google.common.net.InternetDomainName;
import dev.leadlens.collection.WebsiteCrawls;
import java.net.URI;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Decides whether a website is worth crawling, and hands it to a worker if it is (docs/08 §2). */
@Service
class WebsiteCrawlService implements WebsiteCrawls {

    private static final Logger log = LoggerFactory.getLogger(WebsiteCrawlService.class);

    private final CrawledDomainRepository domains;
    private final CrawlDispatcher dispatcher;
    private final WebsiteCrawlProperties properties;

    WebsiteCrawlService(
            CrawledDomainRepository domains, CrawlDispatcher dispatcher, WebsiteCrawlProperties properties) {
        this.domains = domains;
        this.dispatcher = dispatcher;
        this.properties = properties;
    }

    @Override
    public void enqueue(@Nullable UUID organizationId, UUID campaignId, String websiteUrl) {
        if (!properties.enabled()) {
            return;
        }
        Optional<URI> seed = seedUrl(websiteUrl);
        if (seed.isEmpty()) {
            return;
        }
        Optional<String> domain = registrableDomain(seed.get());
        if (domain.isEmpty()) {
            return;
        }
        if (!domains.claim(domain.get(), seed.get().toString(), properties.recrawlAfter())) {
            log.debug("{} was crawled within the last {}", domain.get(), properties.recrawlAfter());
            return;
        }
        dispatcher.dispatch(organizationId, campaignId, domain.get(), seed.get());
    }

    /** OSM {@code website} tags are frequently written without a scheme, e.g. {@code www.rheinlager.de}. */
    private static Optional<URI> seedUrl(String websiteUrl) {
        String trimmed = websiteUrl == null ? "" : websiteUrl.trim();
        if (trimmed.isEmpty()) {
            return Optional.empty();
        }
        String withScheme = trimmed.matches("(?i)^https?://.*") ? trimmed : "https://" + trimmed;
        try {
            URI uri = URI.create(withScheme);
            return uri.getHost() == null ? Optional.empty() : Optional.of(uri);
        } catch (IllegalArgumentException notAUrl) {
            return Optional.empty();
        }
    }

    private static Optional<String> registrableDomain(URI uri) {
        try {
            InternetDomainName host = InternetDomainName.from(uri.getHost().toLowerCase(Locale.ROOT));
            return host.isUnderPublicSuffix()
                    ? Optional.of(host.topPrivateDomain().toString())
                    : Optional.empty();
        } catch (RuntimeException notADomain) {
            return Optional.empty();
        }
    }
}
