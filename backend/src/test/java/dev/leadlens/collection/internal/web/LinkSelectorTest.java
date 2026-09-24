package dev.leadlens.collection.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;

/** docs/08 §2: at most four same-domain links, Impressum first. */
class LinkSelectorTest {

    private static final URI SEED = URI.create("https://rheinlager-krefeld.de/");

    @Test
    void select_allFourKinds_areOrderedByPriority() {
        Document page = parse("""
                <a href="/karriere">Karriere</a>
                <a href="/kontakt">Kontakt</a>
                <a href="/impressum">Impressum</a>
                <a href="/ueber-uns">Über uns</a>
                """);

        List<PageKind> kinds = LinkSelector.select(page, SEED, 4).stream()
                .map(LinkSelector.Candidate::kind)
                .toList();

        assertThat(kinds).containsExactly(PageKind.IMPRESSUM, PageKind.KONTAKT, PageKind.ABOUT, PageKind.KARRIERE);
    }

    @Test
    void select_moreThanTheLimit_keepsTheHighestPriorities() {
        Document page = parse("""
                <a href="/karriere">Karriere</a>
                <a href="/kontakt">Kontakt</a>
                <a href="/impressum">Impressum</a>
                """);

        assertThat(LinkSelector.select(page, SEED, 2))
                .extracting(LinkSelector.Candidate::kind)
                .containsExactly(PageKind.IMPRESSUM, PageKind.KONTAKT);
    }

    @Test
    void select_linkTextWithoutAMatchingHref_isStillRecognised() {
        // Plenty of sites link the Impressum as /site/12 or /p/431
        Document page = parse("<a href=\"/site/12\">Impressum</a>");

        assertThat(LinkSelector.select(page, SEED, 4)).singleElement().satisfies(candidate -> {
            assertThat(candidate.kind()).isEqualTo(PageKind.IMPRESSUM);
            assertThat(candidate.url()).hasToString("https://rheinlager-krefeld.de/site/12");
        });
    }

    @Test
    void select_externalLinks_areIgnored() {
        Document page = parse("""
                <a href="https://www.linkedin.com/company/rheinlager">Über uns auf LinkedIn</a>
                <a href="https://partner.example.org/impressum">Impressum des Partners</a>
                """);

        assertThat(LinkSelector.select(page, SEED, 4)).isEmpty();
    }

    @Test
    void select_wwwAndBareHost_countAsTheSameSite() {
        Document page = parse("<a href=\"https://www.rheinlager-krefeld.de/impressum\">Impressum</a>");

        assertThat(LinkSelector.select(page, SEED, 4)).hasSize(1);
    }

    @Test
    void select_documentsAndMailto_areIgnored() {
        Document page = parse("""
                <a href="/impressum.pdf">Impressum als PDF</a>
                <a href="mailto:info@rheinlager-krefeld.de">Kontakt</a>
                <a href="tel:+492151555123">Kontakt telefonisch</a>
                """);

        assertThat(LinkSelector.select(page, SEED, 4)).isEmpty();
    }

    @Test
    void select_twoLinksOfTheSameKind_keepTheFirst() {
        Document page = parse("""
                <a href="/impressum">Impressum</a>
                <a href="/legal-notice">Legal notice</a>
                """);

        assertThat(LinkSelector.select(page, SEED, 4))
                .singleElement()
                .extracting(candidate -> candidate.url().getPath())
                .isEqualTo("/impressum");
    }

    @Test
    void select_anchorBackToTheSeedPage_isDropped() {
        Document page = parse("<a href=\"#impressum\">Impressum</a>");

        // Following it would fetch the start page a second time under a different URL
        assertThat(LinkSelector.select(page, SEED, 4)).isEmpty();
    }

    private static Document parse(String bodyHtml) {
        return Jsoup.parse("<html><body>" + bodyHtml + "</body></html>", SEED.toString());
    }
}
