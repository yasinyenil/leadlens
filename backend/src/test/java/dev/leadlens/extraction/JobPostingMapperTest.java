package dev.leadlens.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * docs/08 §3: a posting names its employer and where the work is; both are structured fields, nothing to guess.
 * The v4 cases stay: raw documents collected before the v6 migration are still read from the database (S3-14).
 */
class JobPostingMapperTest {

    private static final UUID DOCUMENT = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-09-26T10:00:00Z");

    private final JobPostingMapper mapper = new JobPostingMapper(new StaffingAgencyDetector());

    @Test
    void map_fullPosting_readsEmployerWorkplaceAndSignal() {
        JobPosting posting = mapper.map(DOCUMENT, """
                        {"refnr": "10001-1000123456-S", "titel": "Fachkraft für Lagerlogistik (m/w/d)",
                         "beruf": "Fachkraft - Lagerlogistik", "arbeitgeber": "Rheinlager Krefeld GmbH",
                         "aktuelleVeroeffentlichungsdatum": "2026-09-20",
                         "arbeitsort": {"plz": "47809", "ort": "Krefeld", "strasse": "Hafenstraße 14",
                                        "koordinaten": {"lat": 51.3401, "lon": 6.5912}}}
                        """, NOW).orElseThrow();

        OrganizationCandidate employer = posting.employer();
        assertThat(employer.name()).isEqualTo("Rheinlager Krefeld GmbH");
        assertThat(employer.rawDocumentId()).isEqualTo(DOCUMENT);
        assertThat(employer.address())
                .isEqualTo(new OrganizationCandidate.Address("Hafenstraße 14", "47809", "Krefeld", "DE"));
        assertThat(employer.latitude()).isEqualTo(51.3401);
        assertThat(employer.longitude()).isEqualTo(6.5912);
        assertThat(posting.refnr()).isEqualTo("10001-1000123456-S");
        assertThat(posting.title()).isEqualTo("Fachkraft für Lagerlogistik (m/w/d)");
        assertThat(posting.occupation()).isEqualTo("Fachkraft - Lagerlogistik");
        assertThat(posting.url()).isEqualTo("https://www.arbeitsagentur.de/jobsuche/jobdetail/10001-1000123456-S");
    }

    @Test
    void map_v6Posting_readsTheSameFieldsUnderTheirNewNames() {
        JobPosting posting = mapper.map(DOCUMENT, """
                        {"referenznummer": "10001-1000123456-S", "stellenangebotsTitel": "Fachkraft für Lagerlogistik (m/w/d)",
                         "hauptberuf": "Fachkraft - Lagerlogistik", "firma": "Rheinlager Krefeld GmbH",
                         "datumErsteVeroeffentlichung": "2026-09-20",
                         "stellenlokationen": [{"adresse": {"plz": "47809", "ort": "Krefeld", "strasse": "Hafenstraße",
                                                            "hausnummer": "14"},
                                                "breite": 51.3401, "laenge": 6.5912}]}
                        """, NOW).orElseThrow();

        // v6 renamed every field this mapper reads and split the street from the house number (S3-14)
        assertThat(posting.employer().name()).isEqualTo("Rheinlager Krefeld GmbH");
        assertThat(posting.employer().address())
                .isEqualTo(new OrganizationCandidate.Address("Hafenstraße 14", "47809", "Krefeld", "DE"));
        assertThat(posting.employer().latitude()).isEqualTo(51.3401);
        assertThat(posting.employer().longitude()).isEqualTo(6.5912);
        assertThat(posting.refnr()).isEqualTo("10001-1000123456-S");
        assertThat(posting.title()).isEqualTo("Fachkraft für Lagerlogistik (m/w/d)");
        assertThat(posting.occupation()).isEqualTo("Fachkraft - Lagerlogistik");
        assertThat(posting.publishedAt()).isEqualTo(Instant.parse("2026-09-19T22:00:00Z"));
    }

    @Test
    void map_v6PostingDatedOnlyByItsPublicationPeriod_usesThatDate() {
        JobPosting posting = mapper.map(DOCUMENT, """
                        {"referenznummer": "R-1", "firma": "Firma GmbH",
                         "veroeffentlichungszeitraum": {"von": "2026-09-20"}}
                        """, NOW).orElseThrow();

        assertThat(posting.publishedAt()).isEqualTo(Instant.parse("2026-09-19T22:00:00Z"));
    }

