package dev.leadlens.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class WikidataEntityMapperTest {

    private static final UUID DOCUMENT = UUID.fromString("0199a000-0000-7000-8000-00000000d001");

    private final WikidataEntityMapper mapper = new WikidataEntityMapper();

    @Test
    void map_fullRow_readsNameWebsiteHeadquartersSizeAndIndustry() {
        OrganizationCandidate candidate = mapper.map(DOCUMENT, """
                        {"company": {"value": "http://www.wikidata.org/entity/Q100001"},
                         "label": {"value": "Rheinlager Logistik"},
                         "website": {"value": "https://www.rheinlager.de/"},
                         "employees": {"value": "1200"},
                         "headquarters": {"value": "Krefeld"},
                         "postalCode": {"value": "47809"},
                         "location": {"value": "Point(6.5912 51.3401)"},
                         "legalForm": {"value": "Gesellschaft mit beschränkter Haftung"},
                         "industries": {"value": "Logistik|logistics|Lagerhaltung"}}
                        """).orElseThrow();

        assertThat(candidate.name()).isEqualTo("Rheinlager Logistik");
        assertThat(candidate.legalForm()).isEqualTo("GmbH");
        assertThat(candidate.website()).isEqualTo("https://www.rheinlager.de/");
        assertThat(candidate.domain()).isEqualTo("rheinlager.de");
        assertThat(candidate.address()).isEqualTo(new OrganizationCandidate.Address(null, "47809", "Krefeld", "DE"));
        assertThat(candidate.latitude()).isEqualTo(51.3401);
        assertThat(candidate.longitude()).isEqualTo(6.5912);
        assertThat(candidate.employeeRange()).isEqualTo("1000+");
        assertThat(candidate.description()).isEqualTo("Industry: Logistik, Lagerhaltung");
        assertThat(candidate.evidence()).containsEntry("name", "Wikidata Q100001: Rheinlager Logistik");
        assertThat(candidate.people()).isEmpty();
        assertThat(candidate.emails()).isEmpty();
    }

    @Test
    void map_minimalRow_keepsOnlyWhatIsThere() {
        OrganizationCandidate candidate = mapper.map(DOCUMENT, """
                        {"company": {"value": "http://www.wikidata.org/entity/Q100002"},
                         "label": {"value": "Kühlhaus Köln"}}
                        """).orElseThrow();

        assertThat(candidate.address()).isNull();
        assertThat(candidate.hasCoordinates()).isFalse();
        assertThat(candidate.legalForm()).isNull();
        assertThat(candidate.employeeRange()).isNull();
    }

    @Test
    void map_noNameOrNoItem_isNothing() {
        assertThat(mapper.map(DOCUMENT, "{\"company\": {\"value\": \"http://www.wikidata.org/entity/Q1\"}}"))
                .isEqualTo(Optional.empty());
        assertThat(mapper.map(DOCUMENT, "{\"company\": {\"value\": \"t123\"}, \"label\": {\"value\": \"X\"}}"))
                .isEqualTo(Optional.empty());
    }

    @ParameterizedTest
    @CsvSource({
        "Gesellschaft mit beschränkter Haftung,GmbH",
        "GmbH & Co. KG,GmbH & Co. KG",
        "Aktiengesellschaft,AG",
        "Kommanditgesellschaft,KG",
        "Societas Europaea,SE",
        "Stiftung,"
    })
    void legalForm_label_isAbbreviatedOrLeftOpen(String label, String expected) {
        assertThat(WikidataEntityMapper.legalForm(label)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"5,1-9", "10,10-49", "249,50-249", "250,250-999", "1000,1000+", "0,", "n/a,"})
    void employeeRange_count_fallsIntoTheSchemaBuckets(String count, String expected) {
        assertThat(WikidataEntityMapper.employeeRange(count)).isEqualTo(expected);
    }
}
