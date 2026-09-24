package dev.leadlens.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class OsmElementMapperTest {

    private final OsmElementMapper mapper = new OsmElementMapper();
    private final UUID documentId = UUID.randomUUID();

    @Test
    void map_nodeWithFullTags_readsNameAddressContactsAndCoordinates() {
        OrganizationCandidate candidate = mapper.map(documentId, """
                        {"type":"node","id":1234,"lat":51.3401,"lon":6.5912,"tags":{
                          "name":"Rheinlager Krefeld GmbH","industrial":"warehouse",
                          "addr:street":"Hafenstraße","addr:housenumber":"12",
                          "addr:postcode":"47809","addr:city":"Krefeld",
                          "website":"https://www.rheinlager-krefeld-gmbh.de/kontakt",
                          "phone":"02151 123456","operator":"Rheinlager Holding"}}
                        """).orElseThrow();

        assertThat(candidate.name()).isEqualTo("Rheinlager Krefeld GmbH");
        assertThat(candidate.address().street()).isEqualTo("Hafenstraße 12");
        assertThat(candidate.address().postalCode()).isEqualTo("47809");
        assertThat(candidate.address().city()).isEqualTo("Krefeld");
        assertThat(candidate.address().countryCode()).isEqualTo("DE");
        assertThat(candidate.latitude()).isEqualTo(51.3401);
        assertThat(candidate.longitude()).isEqualTo(6.5912);
        assertThat(candidate.osmId()).isEqualTo("node/1234");
        assertThat(candidate.aliases()).containsExactly("Rheinlager Holding");
    }

    @Test
    void map_germanPhoneNumber_isNormalisedToE164() {
        OrganizationCandidate candidate = mapper.map(documentId, """
                        {"type":"node","id":1,"tags":{"name":"Muster","phone":"02151 123456"}}
                        """).orElseThrow();

        assertThat(candidate.phones()).containsExactly("+492151123456");
    }

    @Test
    void map_unparseablePhoneNumber_isDroppedInsteadOfStoredWrong() {
        OrganizationCandidate candidate = mapper.map(documentId, """
                        {"type":"node","id":1,"tags":{"name":"Muster","phone":"bitte anrufen"}}
                        """).orElseThrow();

        assertThat(candidate.phones()).isEmpty();
    }

    @Test
    void map_wayWithCenter_usesTheCentreAsCoordinates() {
        OrganizationCandidate candidate = mapper.map(documentId, """
                        {"type":"way","id":99,"center":{"lat":51.4556,"lon":6.7412},
                         "tags":{"name":"Ruhr Logistikzentrum","building":"warehouse"}}
                        """).orElseThrow();

        assertThat(candidate.hasCoordinates()).isTrue();
        assertThat(candidate.latitude()).isEqualTo(51.4556);
        assertThat(candidate.osmId()).isEqualTo("way/99");
    }

    @Test
    void map_elementWithoutName_cannotBecomeAnOrganization() {
        assertThat(mapper.map(documentId, """
                {"type":"way","id":7,"tags":{"building":"warehouse"}}
                """)).isEmpty();
    }

    @Test
    void map_contactPrefixedTags_areUnderstoodToo() {
        OrganizationCandidate candidate = mapper.map(documentId, """
                        {"type":"relation","id":5,"tags":{"name":"Kölner Speditionshof",
                         "contact:website":"https://koelner-speditionshof.de",
                         "contact:email":"INFO@koelner-speditionshof.de"}}
                        """).orElseThrow();

        assertThat(candidate.website()).isEqualTo("https://koelner-speditionshof.de");
        assertThat(candidate.emails()).containsExactly("info@koelner-speditionshof.de");
    }

    @ParameterizedTest
    @CsvSource({
        "https://www.rheinlager-krefeld-gmbh.de/kontakt, rheinlager-krefeld-gmbh.de",
        "http://sub.depot.rheinlager-gmbh.de, rheinlager-gmbh.de",
        "https://muster-logistik.de, muster-logistik.de",
        "https://muster.co.uk, muster.co.uk"
    })
    void registrableDomain_realWebsite_isReducedToTheCompanyDomain(String website, String expected) {
        assertThat(OsmElementMapper.registrableDomain(website)).contains(expected);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://www.facebook.com/musterlogistik",
                "https://muster.jimdofree.com",
                "https://sites.google.com/view/muster",
                "not a url",
                "https://localhost"
            })
    void registrableDomain_platformOrInvalidUrl_isIgnored(String website) {
        // a platform domain would merge every company that uses it into one (docs/09 §5)
        assertThat(OsmElementMapper.registrableDomain(website)).isEmpty();
    }
}
