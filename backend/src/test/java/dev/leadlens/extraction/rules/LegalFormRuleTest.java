package dev.leadlens.extraction.rules;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** docs/09 §1: the legal form, from a closed dictionary. */
class LegalFormRuleTest {

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "Rheinlager GmbH|GmbH",
                "Rheinlager AG|AG",
                "Rheinlager SE|SE",
                "Rheinlager KG|KG",
                "Rheinlager OHG|OHG",
                "Rheinlager GbR|GbR",
                "Rheinlager eG|eG",
                "Rheinlager KGaA|KGaA",
                "Rheinlager gGmbH|gGmbH",
                "Rheinlager e.K.|e.K.",
                "Logistikverein Niederrhein e.V.|e.V."
            })
    void findIn_singleForm_isRecognised(String name, String expected) {
        assertThat(LegalFormRule.findIn(name)).contains(expected);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "Rheinlager GmbH & Co. KG|GmbH & Co. KG",
                "Rheinlager GmbH & Co KG|GmbH & Co. KG",
                "Rheinlager GmbH &amp; Co. KG|GmbH"
            })
    void findIn_compoundForm_beatsItsParts(String name, String expected) {
        // "GmbH & Co. KG" contains "GmbH"; returning the short one would break the name normalisation
        assertThat(LegalFormRule.findIn(name)).contains(expected);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "Rheinlager UG (haftungsbeschränkt)|UG (haftungsbeschränkt)",
                "Rheinlager UG (haftungsbeschraenkt)|UG (haftungsbeschränkt)"
            })
    void findIn_ugWithBothSpellings_isNormalised(String name, String expected) {
        assertThat(LegalFormRule.findIn(name)).contains(expected);
    }

    @Test
    void findIn_twoCompaniesMentioned_takesTheFirst() {
        assertThat(LegalFormRule.findIn("Rheinlager GmbH, eine Tochter der Niederrhein AG"))
                .contains("GmbH");
    }

    @Test
    void findIn_noLegalForm_returnsEmpty() {
        assertThat(LegalFormRule.findIn("Rheinlager Logistik Krefeld")).isEmpty();
    }
}
