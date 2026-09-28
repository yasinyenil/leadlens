package dev.leadlens.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * S3-15: {@code location.country_code} is {@code char(2)}, and an Impressum that writes "Deutschland" made the whole
 * extraction fail with "value too long for type character(2)" — the company was then never stored at all.
 */
class AddressCountryCodeTest {

    @ParameterizedTest
    @CsvSource({
        "Deutschland,DE",
        "deutschland,DE",
        "  Germany  ,DE",
        "DEU,DE",
        "D,DE",
        "Österreich,AT",
        "Austria,AT",
        "Schweiz,CH",
        "Netherlands,NL",
        "Belgien,BE",
        "Luxemburg,LU",
        "Frankreich,FR",
        "Polen,PL",
        "Czechia,CZ"
    })
    void address_countryWrittenAsAName_isStoredAsItsCode(String written, String expected) {
        assertThat(address(written).countryCode()).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DE", "at", " ch ", "Nl"})
    void address_countryAlreadyACode_keepsItUpperCase(String written) {
        assertThat(address(written).countryCode())
                .hasSize(2)
                .isEqualTo(written.trim().toUpperCase(java.util.Locale.ROOT));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "Irgendwo", "Vereinigte Staaten von Amerika", "12"})
    void address_countryUnreadable_fallsBackToGermany(String written) {
        // every source of this product is German, and a code is the only thing the column can hold
        assertThat(address(written).countryCode()).isEqualTo("DE");
    }

    private static OrganizationCandidate.Address address(String country) {
        return new OrganizationCandidate.Address("Hafenstraße 14", "47809", "Krefeld", country);
    }
}
