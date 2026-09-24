package dev.leadlens.collection.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import dev.leadlens.TestcontainersConfiguration;
import dev.leadlens.shared.Uuids;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * S1-06 end to end: the fixture website through the crawler into {@code raw_document}, with {@code clean_text},
 * a {@code source_run} row and the per-domain ledger that implements the re-crawl window.
 */
@Tag("integration")
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class WebsiteCrawlIT {

    private static final String DOMAIN = "rheinlager-krefeld.de";
    private static final FixtureSite SITE = FixtureSite.start();

    @DynamicPropertySource
    static void politeness(DynamicPropertyRegistry registry) {
        registry.add("leadlens.http.contact-email", () -> "crawler@leadlens.test");
        registry.add("leadlens.http.default-delay", () -> "0s");
        registry.add("leadlens.http.max-retries", () -> "0");
    }

    @AfterAll
    static void stopSite() {
        SITE.close();
    }

    private final WebsiteCrawlJob job;
    private final CrawledDomainRepository domains;
    private final JdbcTemplate jdbc;
    private UUID campaignId;

    WebsiteCrawlIT(WebsiteCrawlJob job, CrawledDomainRepository domains, JdbcTemplate jdbc) {
        this.job = job;
        this.domains = domains;
        this.jdbc = jdbc;
    }

    @BeforeEach
    void freshDatabase() {
        jdbc.update("delete from field_provenance");
        jdbc.update("delete from raw_document");
        jdbc.update("delete from source_run");
        jdbc.update("delete from crawled_domain");
        jdbc.update("delete from campaign");
        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('WEBSITE', ','))
                """, campaignId);
    }

    @Test
    void crawl_fixtureSite_storesEveryPageWithCleanText() {
        domains.claim(DOMAIN, seed(), Duration.ofDays(30));

        job.crawl(Uuids.v7(), campaignId, DOMAIN, seed());

        List<Map<String, Object>> documents = jdbc.queryForList(
                "select url, content, clean_text from raw_document where source = 'WEBSITE' order by url");
        assertThat(documents).hasSize(5);
        assertThat(documents).allSatisfy(document -> {
            assertThat((String) document.get("content")).contains("<html");
            assertThat((String) document.get("clean_text")).isNotBlank();
        });

        String impressum = (String) documents.stream()
                .filter(document -> ((String) document.get("url")).endsWith("/impressum"))
                .findFirst()
                .orElseThrow()
                .get("clean_text");
        assertThat(impressum).contains("HRB 12345").contains("Amtsgericht Krefeld");
    }

    @Test
    void crawl_fixtureSite_recordsASucceededSourceRunAndLedgerEntry() {
        domains.claim(DOMAIN, seed(), Duration.ofDays(30));

        job.crawl(Uuids.v7(), campaignId, DOMAIN, seed());

        Map<String, Object> run = jdbc.queryForMap(
                "select status, stats from source_run where source = 'WEBSITE' and campaign_id = ?", campaignId);
        assertThat(run.get("status")).isEqualTo("SUCCEEDED");
        assertThat(run.get("stats").toString()).contains("\"new\": 5");
        assertThat(jdbc.queryForObject("select last_status from crawled_domain where domain = ?", String.class, DOMAIN))
                .isEqualTo("SUCCEEDED");
    }

    @Test
    void crawl_secondRunOfAnUnchangedSite_storesNothingNew() {
        domains.claim(DOMAIN, seed(), Duration.ofDays(30));
        job.crawl(Uuids.v7(), campaignId, DOMAIN, seed());

        domains.claim(DOMAIN, seed(), Duration.ZERO);
        job.crawl(Uuids.v7(), campaignId, DOMAIN, seed());

        // the content hash catches it, exactly as for OSM elements
        assertThat(jdbc.queryForObject("select count(*) from raw_document", Integer.class))
                .isEqualTo(5);
        assertThat(jdbc.queryForObject(
                        "select pages_stored from crawled_domain where domain = ?", Integer.class, DOMAIN))
                .isZero();
    }

    @Test
    void claim_domainAlreadyCrawledToday_isRefused() {
        assertThat(domains.claim(DOMAIN, seed(), Duration.ofDays(30))).isTrue();
        domains.finish(DOMAIN, "SUCCEEDED", 5, null);

        assertThat(domains.claim(DOMAIN, seed(), Duration.ofDays(30))).isFalse();
    }

    @Test
    void claim_domainCrawledLongerAgoThanTheWindow_isAllowedAgain() {
        domains.claim(DOMAIN, seed(), Duration.ofDays(30));
        domains.finish(DOMAIN, "SUCCEEDED", 5, null);
        jdbc.update("update crawled_domain set last_crawled_at = now() - interval '31 days'");

        assertThat(domains.claim(DOMAIN, seed(), Duration.ofDays(30))).isTrue();
    }

    @Test
    void claim_domainStillQueued_isRefusedSoTwoCampaignsCannotBothCrawlIt() {
        assertThat(domains.claim(DOMAIN, seed(), Duration.ofDays(30))).isTrue();

        assertThat(domains.claim(DOMAIN, seed(), Duration.ofDays(30))).isFalse();
    }

    private static String seed() {
        return SITE.seed().toString();
    }
}
