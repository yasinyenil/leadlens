package dev.leadlens.extraction.rules;

import static org.assertj.core.api.Assertions.assertThat;

import dev.leadlens.extraction.rules.ExtractedFacts.ManagingDirector;
import org.junit.jupiter.api.Test;

/** All rules of docs/09 §1 over one realistic Impressum. */
class RuleExtractorTest {

    private static final String IMPRESSUM = """
            Impressum
            Angaben gemäß § 5 DDG
            Rheinlager GmbH & Co. KG
            Hafenstraße 14
            47809 Krefeld
            Deutschland
            Vertreten durch: Anna Bergmann und Dr. Tobias Klein
            Registergericht: Amtsgericht Krefeld
            Registernummer: HRB 12345
            Umsatzsteuer-Identifikationsnummer gemäß § 27 a UStG: DE 123456788
            Telefon: +49 2151 555123
            E-Mail: info [at] rheinlager-krefeld.de
            """;

    private final RuleExtractor extractor = new RuleExtractor(new PostalCodes("/fixtures/plz-test.csv"));

    @Test
    void extract_completeImpressum_findsEveryField() {
        ExtractedFacts facts = extractor.extract(IMPRESSUM);

        assertThat(facts.legalForm()).isEqualTo("GmbH & Co. KG");
        assertThat(facts.vatId()).isEqualTo("DE123456788");
        assertThat(facts.phones()).containsExactly("+492151555123");
        assertThat(facts.emails()).containsExactly("info@rheinlager-krefeld.de");
        assertThat(facts.register()).isNotNull();
        assertThat(facts.register().court()).isEqualTo("Amtsgericht Krefeld");
        assertThat(facts.register().number()).isEqualTo("HRB 12345");
        assertThat(facts.address()).isNotNull();
        assertThat(facts.address().street()).isEqualTo("Hafenstraße 14");
        assertThat(facts.address().city()).isEqualTo("Krefeld");
        assertThat(facts.address().state()).isEqualTo("DE-NW");
        assertThat(facts.managingDirectors())
                .containsExactly(
                        new ManagingDirector("Anna Bergmann", "Geschäftsführer"),
                        new ManagingDirector("Dr. Tobias Klein", "Geschäftsführer"));
    }

    @Test
    void extract_pageWithoutFacts_returnsEmptyFactsInsteadOfGuessing() {
        ExtractedFacts facts = extractor.extract("Willkommen bei Rheinlager. Wir lagern, kommissionieren, liefern.");

        assertThat(facts.phones()).isEmpty();
        assertThat(facts.emails()).isEmpty();
        assertThat(facts.register()).isNull();
        assertThat(facts.address()).isNull();
        assertThat(facts.managingDirectors()).isEmpty();
    }

    @Test
    void extract_blankText_returnsEmptyFacts() {
        assertThat(extractor.extract("  ")).isEqualTo(ExtractedFacts.empty());
    }
}