    @Test
    void map_publicationDate_isMidnightInGermany() {
        JobPosting posting = mapper.map(DOCUMENT, """
                        {"refnr": "R-1", "arbeitgeber": "Firma GmbH", "aktuelleVeroeffentlichungsdatum": "2026-09-20"}
                        """, NOW).orElseThrow();

        assertThat(posting.publishedAt()).isEqualTo(Instant.parse("2026-09-19T22:00:00Z"));
    }

    @Test
    void map_withoutDate_isDatedNow() {
        JobPosting posting = mapper.map(DOCUMENT, """
                        {"refnr": "R-1", "arbeitgeber": "Firma GmbH", "aktuelleVeroeffentlichungsdatum": "bald"}
                        """, NOW).orElseThrow();

        assertThat(posting.publishedAt()).isEqualTo(NOW);
    }

    @Test
    void map_withoutWorkplace_hasNoLocation() {
        JobPosting posting = mapper.map(DOCUMENT, """
                        {"refnr": "R-1", "arbeitgeber": "Firma GmbH", "beruf": "Lagerist/in"}
                        """, NOW).orElseThrow();

        assertThat(posting.employer().address()).isNull();
        assertThat(posting.employer().hasCoordinates()).isFalse();
        // no title: the occupation is the next best headline
        assertThat(posting.title()).isEqualTo("Lagerist/in");
    }

    @Test
    void map_halfACoordinate_isDropped() {
        JobPosting posting = mapper.map(DOCUMENT, """
                        {"refnr": "R-1", "arbeitgeber": "Firma GmbH",
                         "arbeitsort": {"ort": "Köln", "koordinaten": {"lat": 50.9}}}
                        """, NOW).orElseThrow();

        assertThat(posting.employer().hasCoordinates()).isFalse();
        assertThat(posting.employer().latitude()).isNull();
        assertThat(posting.employer().address().city()).isEqualTo("Köln");
    }

    @Test
    void map_withoutEmployer_isEmpty() {
        assertThat(mapper.map(DOCUMENT, """
                        {"refnr": "R-1", "arbeitgeber": " ", "titel": "Lagerhelfer"}
                        """, NOW)).isEmpty();
    }

    @Test
    void map_withoutRefnr_isEmpty() {
        assertThat(mapper.map(DOCUMENT, """
                        {"arbeitgeber": "Firma GmbH", "titel": "Lagerhelfer"}
                        """, NOW)).isEmpty();
    }

    @Test
    void map_agencyEmployer_flagsItWithTheNameAsEvidence() {
        JobPosting posting = mapper.map(DOCUMENT, """
                        {"refnr": "R-1", "arbeitgeber": "Westfalen Personalservice GmbH", "titel": "Lagerhelfer"}
                        """, NOW).orElseThrow();

        assertThat(posting.employer().staffingAgency()).isTrue();
        assertThat(posting.employer().evidence()).containsEntry("is_staffing_agency", "Westfalen Personalservice GmbH");
    }

    @Test
    void map_agencyTitle_flagsTheEmployer() {
        JobPosting posting = mapper.map(DOCUMENT, """
                        {"refnr": "R-1", "arbeitgeber": "Nord Personal GmbH",
                         "titel": "Staplerfahrer (m/w/d) in Arbeitnehmerüberlassung"}
                        """, NOW).orElseThrow();

        assertThat(posting.employer().staffingAgency()).isTrue();
        assertThat(posting.employer().evidence())
                .containsEntry("is_staffing_agency", "Staplerfahrer (m/w/d) in Arbeitnehmerüberlassung");
    }

    @Test
    void map_employerThatDeniesZeitarbeit_isNotFlagged() {
        JobPosting posting = mapper.map(DOCUMENT, """
                        {"refnr": "R-1", "arbeitgeber": "Rheinlager Krefeld GmbH",
                         "titel": "Staplerfahrer (m/w/d) - keine Zeitarbeit"}
                        """, NOW).orElseThrow();

        assertThat(posting.employer().staffingAgency()).isFalse();
        assertThat(posting.employer().evidence()).isEmpty();
    }
}
