package dev.leadlens.extraction.rules;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** docs/09 §1: emails, including the obfuscations German sites use. */
class EmailRuleTest {

    @Test
    void findIn_plainAddress_isFound() {
        assertThat(EmailRule.findIn("Schreiben Sie an info@rheinlager-krefeld.de"))
                .containsExactly("info@rheinlager-krefeld.de");
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "info[at]rheinlager-krefeld.de|info@rheinlager-krefeld.de",
                "info(at)rheinlager-krefeld.de|info@rheinlager-krefeld.de",
                "info {at} rheinlager-krefeld.de|info@rheinlager-krefeld.de",
                "info[ät]rheinlager-krefeld.de|info@rheinlager-krefeld.de",
                "info&#64;rheinlager-krefeld.de|info@rheinlager-krefeld.de",
                "info at rheinlager-krefeld.de|info@rheinlager-krefeld.de",
                "info[at]rheinlager-krefeld[dot]de|info@rheinlager-krefeld.de",
                "info(at)rheinlager-krefeld(punkt)de|info@rheinlager-krefeld.de",
                "info@rheinlager-krefeld dot de|info@rheinlager-krefeld.de"
            })
    void findIn_obfuscatedAddress_isDecoded(String written, String expected) {
        assertThat(EmailRule.findIn("E-Mail: " + written)).containsExactly(expected);
    }

    @Test
    void findIn_severalAddresses_areAllFoundOnce() {
        String text = """
                Vertrieb: vertrieb@rheinlager-krefeld.de
                Bewerbungen: bewerbung@rheinlager-krefeld.de
                Noch einmal: vertrieb@rheinlager-krefeld.de
                """;

        assertThat(EmailRule.findIn(text))
                .containsExactly("vertrieb@rheinlager-krefeld.de", "bewerbung@rheinlager-krefeld.de");
    }

    @Test
    void findIn_addressInDifferentCase_isNormalisedToLowerCase() {
        assertThat(EmailRule.findIn("Info@Rheinlager-Krefeld.DE")).containsExactly("info@rheinlager-krefeld.de");
    }

    @Test
    void findIn_addressAtTheEndOfASentence_dropsTheFullStop() {
        assertThat(EmailRule.findIn("Fragen an info@rheinlager-krefeld.de."))
                .containsExactly("info@rheinlager-krefeld.de");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Wir sind at der Messe in Hannover vertreten",
                "Treffen at 14 Uhr",
                "Das Lager ist at Rhein und Ruhr"
            })
    void findIn_theWordAtInProse_isNotTurnedIntoAnAddress(String text) {
        // the bare "at" form only fires when a real domain follows, otherwise every page would sprout addresses
        assertThat(EmailRule.findIn(text)).isEmpty();
    }

    @Test
    void findIn_noAddress_returnsEmpty() {
        assertThat(EmailRule.findIn("Rheinlager GmbH, Krefeld")).isEmpty();
    }
}
