package dev.leadlens.collection.internal.web;

import java.time.Duration;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The per-domain crawl ledger of docs/07 that implements the "re-crawl at most every 30 days" rule of docs/08 §2. */
@Repository
class CrawledDomainRepository {

    private final JdbcClient jdbc;

    CrawledDomainRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Claims a domain for crawling, in one statement so two campaigns discovering the same company at the same
     * moment cannot both start a crawl.
     *
     * @return true when this caller may crawl; false when the domain is already queued or was crawled recently
     */
    boolean claim(String domain, String seedUrl, Duration recrawlAfter) {
        Instant cutoff = Instant.now().minus(recrawlAfter);
        return jdbc.sql("""
                        insert into crawled_domain (domain, seed_url, last_status)
                        values (:domain, :seedUrl, 'PENDING')
                        on conflict (domain) do update
                           set seed_url = excluded.seed_url,
                               last_status = 'PENDING'
                         where crawled_domain.last_status <> 'PENDING'
                           and (crawled_domain.last_crawled_at is null
                                or crawled_domain.last_crawled_at < :cutoff)
                        returning domain
                        """)
                .param("domain", domain)
                .param("seedUrl", seedUrl)
                .param("cutoff", java.time.OffsetDateTime.ofInstant(cutoff, java.time.ZoneOffset.UTC))
                .query(String.class)
                .optional()
                .isPresent();
    }

    void finish(String domain, String status, int pagesStored, @Nullable String error) {
        jdbc.sql("""
                        update crawled_domain
                           set last_status = :status,
                               last_crawled_at = now(),
                               pages_stored = :pages,
                               error = :error
                         where domain = :domain
                        """)
                .param("status", status)
                .param("pages", pagesStored)
                .param("error", error)
                .param("domain", domain)
                .update();
    }
}
