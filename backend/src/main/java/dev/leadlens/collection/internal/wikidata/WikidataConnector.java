package dev.leadlens.collection.internal.wikidata;

import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.spi.CampaignRunContext;
import dev.leadlens.collection.spi.RawDocumentDraft;
import dev.leadlens.collection.spi.SourceConnector;
import dev.leadlens.shared.http.FetchResponse;
import dev.leadlens.shared.http.PoliteHttpClient;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Larger companies from Wikidata (docs/08 §7, S3-09): one SPARQL query per run for the campaign's region and search
 * terms. Each result row becomes a raw document keyed by its item id (Q…), so a re-run stores only what changed.
 *
 * <p>The Query Service is a documented API (ADR-0014: robots.txt does not apply, its usage policy does): one query at a
 * time, an identifying User-Agent with a contact address, both from {@link PoliteHttpClient}. The data is CC0.
 */
@Component
@EnableConfigurationProperties(WikidataProperties.class)
class WikidataConnector implements SourceConnector {

    private static final Logger log = LoggerFactory.getLogger(WikidataConnector.class);
    private static final String ENTITY = "http://www.wikidata.org/entity/";

    private final PoliteHttpClient http;
    private final WikidataProperties properties;
    private final ObjectMapper json = new ObjectMapper();

    WikidataConnector(PoliteHttpClient http, WikidataProperties properties) {
        this.http = http;
        this.properties = properties;
    }

    @Override
    public SourceType type() {
        return SourceType.WIKIDATA;
    }

    @Override
    public Stream<RawDocumentDraft> fetch(CampaignRunContext context) {
        List<String> terms =
                context.seedTerms().stream().limit(properties.maxTerms()).toList();
        String query = WikidataQueryBuilder.build(context, terms, properties.maxResults());
        URI uri = URI.create(properties.endpoint() + "?query=" + URLEncoder.encode(query, StandardCharsets.UTF_8));
        FetchResponse response = http.get(uri, Map.of("Accept", "application/sparql-results+json"));
        if (!response.isSuccess()) {
            throw new WikidataException("Wikidata answered " + response.status());
        }

        List<RawDocumentDraft> drafts = new ArrayList<>();
        for (JsonNode row : json.readTree(response.body()).path("results").path("bindings")) {
            String item = row.path("company").path("value").asString("");
            if (!item.startsWith(ENTITY)) {
                continue;
            }
            String id = item.substring(ENTITY.length());
            drafts.add(new RawDocumentDraft(
                    SourceType.WIKIDATA,
                    id,
                    "https://www.wikidata.org/wiki/" + id,
                    "application/sparql-results+json",
                    row.toString()));
        }
        log.info(
                "Wikidata found {} companies for campaign {} ({} terms)",
                drafts.size(),
                context.campaignId(),
                terms.size());
        return drafts.stream();
    }
}
