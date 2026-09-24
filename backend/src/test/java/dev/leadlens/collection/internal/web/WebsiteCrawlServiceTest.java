package dev.leadlens.collection.internal.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

/** Which websites get queued at all (docs/08 §2). */
class WebsiteCrawlServiceTest {

    private static final UUID ORGANIZATION = UUID.randomUUID();
    private static final UUID CAMPAIGN = UUID.randomUUID();

    private CrawledDomainRepository domains;
    private CrawlDispatcher dispatcher;
    private WebsiteCrawlService service;

    @BeforeEach
    void setUp() {
        domains = mock(CrawledDomainRepository.class);
        dispatcher = mock(CrawlDispatcher.class);
        when(domains.claim(anyString(), anyString(), any())).thenReturn(true);
        service = new WebsiteCrawlService(
                domains, dispatcher, new WebsiteCrawlProperties(true, 5, Duration.ofDays(30), 300));
    }

    @Test
    void enqueue_websiteUrl_dispatchesTheRegistrableDomain() {
        service.enqueue(ORGANIZATION, CAMPAIGN, "https://www.rheinlager-krefeld.de/kontakt");

        ArgumentCaptor<String> domain = ArgumentCaptor.forClass(String.class);
        verify(dispatcher).dispatch(any(), any(), domain.capture(), any());
        assertThat(domain.getValue()).isEqualTo("rheinlager-krefeld.de");
    }

    @Test
    void enqueue_urlWithoutScheme_isStillUsable() {
        // OSM website tags are written by hand, and "www.example.de" is a very common way to do it
        service.enqueue(ORGANIZATION, CAMPAIGN, "www.rheinlager-krefeld.de");

        ArgumentCaptor<URI> seed = ArgumentCaptor.forClass(URI.class);
        verify(dispatcher).dispatch(any(), any(), anyString(), seed.capture());
        assertThat(seed.getValue()).hasToString("https://www.rheinlager-krefeld.de");
    }

    @Test
    void enqueue_domainClaimedRecently_doesNotDispatch() {
        when(domains.claim(anyString(), anyString(), any())).thenReturn(false);

        service.enqueue(ORGANIZATION, CAMPAIGN, "https://rheinlager-krefeld.de/");

        verify(dispatcher, never()).dispatch(any(), any(), anyString(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"   ", "not a url", "ftp://rheinlager-krefeld.de", "https://localhost:8080/"})
    void enqueue_unusableUrl_isIgnoredSilently(String websiteUrl) {
        service.enqueue(ORGANIZATION, CAMPAIGN, websiteUrl);

        verify(dispatcher, never()).dispatch(any(), any(), anyString(), any());
    }
}
