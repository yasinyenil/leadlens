package dev.leadlens.extraction.rules;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** docs/09 §1: the commercial register entry, which is rule 1 of the entity resolution. */
class RegisterRuleTest {

    @Test
    void findIn_courtAndNumber_areBothRead() {
        String impressum = """
                Registergericht: Amtsgericht Krefeld
                Registernummer: HRB 12345
                """;

        assertThat(RegisterRule.findIn(impressum)).hasValueSatisfying(register -> {
            assertThat(register.court()).isEqualTo("Amtsgericht Krefeld");
            assertThat(register.number()).isEqualTo("HRB 12345");
        });
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "HRB 12345|HRB 12345",
                "HRB12345|HRB 12345",
                "HRB. 12345|HRB 12345",
                "hrb 12345|HRB 12345",
                "HRA 4711|HRA 4711",
                "GnR 815|GnR 815",
                "VR 2020|VR 2020",
                "HRB 12345 B|HRB 12345 B"
            })
    void number_inAnyNotation_isNormalised(String written, String expected) {
        assertThat(RegisterRule.number("Handelsregister " + written)).contains(expected);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "Amtsgericht Krefeld|Amtsgericht Krefeld",
                "Registergericht: Krefeld|Amtsgericht Krefeld",
                "Registergericht: Amtsgericht Krefeld|Amtsgericht Krefeld",
                "Handelsregister des Amtsgerichts Charlottenburg|Amtsgericht Charlottenburg",
                "Amtsgericht Frankfurt am Main|Amtsgericht Frankfurt am Main"
            })
    void court_inAnyNotation_isNormalised(String written, String expected) {
        assertThat(RegisterRule.court(written)).contains(expected);
    }

    @Test
    void findIn_courtWithTrailingText_stopsAtTheComma() {
        assertThat(RegisterRule.court("Amtsgericht Krefeld, HRB 12345")).contains("Amtsgericht Krefeld");
    }

    @Test
    void findIn_numberWithoutACourt_isNotAccepted() {
        // HRB numbers start again at every court, so a lone number identifies nothing
        assertThat(RegisterRule.findIn("Eingetragen unter HRB 12345")).isEmpty();
    }

    @Test
    void findIn_noRegisterEntry_returnsEmpty() {
        assertThat(RegisterRule.findIn("Rheinlager GmbH, Hafenstraße 14, 47809 Krefeld"))
                .isEmpty();
    }
}
