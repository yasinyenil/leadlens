package dev.leadlens.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CsvRowMapperTest {

    private final CsvRowMapper mapper = new CsvRowMapper();

    @Test
    void map_fullRow_normalisesEveryField() {
        OrganizationCandidate candidate = mapper.map(UUID.randomUUID(), """
                        {"name": "Rheinlager Krefeld GmbH", "website": "www.rheinlager.de",
                         "street": "Hafenstraße 12", "postalCode": "47809", "city": "Krefeld",
                         "phone": "02151 555123 / 0171 1234567", "email": "Info@Rheinlager.de; kein-email",
                         "description": "Kontraktlogistik", "sourceLabel": "LogiMAT 2026", "row": 12}
                        """).orElseThrow();

        assertThat(candidate.name()).isEqualTo("Rheinlager Krefeld GmbH");
        assertThat(candidate.website()).isEqualTo("https://www.rheinlager.de");
        assertThat(candidate.domain()).isEqualTo("rheinlager.de");
        assertThat(candidate.phones()).containsExactly("+492151555123", "+491711234567");
        assertThat(candidate.emails()).containsExactly("info@rheinlager.de");
        assertThat(candidate.address().postalCode()).isEqualTo("47809");
        assertThat(candidate.address().city()).isEqualTo("Krefeld");
        assertThat(candidate.description()).isEqualTo("Kontraktlogistik");
        assertThat(candidate.evidence()).containsEntry("name", "LogiMAT 2026, row 12");
        assertThat(candidate.hasCoordinates()).isFalse();
    }

    @Test
    void map_nameOnly_isEnough() {
        OrganizationCandidate candidate = mapper.map(UUID.randomUUID(), "{\"name\": \"Muster Spedition\"}")
                .orElseThrow();

        assertThat(candidate.address()).isNull();
        assertThat(candidate.website()).isNull();
        assertThat(candidate.phones()).isEmpty();
    }

    @Test
    void map_withoutName_isEmpty() {
        assertThat(mapper.map(UUID.randomUUID(), "{\"name\": \"  \", \"city\": \"Krefeld\"}"))
                .isEmpty();
    }

    @Test
    void map_freeMailDomain_isNotTheCompanysDomain() {
        OrganizationCandidate candidate = mapper.map(
                        UUID.randomUUID(),
                        "{\"name\": \"Muster Spedition\", \"website\": \"muster-spedition.jimdo.com\"}")
                .orElseThrow();

        assertThat(candidate.website()).isEqualTo("https://muster-spedition.jimdo.com");
        assertThat(candidate.domain()).isNull();
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "https://rheinlager.de|https://rheinlager.de",
                "HTTP://rheinlager.de|HTTP://rheinlager.de",
                "rheinlager.de|https://rheinlager.de",
                "keine Website|",
                "-|"
            })
    void website_spreadsheetValues_getASchemeOrAreDropped(String raw, String expected) {
        assertThat(CsvRowMapper.website(raw)).isEqualTo(expected);
    }
}
