package dev.leadlens.collection.internal.osm;

import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.spi.CampaignRunContext;
import dev.leadlens.collection.spi.RawDocumentDraft;
import dev.leadlens.collection.spi.SourceConnector;
import dev.leadlens.shared.http.FetchResponse;
import dev.leadlens.shared.http.PoliteHttpClient;
import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * OpenStreetMap via the Overpass API (docs/08 §1, ADR-0007: ODbL, attribution required).
 *
 * <p>Each query is POSTed because Overpass QL does not fit in a URL, and it goes through
 * {@link PoliteHttpClient}, which keeps the fair-use rate limit and the identifying User-Agent.
 *
 * <p>A campaign is asked as one query per statement rather than as one union (S3-14). The public instance refuses a
 * big union over a Bundesland with "the server is probably too busy" while answering the same statements one by one,
 * and a statement that still fails then costs only its own tag instead of the whole run. Before each query the
 * instance is asked for a free slot, because it runs only a few queries at a time per client and answers 429 while
 * they are busy.
 */
@Component
@EnableConfigurationProperties(OverpassProperties.class)
class OverpassConnector implements SourceConnector {

    private static final Logger log = LoggerFactory.getLogger(OverpassConnector.class);
    private static final Pattern ERROR_LINE = Pattern.compile("Error</strong>:\\s*([^<]+)");
    private static final int GIVE_UP_AFTER_FAILURES_IN_A_ROW = 2;

    /**
     * docs/08 §1: one query at a time. The rate limit in {@link PoliteHttpClient} only spaces out when queries
     * start, so two campaigns running at once still had two queries in flight and earned 429 and 504 from each
     * other (S3-14). The connector is a singleton, so this lock is app-wide.
     */
    private final java.util.concurrent.locks.ReentrantLock oneQueryAtATime =
            new java.util.concurrent.locks.ReentrantLock(true);

    private final PoliteHttpClient http;
    private final OverpassQueryBuilder queryBuilder;
    private final OverpassProperties properties;
    private final Sleep sleep;
    private final ObjectMapper json = new ObjectMapper();

    // Two constructors, so Spring is told which one to use; the other is for tests that must not wait for real.
    @Autowired
    OverpassConnector(PoliteHttpClient http, OverpassQueryBuilder queryBuilder, OverpassProperties properties) {
        this(http, queryBuilder, properties, Sleep.real());
    }

    OverpassConnector(
            PoliteHttpClient http, OverpassQueryBuilder queryBuilder, OverpassProperties properties, Sleep sleep) {
        this.http = http;
        this.queryBuilder = queryBuilder;
        this.properties = properties;
        this.sleep = sleep;
    }

    @Override
    public SourceType type() {
        return SourceType.OSM;
    }

    @Override
    public Stream<RawDocumentDraft> fetch(CampaignRunContext context) {
        List<String> queries = queryBuilder.build(context);
        log.info("Overpass: {} queries for campaign {}", queries.size(), context.campaignId());

        // An element found by two statements (a warehouse that is also named "…Logistik") is stored once.
        Map<String, RawDocumentDraft> byExternalId = new LinkedHashMap<>();
        int failed = 0;
        int succeeded = 0;
        int failedInARow = 0;
        String firstFailure = null;
        for (String query : queries) {
            oneQueryAtATime.lock();
            try {
                for (JsonNode element : elementsOf(awaitSlot(), query, context)) {
                    RawDocumentDraft draft = toDraft(element);
                    if (draft != null) {
                        byExternalId.putIfAbsent(draft.externalId(), draft);
                    }
                }
                succeeded++;
                failedInARow = 0;
            } catch (RuntimeException refused) {
                // One tag the instance would not answer must not cost the campaign its other tags.
                failed++;
                failedInARow++;
                if (firstFailure == null) {
                    firstFailure = refused.getMessage();
                }
                log.warn(
                        "Overpass refused one of {} queries for campaign {}: {}",
                        queries.size(),
                        context.campaignId(),
                        refused.getMessage());
            } finally {
                oneQueryAtATime.unlock();
            }
            // Two in a row is not one heavy tag, it is an instance that has stopped answering us — and every further
            // query makes that worse, because the queries keeping it busy are our own (S3-19).
            if (failedInARow >= GIVE_UP_AFTER_FAILURES_IN_A_ROW) {
                log.warn(
                        "Overpass refused {} queries in a row for campaign {}; the remaining ones are not asked",
                        failedInARow,
                        context.campaignId());
                break;
            }
            if (byExternalId.size() >= properties.maxElements()) {
                log.warn(
                        "Overpass reached the maximum of {} elements for campaign {}; the remaining queries are skipped",
                        properties.maxElements(),
                        context.campaignId());
                break;
            }
        }

        if (succeeded == 0) {
            throw new OverpassException("Overpass answered none of the " + queries.size() + " queries for campaign "
                    + context.campaignId() + ": " + firstFailure);
        }
        log.info(
                "Overpass returned {} elements for campaign {} ({} of {} queries failed)",
                byExternalId.size(),
                context.campaignId(),
                failed,
                queries.size());
        return byExternalId.values().stream();
    }

