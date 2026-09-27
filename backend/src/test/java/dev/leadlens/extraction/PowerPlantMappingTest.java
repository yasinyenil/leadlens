package dev.leadlens.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A wind farm or a solar park becomes a location of its operator, never a company of its own. */
class PowerPlantMappingTest {

    private final OsmElementMapper mapper = new OsmElementMapper();
    private final UUID documentId = UUID.randomUUID();

    @Test
    void map_windFarm_becomesItsOperator() {
        OrganizationCandidate candidate = mapper.map(documentId, """
                        {"type":"way","id":77,"center":{"lat":51.95,"lon":7.62},"tags":{
                          "power":"plant","plant:source":"wind","name":"Windpark Hohe Heide",
                          "operator":"Stadtwerke Münster GmbH"}}
                        """).orElseThrow();

        assertThat(candidate.name()).isEqualTo("Stadtwerke Münster GmbH");
        assertThat(candidate.siteOperator()).isTrue();
        assertThat(candidate.latitude()).isEqualTo(51.95);
        assertThat(candidate.osmId()).isEqualTo("way/77");
        // the park name names a place, not the company, so it is not recorded as an alias
        assertThat(candidate.aliases()).doesNotContain("Windpark Hohe Heide");
    }

    @Test
    void map_parkWithoutAName_isStillTakenForItsOperator() {
        assertThat(mapper.map(documentId, """
                        {"type":"way","id":78,"center":{"lat":51.9,"lon":7.6},"tags":{
                          "power":"plant","plant:source":"solar","operator":"Sonnenfeld Energie GmbH & Co. KG"}}
                        """))
                .hasValueSatisfying(
                        candidate -> assertThat(candidate.name()).isEqualTo("Sonnenfeld Energie GmbH & Co. KG"));
    }

    @Test
    void map_parkWithoutAnOperator_yieldsNothing() {
        assertThat(mapper.map(documentId, """
                        {"type":"way","id":79,"tags":{"power":"plant","plant:source":"solar",
                          "name":"Solarpark Am Kanal"}}
                        """)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Heinrich Brinkmann", "Familie Wehrmann", "H. Brinkmann"})
    void map_operatorThatIsAPerson_yieldsNothing(String operator) {
        // docs/12: a farmer running a park under their own name is a private person, not a lead
        assertThat(mapper.map(documentId, """
                        {"type":"way","id":80,"tags":{"power":"plant","plant:source":"solar",
                          "operator":"%s"}}
                        """.formatted(operator))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Stadtwerke Bocholt",
                "Bürgerwindpark Lindenau",
                "Energiegenossenschaft Münsterland eG",
                "RWE Renewables GmbH"
            })
    void looksLikeAnOrganization_businessOperators_areAccepted(String operator) {
        assertThat(OsmElementMapper.looksLikeAnOrganization(operator)).isTrue();
    }

    @Test
    void map_ordinaryCompany_isNotASiteOperator() {
        OrganizationCandidate candidate = mapper.map(documentId, """
                        {"type":"node","id":1,"tags":{"name":"Rheinlager GmbH","industrial":"warehouse",
                          "operator":"Rheinlager Holding"}}
                        """).orElseThrow();

        assertThat(candidate.siteOperator()).isFalse();
        assertThat(candidate.name()).isEqualTo("Rheinlager GmbH");
    }
}
