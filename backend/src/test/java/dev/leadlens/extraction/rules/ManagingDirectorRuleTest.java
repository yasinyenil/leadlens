package dev.leadlens.extraction.rules;

import static org.assertj.core.api.Assertions.assertThat;

import dev.leadlens.extraction.rules.ExtractedFacts.ManagingDirector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** docs/09 §1: the people an Impressum has to name. Name and role only, as docs/12 requires. */
class ManagingDirectorRuleTest {

    @Test
    void findIn_singleManagingDirector_isFoundWithTheRole() {
        assertThat(ManagingDirectorRule.findIn("Geschäftsführer: Anna Bergmann"))
                .containsExactly(new ManagingDirector("Anna Bergmann", "Geschäftsführer"));
    }

    @Test
    void findIn_twoManagingDirectorsJoinedByUnd_areBothFound() {
        assertThat(ManagingDirectorRule.findIn("Vertreten durch: Anna Bergmann und Dr. Tobias Klein"))
                .extracting(ManagingDirector::fullName)
                .containsExactly("Anna Bergmann", "Dr. Tobias Klein");
    }

    @Test
    void findIn_threeManagingDirectorsSeparatedByCommas_areAllFound() {
        assertThat(ManagingDirectorRule.findIn("Geschäftsführer: Anna Bergmann, Tobias Klein, Meike Sander"))
                .hasSize(3);
    }

    @Test
    void findIn_namesOnTheFollowingLines_areFound() {
        String impressum = """
                Geschäftsführung:
                Anna Bergmann
                Tobias Klein

                Sitz der Gesellschaft: Krefeld
                """;

        assertThat(ManagingDirectorRule.findIn(impressum))
                .extracting(ManagingDirector::fullName)
                .containsExactly("Anna Bergmann", "Tobias Klein");
    }

    @Test
    void findIn_nameWithAParticle_isKeptWhole() {
        assertThat(ManagingDirectorRule.findIn("Geschäftsführer: Clara von der Heide"))
                .extracting(ManagingDirector::fullName)
                .containsExactly("Clara von der Heide");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Vorstand: Anna Bergmann", "Vorstandsvorsitzende: Anna Bergmann"})
    void findIn_boardRole_isLabelledVorstand(String line) {
        assertThat(ManagingDirectorRule.findIn(line))
                .extracting(ManagingDirector::role)
                .containsExactly("Vorstand");
    }

    @Test
    void findIn_soleTrader_isLabelledInhaber() {
        assertThat(ManagingDirectorRule.findIn("Inhaber: Tobias Klein"))
                .containsExactly(new ManagingDirector("Tobias Klein", "Inhaber"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Geschäftsführer: siehe Handelsregister",
                "Geschäftsführer: Tel. 02151 555123",
                "Geschäftsführer: info@rheinlager-krefeld.de",
                "Geschäftsführer: Die Gesellschaft wird durch ihre beiden Geschäftsführer gemeinsam vertreten"
            })
    void findIn_lineThatIsNotAName_recordsNobody(String line) {
        // recording a stray line as a person would be personal data about someone who is not involved at all
        assertThat(ManagingDirectorRule.findIn(line)).isEmpty();
    }

    @Test
    void findIn_sameNameUnderTwoLabels_isRecordedOnce() {
        String impressum = """
                Vertreten durch: Anna Bergmann
                Geschäftsführer: Anna Bergmann
                """;

        assertThat(ManagingDirectorRule.findIn(impressum)).hasSize(1);
    }

    @Test
    void findIn_noPeople_returnsEmpty() {
        assertThat(ManagingDirectorRule.findIn("Rheinlager GmbH, Hafenstraße 14, 47809 Krefeld"))
                .isEmpty();
    }
}
