package dev.leadlens.extraction.rules;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** docs/09 §1: phone numbers normalised to E.164, so two sightings of one number match (docs/09 §5 rule 3). */
class PhoneRuleTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Telefon: +49 2151 555123",
                "Tel. 02151 555123",
                "Tel: 02151/555123",
                "Fon 02151 - 555 123",
                "Rufen Sie uns an: 0 21 51 / 55 51 23"
            })
    void findIn_germanNumberInAnyNotation_becomesE164(String written) {
        assertThat(PhoneRule.findIn(written)).containsExactly("+492151555123");
    }

    @Test
    void findIn_sameNumberTwice_isReturnedOnce() {
        assertThat(PhoneRule.findIn("Zentrale 02151 555123, Vertrieb +49 2151 555123"))
                .containsExactly("+492151555123");
    }

    @Test
    void findIn_postalCodeAndHouseNumber_areNotMistakenForPhoneNumbers() {
        assertThat(PhoneRule.findIn("Hafenstraße 14, 47809 Krefeld")).isEmpty();
    }

    @Test
    void findIn_noNumber_returnsEmpty() {
        assertThat(PhoneRule.findIn("Rheinlager GmbH")).isEmpty();
    }
}
