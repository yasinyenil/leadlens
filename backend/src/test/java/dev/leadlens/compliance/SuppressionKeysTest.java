package dev.leadlens.compliance;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SuppressionKeysTest {

    @ParameterizedTest
    @CsvSource({
        "DOMAIN, rheinlager.de, https://WWW.Rheinlager.DE/impressum",
        "EMAIL, info@rheinlager.de, ' Info@Rheinlager.de '",
        "EMAIL, info@rheinlager.de, mailto:info@rheinlager.de",
        "PHONE, +492151555123, +49 2151 555-123",
        "ORG_REGISTER, Krefeld|HRB 1234, 'krefeld |  hrb 1234'"
    })
    void hash_sameValueWrittenDifferently_isTheSameEntry(SuppressionKind kind, String stored, String seen) {
        assertThat(SuppressionKeys.hash(kind, seen)).isEqualTo(SuppressionKeys.hash(kind, stored));
    }

    @ParameterizedTest
    @CsvSource({"rheinlager.de, rheinlager.com", "rheinlager.de, lager.de"})
    void hash_differentDomains_differ(String a, String b) {
        assertThat(SuppressionKeys.hash(SuppressionKind.DOMAIN, a))
                .isNotEqualTo(SuppressionKeys.hash(SuppressionKind.DOMAIN, b));
    }

    @org.junit.jupiter.api.Test
    void hash_sameValueOfAnotherKind_differs() {
        assertThat(SuppressionKeys.hash(SuppressionKind.EMAIL, "a@b.de"))
                .isNotEqualTo(SuppressionKeys.hash(SuppressionKind.DOMAIN, "a@b.de"));
    }

    @org.junit.jupiter.api.Test
    void person_isBoundToItsOrganization() {
        UUID one = UUID.randomUUID();
        UUID other = UUID.randomUUID();

        assertThat(SuppressionKeys.hash(SuppressionKind.PERSON_NAME_ORG, SuppressionKeys.person("Max Muster", one)))
                .isEqualTo(SuppressionKeys.hash(
                        SuppressionKind.PERSON_NAME_ORG, SuppressionKeys.person("max  muster", one)))
                .isNotEqualTo(SuppressionKeys.hash(
                        SuppressionKind.PERSON_NAME_ORG, SuppressionKeys.person("Max Muster", other)));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = ';',
            value = {
                "DOMAIN;www.Rheinlager.de;rh…er.de",
                "EMAIL;Info@Rheinlager.de;in…@rheinlager.de",
                "PHONE;+492151555123;+49 … 23",
                "ORG_REGISTER;Krefeld|HRB 1234;Krefeld HRB …34",
            })
    void hint_masksTheValue(SuppressionKind kind, String value, String hint) {
        assertThat(SuppressionKeys.hint(kind, value)).isEqualTo(hint);
    }

    @org.junit.jupiter.api.Test
    void hint_person_isInitialsOnly() {
        assertThat(SuppressionKeys.hint(
                        SuppressionKind.PERSON_NAME_ORG, SuppressionKeys.person("Max Muster", UUID.randomUUID())))
                .isEqualTo("M. M.");
    }
}
