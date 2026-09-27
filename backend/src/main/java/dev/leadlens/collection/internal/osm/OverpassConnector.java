package dev.leadlens.collection.internal.osm;

import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.spi.CampaignRunContext;
import dev.leadlens.collection.spi.RawDocumentDraft;
import dev.leadlens.collection.spi.SourceConnector;
import dev.leadlens.shared.http.FetchResponse;
import dev.leadlens.shared.http.PoliteHttpClient;
import java.net.URI;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * OpenStreetMap via the Overpass API (docs/08 §1, ADR-0007: ODbL, attribution required).
 *
 * <p>The query is POSTed because Overpass QL does not fit in a URL, and it goes through
 * {@link PoliteHttpClient}, which keeps the fair-use rate limit and the identifying User-Agent.
 */
@Component
@EnableConfigurationProperties(OverpassProperties.class)
class OverpassConnector implements SourceConnector {

    private static final Logger log = LoggerFactory.getLogger(OverpassConnector.class);

    private final PoliteHttpClient http;
    private final OverpassQueryBuilder queryBuilder;
    private final OverpassProperties properties;
    private final ObjectMapper json = new ObjectMapper();

    OverpassConnector(PoliteHttpClient http, OverpassQueryBuilder queryBuilder, OverpassProperties properties) {
        this.http = http;
        this.queryBuilder = queryBuilder;
        this.properties = properties;
    }

    @Override
    public SourceType type() {
        return SourceType.OSM;
    }

    @Override
    public Stream<RawDocumentDraft> fetch(CampaignRunContext context) {
        String query = queryBuilder.build(context);
        log.info("Overpass query for campaign {} ({} characters)", context.campaignId(), query.length());

        FetchResponse response = http.post(
                URI.create(properties.endpoint()), "data=" + encode(query), "application/x-www-form-urlencoded");
        if (!response.isSuccess()) {
            throw new OverpassException(
                    "Overpass answered " + response.status() + " for campaign " + context.campaignId());
        }

        JsonNode elements = json.readTree(response.body()).path("elements");
        if (elements.isMissingNode() || !elements.isArray()) {
            throw new OverpassException("Overpass response has no elements array");
        }

        log.info("Overpass returned {} elements for campaign {}", elements.size(), context.campaignId());
        return elements.valueStream().map(this::toDraft).filter(java.util.Objects::nonNull);
    }

    /**
     * One raw document per element, keyed by {@code node/123} so a re-run can recognise it (docs/08 §1). Elements
     * without a name are dropped: an unnamed building cannot become an organization. A power plant is the exception:
     * it is kept for its operator, which is the company, and many parks carry no name of their own.
     */
    private RawDocumentDraft toDraft(JsonNode element) {
        String type = element.path("type").asString("");
        long id = element.path("id").asLong(0);
        if (type.isEmpty() || id == 0) {
            return null;
        }
        JsonNode tags = element.path("tags");
        boolean named = !tags.path("name").isMissingNode();
        boolean operatedPlant = !tags.path(OsmTagCatalog.PLANT_SOURCE_KEY).isMissingNode()
                && !tags.path("operator").isMissingNode();
        if (!named && !operatedPlant) {
            return null;
        }
        return RawDocumentDraft.json(SourceType.OSM, type + "/" + id, element.toString());
    }

    private static String encode(String query) {
        return java.net.URLEncoder.encode(query, java.nio.charset.StandardCharsets.UTF_8);
    }
}
