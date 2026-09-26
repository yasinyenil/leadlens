package dev.leadlens.collection.internal.jobsuche;

import dev.leadlens.campaign.RegionType;
import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.spi.CampaignRunContext;
import dev.leadlens.collection.spi.RawDocumentDraft;
import dev.leadlens.collection.spi.SourceConnector;
import dev.leadlens.shared.geo.Geocoder;
import dev.leadlens.shared.geo.GeocodingException;
import dev.leadlens.shared.http.FetchResponse;
import dev.leadlens.shared.http.PoliteHttpClient;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Job postings from the Bundesagentur für Arbeit (docs/08 §3). A company that is hiring for a warehouse is a company
 * with a warehouse, so each posting becomes an organization candidate (the employer) and a JOB_POSTING signal.
 *
 * <p>One search per approved SEED/EXPANDED term, paged up to {@link JobsucheProperties#maxPages()}. A posting found by
 * two terms is stored once, keyed by its {@code refnr}. Politeness (1 req/s, identifying User-Agent) comes from
 * {@link PoliteHttpClient}; the host is a documented API, so robots.txt does not apply (ADR-0014). A radius
 * campaign searches {@code umkreis} km around the place at its centre (S2-09).
 */
@Component
@EnableConfigurationProperties(JobsucheProperties.class)
class JobsucheConnector implements SourceConnector {

    private static final Logger log = LoggerFactory.getLogger(JobsucheConnector.class);

    /** The API's "wo" takes a place name; a Bundesland name searches the whole state. */
    private static final Map<String, String> BUNDESLAENDER = Map.ofEntries(
            Map.entry("DE-BW", "Baden-Württemberg"),
            Map.entry("DE-BY", "Bayern"),
            Map.entry("DE-BE", "Berlin"),
            Map.entry("DE-BB", "Brandenburg"),
            Map.entry("DE-HB", "Bremen"),
            Map.entry("DE-HH", "Hamburg"),
            Map.entry("DE-HE", "Hessen"),
            Map.entry("DE-MV", "Mecklenburg-Vorpommern"),
            Map.entry("DE-NI", "Niedersachsen"),
            Map.entry("DE-NW", "Nordrhein-Westfalen"),
            Map.entry("DE-RP", "Rheinland-Pfalz"),
            Map.entry("DE-SL", "Saarland"),
            Map.entry("DE-SN", "Sachsen"),
            Map.entry("DE-ST", "Sachsen-Anhalt"),
            Map.entry("DE-SH", "Schleswig-Holstein"),
            Map.entry("DE-TH", "Thüringen"));

    private final PoliteHttpClient http;
    private final JobsucheProperties properties;
    private final Geocoder geocoder;
    private final ObjectMapper json = new ObjectMapper();

    JobsucheConnector(PoliteHttpClient http, JobsucheProperties properties, Geocoder geocoder) {
        this.http = http;
        this.properties = properties;
        this.geocoder = geocoder;
    }

    @Override
    public SourceType type() {
        return SourceType.JOBSUCHE;
    }

    @Override
    public Stream<RawDocumentDraft> fetch(CampaignRunContext context) {
        Area where = where(context.region());
        List<String> terms =
                context.seedTerms().stream().limit(properties.maxTerms()).toList();
        if (terms.isEmpty()) {
            throw new JobsucheException("Jobsuche searches by term, and the campaign has no approved search term");
        }

        Map<String, RawDocumentDraft> byRefnr = new LinkedHashMap<>();
        for (String term : terms) {
            for (int page = 1; page <= properties.maxPages(); page++) {
                JsonNode result = search(term, where, page);
                List<JsonNode> postings = new ArrayList<>();
                result.path("stellenangebote").forEach(postings::add);
                postings.forEach(posting -> toDraft(posting).ifPresent(d -> byRefnr.putIfAbsent(d.externalId(), d)));
                long total = result.path("maxErgebnisse").asLong(0);
                if (postings.size() < properties.pageSize() || (long) page * properties.pageSize() >= total) {
                    break;
                }
            }
        }
        log.info(
                "Jobsuche found {} postings for campaign {} ({} terms, {})",
                byRefnr.size(),
                context.campaignId(),
                terms.size(),
                where);
        return byRefnr.values().stream();
    }

    private JsonNode search(String term, Area where, int page) {
        URI uri = URI.create(properties.endpoint()
                + "?was=" + encode(term)
                + "&wo=" + encode(where.place())
                + (where.radiusKm() == null ? "" : "&umkreis=" + where.radiusKm())
                + "&angebotsart=1" // 1 = employment, not apprenticeships or self-employment
                + "&veroeffentlichtseit=" + properties.publishedWithinDays()
                + "&page=" + page
                + "&size=" + properties.pageSize());
        FetchResponse response = http.get(uri, Map.of("X-API-Key", properties.apiKey()));
        if (response.status() == 404 || response.status() == 204) {
            return json.createObjectNode(); // the API answers "no results" this way for an unknown term
        }
        if (!response.isSuccess()) {
            throw new JobsucheException("Jobsuche answered " + response.status() + " for \"" + term + "\"");
        }
        return json.readTree(response.body());
    }

    /**
     * The search area as the API understands it: a place name, and for a radius campaign the radius around it. The
     * API wants the place by name, so a radius campaign's centre is named by reverse geocoding (S2-09, cached).
     */
    private Area where(CampaignRunContext.Region region) {
        if (region.type() == RegionType.ADMIN_AREA && region.adminCode() != null) {
            String name = BUNDESLAENDER.get(region.adminCode());
            if (name != null) {
                return new Area(name, null);
            }
        }
        if (region.type() == RegionType.RADIUS
                && region.centerLatitude() != null
                && region.centerLongitude() != null
                && region.radiusKm() != null) {
            try {
                return geocoder.placeName(region.centerLatitude(), region.centerLongitude())
                        .map(place -> new Area(place, region.radiusKm()))
                        .orElseThrow(() -> new JobsucheException(
                                "Jobsuche searches around a place, and no place is known at the campaign's centre"));
            } catch (GeocodingException unavailable) {
                throw new JobsucheException(
                        "The campaign's centre could not be named for Jobsuche: " + unavailable.getMessage());
            }
        }
        throw new JobsucheException("Jobsuche needs a Bundesland or a radius around a place");
    }

    /** @param radiusKm the API's {@code umkreis}; null searches the named area itself */
    private record Area(String place, @Nullable Integer radiusKm) {

        @Override
        public String toString() {
            return radiusKm == null ? place : radiusKm + " km around " + place;
        }
    }

    /** A posting without an employer cannot become an organization, and one without a refnr cannot be deduplicated. */
    private java.util.Optional<RawDocumentDraft> toDraft(JsonNode posting) {
        String refnr = posting.path("refnr").asString("");
        String employer = posting.path("arbeitgeber").asString("");
        if (refnr.isBlank() || employer.isBlank()) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(RawDocumentDraft.json(SourceType.JOBSUCHE, refnr, posting.toString()));
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