    /**
     * Waits until the instance has a slot free, so the next query is answered instead of refused with 429.
     *
     * @return the interpreter to send the query to: the server that answered the status call, when it names itself.
     *     {@code overpass-api.de} is two servers with separate slot budgets, so reading the slots of one and then
     *     querying the other makes the wait meaningless (S3-19)
     */
    private String awaitSlot() {
        Duration wait;
        String endpoint = properties.endpoint();
        try {
            FetchResponse status = http.get(URI.create(OverpassSlots.statusEndpointOf(endpoint)));
            wait = status.isSuccess() ? OverpassSlots.waitFor(status.body()) : Duration.ZERO;
            endpoint = OverpassSlots.announcedHost(status.body())
                    .filter(http::isKnownApiHost) // never send a query somewhere robots.txt has not been asked about
                    .map(host -> OverpassSlots.interpreterOn(properties.endpoint(), host))
                    .orElse(endpoint);
        } catch (RuntimeException statusUnavailable) {
            // An instance that does not answer /api/status is asked anyway; its rate limit then applies as before.
            log.debug("Overpass status is unavailable: {}", statusUnavailable.getMessage());
            return endpoint;
        }
        if (wait.isZero()) {
            return endpoint;
        }
        if (wait.compareTo(properties.maxSlotWait()) > 0) {
            log.info(
                    "Overpass announced a wait of {}, waiting the configured maximum of {}",
                    wait,
                    properties.maxSlotWait());
            wait = properties.maxSlotWait();
        }
        log.info("Overpass has no free slot, waiting {}", wait);
        sleep.forDuration(wait);
        return endpoint;
    }

    private JsonNode elementsOf(String endpoint, String query, CampaignRunContext context) {
        FetchResponse response =
                http.post(URI.create(endpoint), "data=" + encode(query), "application/x-www-form-urlencoded");
        if (!response.isSuccess()) {
            throw new OverpassException("Overpass answered " + response.status() + " for campaign "
                    + context.campaignId() + ": " + reason(response.body()));
        }
        // A busy instance also reports an error inside a 200 response, as an HTML page or as a "remark".
        if (!response.body().stripLeading().startsWith("{")) {
            throw new OverpassException("Overpass answered with an error instead of data: " + reason(response.body()));
        }
        JsonNode body = json.readTree(response.body());
        String remark = body.path("remark").asString("");
        if (remark.toLowerCase(Locale.ROOT).contains("error")
                || remark.toLowerCase(Locale.ROOT).contains("timed out")) {
            throw new OverpassException("Overpass answered with a remark: " + remark);
        }
        JsonNode elements = body.path("elements");
        if (elements.isMissingNode() || !elements.isArray()) {
            throw new OverpassException("Overpass response has no elements array");
        }
        return elements;
    }

    /** The one useful sentence out of an Overpass error page, for the message the operator reads on the dashboard. */
    private static String reason(String body) {
        Matcher error = ERROR_LINE.matcher(body);
        if (error.find()) {
            return error.group(1).trim();
        }
        String text = body.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        return text.length() > 200 ? text.substring(0, 200) + "…" : text;
    }

    /**
     * One raw document per element, keyed by {@code node/123} so a re-run can recognise it (docs/08 §1). Elements
     * without a name are dropped: an unnamed building cannot become an organization. A power plant is the exception:
     * it is kept for its operator, which is the company, and many parks carry no name of their own.
     */
    private @Nullable RawDocumentDraft toDraft(JsonNode element) {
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

    /** Waiting for a slot, as an interface so a test does not have to wait for real. */
    interface Sleep {

        void forDuration(Duration duration);

        static Sleep real() {
            return duration -> {
                try {
                    Thread.sleep(duration);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new OverpassException("Waiting for an Overpass slot was interrupted");
                }
            };
        }
    }
}
