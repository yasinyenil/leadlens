package dev.leadlens.collection.internal.web;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import dev.leadlens.shared.http.AddressGuard;
import dev.leadlens.shared.http.PoliteHttpClient;
import dev.leadlens.shared.http.PoliteHttpProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** docs/08 §2 against the local fixture site. */
class WebsiteCrawlerTest {

    private FixtureSite site;

    @BeforeEach
    void startSite() {
        site = FixtureSite.start();
    }

    @AfterEach
    void stopSite() {
        site.close();
    }

    @Test
    void crawl_companySite_fetchesTheSeedAndTheFourInterestingPages() {
        List<CrawledPage> pages = crawler(5).crawl(site.seed());

        assertThat(pages)
                .extracting(CrawledPage::kind)
                .containsExactly(
                        PageKind.HOME, PageKind.IMPRESSUM, PageKind.KONTAKT, PageKind.ABOUT, PageKind.KARRIERE);
    }

    @Test
    void crawl_maxPagesReached_stopsFollowingLinks() {
        List<CrawledPage> pages = crawler(3).crawl(site.seed());

        assertThat(pages)
                .extracting(CrawledPage::kind)
                .containsExactly(PageKind.HOME, PageKind.IMPRESSUM, PageKind.KONTAKT);
        site.server().verify(0, getRequestedFor(urlEqualTo("/karriere")));
    }

    @Test
    void crawl_impressumPage_yieldsCleanTextWithTheLegalData() {
        CrawledPage impressum = crawler(5).crawl(site.seed()).stream()
                .filter(page -> page.kind() == PageKind.IMPRESSUM)
                .findFirst()
                .orElseThrow();

        assertThat(impressum.cleanText())
                .contains("Amtsgericht Krefeld")
                .contains("HRB 12345")
                .contains("47809 Krefeld")
                .doesNotContain("Start"); // the navigation is gone
        assertThat(impressum.html()).contains("<address>");
    }

    @Test
    void crawl_homePage_yieldsCleanTextWithoutCookieBannerAndNavigation() {
        CrawledPage home = crawler(5).crawl(site.seed()).getFirst();

        assertThat(home.cleanText())
                .contains("Kontraktlogistikzentrum")
                .doesNotContain("Cookies")
                .doesNotContain("tracking");
    }

    @Test
    void crawl_pathDisallowedByRobots_isNotFetched() {
        site.server()
                .stubFor(
                        get(urlEqualTo("/intern/preise")).willReturn(aResponse().withStatus(200)));

        crawler(5).crawl(site.seed());

        site.server().verify(0, getRequestedFor(urlEqualTo("/intern/preise")));
    }

    @Test
    void crawl_seedUnreachable_returnsNothingInsteadOfFailing() {
        site.server().stubFor(get(urlEqualTo("/")).willReturn(aResponse().withStatus(500)));

        assertThat(crawler(5).crawl(site.seed())).isEmpty();
    }

    @Test
    void crawl_oneSubPageBroken_keepsTheOthers() {
        site.server().stubFor(get(urlEqualTo("/kontakt")).willReturn(aResponse().withStatus(404)));

        assertThat(crawler(5).crawl(site.seed()))
                .extracting(CrawledPage::kind)
                .containsExactly(PageKind.HOME, PageKind.IMPRESSUM, PageKind.ABOUT, PageKind.KARRIERE);
    }

    @Test
    void crawl_nonHtmlResponse_isSkipped() {
        site.server()
                .stubFor(get(urlEqualTo("/impressum"))
                        .willReturn(aResponse()
                                .withStatus(200)
                                .withHeader("Content-Type", "application/pdf")
                                .withBody("%PDF-1.4")));

        assertThat(crawler(5).crawl(site.seed())).extracting(CrawledPage::kind).doesNotContain(PageKind.IMPRESSUM);
    }

    private WebsiteCrawler crawler(int maxPages) {
        PoliteHttpProperties http = new PoliteHttpProperties(
                "crawler@leadlens.test",
                "LeadLensBot/1.0 (+mailto:{contact})",
                Duration.ZERO, // the delay itself is covered by PoliteHttpClientTest; here it would only slow us down
                Map.of(),
                0,
                Duration.ofSeconds(60),
                Duration.ofSeconds(30),
                Duration.ofHours(24),
                Duration.ofSeconds(10),
                Duration.ofSeconds(10),
                Map.of(),
                Set.of()); // company websites are never API hosts: robots.txt applies (ADR-0014)
        PoliteHttpClient client =
                new PoliteHttpClient(http, new SimpleMeterRegistry(), AddressGuard.unrestrictedForTests());
        return new WebsiteCrawler(client, new WebsiteCrawlProperties(true, maxPages, Duration.ofDays(30), 300));
    }
}
