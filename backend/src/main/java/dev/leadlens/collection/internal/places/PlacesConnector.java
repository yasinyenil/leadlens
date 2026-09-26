package dev.leadlens.collection.internal.places;

import dev.leadlens.campaign.RegionType;
import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.WebsiteCrawls;
import dev.leadlens.collection.internal.GermanStates;
import dev.leadlens.collection.spi.CampaignRunContext;
import dev.leadlens.collection.spi.RawDocumentDraft;
import dev.leadlens.collection.spi.SourceConnector;
import dev.leadlens.shared.http.FetchResponse;
import dev.leadlens.shared.http.PoliteHttpClient;
import java.net.URI;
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
import tools.jackson.databind.node.ObjectNode;

/**
 * Google Places for discovery only (ADR-0008, docs/08 §8, S3-10). Text Search (New) with the smallest field mask
 * that helps: the place id and the website. The id is the only Places content we store (Google's terms allow it
 * indefinitely): one raw document per place, holding nothing but the id, so a re-run knows what it has seen. The
 * website is not stored: it goes straight to our own crawler, and the organization then comes from the company's
 * Impressum, like any crawled site. A place without a website therefore adds nothing, by design.
 *
 * <p>The API is documented (ADR-0014: its terms apply, not robots.txt). Our cost guard is {@code max-requests} per
 * run; the daily quota cap in the Cloud Console is the hard one.
 */
@Component
@EnableConfigurationProperties(PlacesProperties.class)
class PlacesConnector implements SourceConnector {

    private static final Logger log = LoggerFactory.getLogger(PlacesConnector.class);

    /** Places (New) bills by the fields asked for; these two are all the discovery needs. */
    static final String FIELD_MASK = "places.id,places.websiteUri,nextPageToken";

    /** The API's limit for a location bias circle. */
    private static final int MAX_RADIUS_METRES = 50_000;

    private final PoliteHttpClient http;
    private final PlacesProperties properties;
    private final WebsiteCrawls crawls;
    private final ObjectMapper json = new ObjectMapper();

    PlacesConnector(PoliteHttpClient http, PlacesProperties properties, WebsiteCrawls crawls) {
        this.http = http;
        this.properties = properties;
        this.crawls = crawls;
    }

    @Override
    public SourceType type() {
        return SourceType.PLACES;
    }

    @Override
    public Stream<RawDocumentDraft> fetch(CampaignRunContext context) {
        if (!properties.configured()) {
            throw new PlacesException("Google Places is optional and not configured: set GOOGLE_PLACES_API_KEY");
        }
        List<String> terms =
                context.seedTerms().stream().limit(properties.maxTerms()).toList();
        if (terms.isEmpty()) {
            throw new PlacesException("Places searches by term, and the campaign has no approved search term");
        }

        Map<String, RawDocumentDraft> byPlaceId = new LinkedHashMap<>();
        int requests = 0;
        int websites = 0;
        search:
        for (String term : terms) {
            String pageToken = null;
            for (int page = 1; page <= properties.maxPagesPerTerm(); page++) {
                if (requests == properties.maxRequests()) {
                    log.info(
                            "Places stopped at its budget of {} requests for campaign {}",
                            requests,
                            context.campaignId());
                    break search;
                }
                JsonNode result = search(request(term, context.region(), pageToken));
                requests++;
                for (JsonNode place : result.path("places")) {
                    String id = place.path("id").asString("");
                    if (id.isBlank() || byPlaceId.containsKey(id)) {
                        continue;
                    }
                    byPlaceId.put(id, draft(id));
                    String website = place.path("websiteUri").asString("");
                    if (!website.isBlank()) {
                        // used here and dropped: only our own crawl of the site is kept (ADR-0008)
                        crawls.enqueue(null, context.campaignId(), website);
                        websites++;
                    }
                }
                pageToken = result.path("nextPageToken").asString("");
                if (pageToken.isBlank()) {
                    break;
                }
            }
        }
        log.info(
                "Places found {} places ({} with a website to crawl) for campaign {} in {} requests",
                byPlaceId.size(),
                websites,
                context.campaignId(),
                requests);
        return byPlaceId.values().stream();
    }

    private JsonNode search(String body) {
        FetchResponse response = http.post(
                URI.create(properties.endpoint()),
                body,
                "application/json",
                Map.of("X-Goog-Api-Key", properties.apiKey(), "X-Goog-FieldMask", FIELD_MASK));
        if (!response.isSuccess()) {
            // the body can echo the request; the status is enough to act on and never contains the key
            throw new PlacesException("Google Places answered " + response.status());
        }
        return json.readTree(response.body());
    }

    /** The Text Search body: the term in the Bundesland by name, or the term with a location bias around the centre. */
    String request(String term, CampaignRunContext.Region region, @Nullable String pageToken) {
        ObjectNode body = json.createObjectNode();
        body.put("languageCode", "de");
        body.put("regionCode", "DE");
        body.put("pageSize", 20);
        if (region.type() == RegionType.ADMIN_AREA && region.adminCode() != null) {
            String state = GermanStates.name(region.adminCode())
                    .orElseThrow(() -> new PlacesException("Places knows no Bundesland " + region.adminCode()));
            body.put("textQuery", term + " in " + state);
        } else if (region.type() == RegionType.RADIUS
                && region.centerLatitude() != null
                && region.centerLongitude() != null
                && region.radiusKm() != null) {
            body.put("textQuery", term);
            ObjectNode circle = body.putObject("locationBias").putObject("circle");
            circle.putObject("center")
                    .put("latitude", region.centerLatitude())
                    .put("longitude", region.centerLongitude());
            circle.put("radius", Math.min(region.radiusKm() * 1000, MAX_RADIUS_METRES));
        } else {
            throw new PlacesException("Places needs a Bundesland or a radius around a point");
        }
        if (pageToken != null && !pageToken.isBlank()) {
            body.put("pageToken", pageToken);
        }
        return body.toString();
    }

    /** Nothing but the id: the only Places content we may keep (ADR-0008). */
    private RawDocumentDraft draft(String placeId) {
        return RawDocumentDraft.json(
                SourceType.PLACES,
                placeId,
                json.createObjectNode().put("placeId", placeId).toString());
    }
}
