package dev.leadlens.extraction.rules;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The catalogue that tells a postal code from five digits (docs/09 §2). */
class PostalCodesTest {

    private final PostalCodes postalCodes = new PostalCodes("/fixtures/plz-test.csv");

    @Test
    void isKnown_realAndInventedCode_areToldApart() {
        assertThat(postalCodes.isKnown("47809")).isTrue();
        assertThat(postalCodes.isKnown("99999")).isFalse();
    }

    @Test
    void cityAndState_knownCode_areReturned() {
        assertThat(postalCodes.cityOf("47809")).contains("Krefeld");
        assertThat(postalCodes.stateOf("47809")).contains("DE-NW");
    }

    @Test
    void cityOf_codeWithoutACityInOsm_isEmptyButTheCodeStaysKnown() {
        // OSM does not model "postal code belongs to city" as data, so an empty city is a gap, not an error
        assertThat(postalCodes.isKnown("20095")).isTrue();
        assertThat(postalCodes.cityOf("20095")).isEmpty();
        assertThat(postalCodes.stateOf("20095")).contains("DE-HH");
    }

    @Test
    void constructor_missingFile_disablesValidationInsteadOfFailing() {
        PostalCodes missing = new PostalCodes("/fixtures/does-not-exist.csv");

        assertThat(missing.size()).isZero();
        assertThat(missing.isKnown("47809")).isFalse();
    }

    @Test
    void constructor_theShippedCatalogue_coversGermany() {
        PostalCodes shipped = new PostalCodes();

        assertThat(shipped.size()).isGreaterThan(7000);
        assertThat(shipped.isKnown("47809")).isTrue();
        assertThat(shipped.stateOf("47809")).contains("DE-NW");
    }
}
