package dev.leadlens.collection.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** docs/08 §2: raw HTML in, the text a human would read out. */
class CleanTextTest {

    @Test
    void from_scriptsAndStyles_areRemoved() {
        String text = CleanText.from("""
                <html><body><div id="content">
                  <p>Wir betreiben ein Logistikzentrum in Krefeld mit 24.000 Quadratmetern Hallenflaeche und
                     beliefern Kunden in ganz Nordrhein-Westfalen zuverlaessig und puenktlich jeden Werktag.</p>
                  <script>var tracker = 1;</script>
                  <style>body { color: red; }</style>
                </div></body></html>
                """, "https://rheinlager-krefeld.de/");

        assertThat(text).contains("Logistikzentrum").doesNotContain("tracker").doesNotContain("color: red");
    }

    @Test
    void from_navigationAndCookieBanner_areRemoved() {
        String text = CleanText.from("""
                <html><body>
                  <div class="cookie-banner">Wir verwenden Cookies. Alle akzeptieren.</div>
                  <nav><a href="/">Start</a><a href="/kontakt">Kontakt</a></nav>
                  <main><p>Kontraktlogistik am Niederrhein seit 1998.</p></main>
                </body></html>
                """, "https://rheinlager-krefeld.de/");

        assertThat(text).contains("Kontraktlogistik").doesNotContain("Cookies");
    }

    @Test
    void from_impressumInsideTheFooter_isKept() {
        String text = CleanText.from("""
                <html><body>
                  <main><p>Startseite</p></main>
                  <footer>
                    <p>Rheinlager GmbH, Amtsgericht Krefeld, HRB 12345</p>
                    <p>Geschäftsführer: Anna Bergmann</p>
                  </footer>
                </body></html>
                """, "https://rheinlager-krefeld.de/");

        // The legally required data is very often exactly in the footer, so "remove the footer" would lose it
        assertThat(text).contains("HRB 12345").contains("Anna Bergmann");
    }

    @Test
    void from_blockElements_becomeSeparateLines() {
        String text = CleanText.from("""
                <html><body><address>
                  Rheinlager GmbH<br>Hafenstraße 14<br>47809 Krefeld
                </address></body></html>
                """, "https://rheinlager-krefeld.de/");

        // The address extractor of S1-07 needs "47809 Krefeld" on a line of its own
        assertThat(text.lines()).contains("Hafenstraße 14", "47809 Krefeld");
    }

    @Test
    void from_whitespaceAndEmptyLines_areCollapsed() {
        String text = CleanText.from(
                "<html><body><p>  Lager   und    Logistik  </p><p></p><p>Krefeld</p></body></html>",
                "https://rheinlager-krefeld.de/");

        assertThat(text).isEqualTo("Lager und Logistik\nKrefeld");
    }

    @Test
    void from_emptyDocument_returnsEmptyString() {
        assertThat(CleanText.from("", "https://rheinlager-krefeld.de/")).isEmpty();
    }
}
