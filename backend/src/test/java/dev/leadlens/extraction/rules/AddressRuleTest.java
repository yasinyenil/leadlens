package dev.leadlens.extraction.rules;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** docs/09 §1: the postal address, read from the line structure of an Impressum. */
class AddressRuleTest {

    private final PostalCodes postalCodes = new PostalCodes("/fixtures/plz-test.csv");

    @Test
    void findIn_classicImpressumBlock_readsStreetPostalCodeAndCity() {
        String text = """
                Rheinlager GmbH
                Hafenstraße 14
                47809 Krefeld
                Deutschland
                """;

        assertThat(AddressRule.findIn(text, postalCodes)).hasValueSatisfying(address -> {
            assertThat(address.street()).isEqualTo("Hafenstraße 14");
            assertThat(address.postalCode()).isEqualTo("47809");
            assertThat(address.city()).isEqualTo("Krefeld");
            assertThat(address.state()).isEqualTo("DE-NW");
        });
    }

    @Test
    void findIn_addressOnOneLine_isSplitAtTheComma() {
        assertThat(AddressRule.findIn("Rheinlager GmbH, Hafenstraße 14, 47809 Krefeld", postalCodes))
                .hasValueSatisfying(address -> {
                    assertThat(address.street()).isEqualTo("Hafenstraße 14");
                    assertThat(address.city()).isEqualTo("Krefeld");
                });
    }

    @Test
    void findIn_houseNumberWithALetter_isKept() {
        assertThat(AddressRule.findIn("Am Rheinhafen 3a\n47809 Krefeld", postalCodes))
                .hasValueSatisfying(address -> assertThat(address.street()).isEqualTo("Am Rheinhafen 3a"));
    }

    @Test
    void findIn_cityWithTwoWords_isKeptWhole() {
        assertThat(AddressRule.findIn("Königsallee 1\n40213 Düsseldorf Deutschland", postalCodes))
                .hasValueSatisfying(address -> assertThat(address.city()).isEqualTo("Düsseldorf"));
    }

    @Test
    void findIn_fiveDigitsThatAreNotAPostalCode_areIgnored() {
        // an article number or a price would otherwise become an address
        assertThat(AddressRule.findIn("Artikelnummer 99999 Lagerregal", postalCodes))
                .isEmpty();
    }

    @Test
    void findIn_postalCodeWithoutAStreet_stillYieldsTheCity() {
        assertThat(AddressRule.findIn("Unser Standort: 50667 Köln", postalCodes))
                .hasValueSatisfying(address -> {
                    assertThat(address.street()).isNull();
                    assertThat(address.city()).isEqualTo("Köln");
                    assertThat(address.state()).isEqualTo("DE-NW");
                });
    }

    @Test
    void findIn_twoAddresses_takesTheFirst() {
        String text = """
                Hafenstraße 14
                47809 Krefeld
                Zweigstelle:
                Königsallee 1
                40213 Düsseldorf
                """;

        assertThat(AddressRule.findIn(text, postalCodes))
                .hasValueSatisfying(address -> assertThat(address.city()).isEqualTo("Krefeld"));
    }

    @Test
    void findIn_noAddress_returnsEmpty() {
        assertThat(AddressRule.findIn("Rheinlager GmbH, Kontraktlogistik", postalCodes))
                .isEmpty();
    }
}
