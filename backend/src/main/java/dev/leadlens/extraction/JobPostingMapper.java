package dev.leadlens.extraction;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Turns one Jobsuche posting into a {@link JobPosting} (docs/08 §3). Structured source, so no LLM; a pure function of
 * its input, so {@code extraction} stays a leaf module (ADR-0012).
 */
@Component
public class JobPostingMapper {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final String DETAIL_URL = "https://www.arbeitsagentur.de/jobsuche/jobdetail/";

    private final ObjectMapper json = new ObjectMapper();
    private final StaffingAgencyDetector staffing;

    public JobPostingMapper(StaffingAgencyDetector staffing) {
        this.staffing = staffing;
    }

    /**
     * @param now the time a posting without a publication date is dated to; a clock rather than
     *     {@code Instant.now()} keeps this testable
     * @return empty when the posting names no employer or has no reference number
     */
    public Optional<JobPosting> map(UUID rawDocumentId, String postingJson, Instant now) {
        JsonNode posting = json.readTree(postingJson);
        String employer = text(posting, "firma", "arbeitgeber");
        String refnr = text(posting, "referenznummer", "refnr");
        if (employer == null || refnr == null) {
            return Optional.empty();
        }

        // v6 lists every workplace of a posting; the first one is where the company is reachable. Documents stored
        // while the app still spoke v4 carry a single "arbeitsort" instead and are read by that name (S3-14).
        JsonNode location = posting.path("stellenlokationen").path(0);
        JsonNode place = location.isMissingNode() ? posting.path("arbeitsort") : location.path("adresse");
        OrganizationCandidate.Address workplace =
                new OrganizationCandidate.Address(street(place), text(place, "plz"), text(place, "ort"), "DE");
        JsonNode coordinates = place.path("koordinaten");
        Double latitude = number(location, "breite", number(coordinates, "lat"));
        Double longitude = number(location, "laenge", number(coordinates, "lon"));
        if (latitude == null || longitude == null) {
            latitude = null;
            longitude = null;
        }

        String title = Optional.ofNullable(text(posting, "stellenangebotsTitel", "titel"))
                .or(() -> Optional.ofNullable(text(posting, "hauptberuf", "beruf")))
                .orElse("Job posting");
        // S2-02: "Lagerhelfer (m/w/d) in Arbeitnehmerüberlassung" or an employer called "… Personalservice GmbH" is
        // an agency filling someone else's warehouse. The whole title is the evidence, so the operator sees why.
        String staffingEvidence = staffing.match(employer)
                .map(hit -> employer)
                .or(() -> staffing.match(title).map(hit -> title))
                .orElse(null);
        OrganizationCandidate candidate = OrganizationCandidate.fromJobPosting(
                rawDocumentId, employer, workplace.isEmpty() ? null : workplace, latitude, longitude, staffingEvidence);
        return Optional.of(new JobPosting(
                candidate,
                refnr,
                title,
                text(posting, "hauptberuf", "beruf"),
                DETAIL_URL + URLEncoder.encode(refnr, StandardCharsets.UTF_8),
                publishedAt(posting, now)));
    }

    /** The BA publishes a date without a time; midnight in Germany is when it became visible. */
    private static Instant publishedAt(JsonNode posting, Instant now) {
        String date = text(posting, "datumErsteVeroeffentlichung", "aktuelleVeroeffentlichungsdatum");
        if (date == null) {
            date = text(posting.path("veroeffentlichungszeitraum"), "von");
        }
        if (date == null) {
            return now;
        }
        try {
            return LocalDate.parse(date).atStartOfDay(BERLIN).toInstant();
        } catch (DateTimeParseException unreadable) {
            return now;
        }
    }

    /** v6 splits the street and the house number; v4 had them in one field. */
    private static @Nullable String street(JsonNode place) {
        String street = text(place, "strasse");
        String number = text(place, "hausnummer");
        if (street == null) {
            return null;
        }
        return number == null ? street : street + " " + number;
    }

    /** The first of the given fields that is present, so v6 and stored v4 documents are both read. */
    private static @Nullable String text(JsonNode node, String... fields) {
        for (String field : fields) {
            String value = node.path(field).asString("").trim();
            if (!value.isEmpty()) {
                return value;
            }
        }
        return null;
    }

    private static @Nullable Double number(JsonNode node, String field, @Nullable Double fallback) {
        JsonNode value = node.path(field);
        if (!value.isNumber()) {
            return fallback; // a conditional expression here would unbox the fallback and throw on null
        }
        return value.asDouble();
    }

    private static @Nullable Double number(JsonNode node, String field) {
        return number(node, field, null);
    }
}
