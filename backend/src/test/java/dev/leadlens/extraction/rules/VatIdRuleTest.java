package dev.leadlens.extraction.rules;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** docs/09 §1 and §2: the VAT identification number and its checksum. */
class VatIdRuleTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Umsatzsteuer-Identifikationsnummer: DE123456788",
                "USt-IdNr.: DE 123456788",
                "ust-idnr. de123456788"
            })
    void findIn_vatIdInAnyNotation_isNormalised(String written) {
        assertThat(VatIdRule.findIn(written)).contains("DE123456788");
    }

    @Test
    void findIn_numberWithABrokenChecksum_isRejected() {
        // a typo on the page, or a number the LLM invented: nine digits alone prove nothing
        assertThat(VatIdRule.findIn("USt-IdNr.: DE123456789")).isEmpty();
    }

    @Test
    void findIn_brokenAndValidNumber_returnsTheValidOne() {
        assertThat(VatIdRule.findIn("Alt: DE123456789, neu: DE123456788")).contains("DE123456788");
    }

    @Test
    void hasValidChecksum_knownGoodAndBadNumbers_areToldApart() {
        assertThat(VatIdRule.hasValidChecksum("DE123456788")).isTrue();
        assertThat(VatIdRule.hasValidChecksum("DE123456789")).isFalse();
        assertThat(VatIdRule.hasValidChecksum("DE12345678")).isFalse();
        assertThat(VatIdRule.hasValidChecksum("AT123456788")).isFalse();
    }

    @Test
    void findIn_noVatId_returnsEmpty() {
        assertThat(VatIdRule.findIn("Rheinlager GmbH, Krefeld")).isEmpty();
    }
}
