package dev.leadlens.collection.internal.osm;

import dev.leadlens.campaign.RegionType;
import dev.leadlens.collection.spi.CampaignRunContext;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Builds Overpass QL from a campaign's approved keywords and region (docs/08 §1).
 *
 * <p>Three rules from the doc are enforced here, all about not overloading a public service:
 * a name search is always combined with a primary tag, because a bare name regex over a Bundesland times out;
 * only tags from {@link OsmTagCatalog} are used; and every statement is its own query. A union of a dozen
 * statements over a whole Bundesland is refused by the public instance with "the server is probably too busy",
 * while the same statements asked one by one all answer (S3-14).
 */
@Component
class OverpassQueryBuilder {

    private static final Logger log = LoggerFactory.getLogger(OverpassQueryBuilder.class);
    private static final int TIMEOUT_SECONDS = 120;

    private final OsmTagCatalog catalog;

    OverpassQueryBuilder(OsmTagCatalog catalog) {
        this.catalog = catalog;
    }

    /** @return one complete query per statement, in the order they should be asked */
    List<String> build(CampaignRunContext context) {
        List<String> tags = context.osmTags().stream()
                .filter(tag -> {
                    boolean known = catalog.contains(tag);
                    if (!known) {
                        log.warn("Ignoring OSM tag '{}': it is not in osm-tag-catalog.json", tag);
                    }
                    return known;
                })
                .distinct()
                .toList();
        if (tags.isEmpty()) {
            throw new IllegalArgumentException(
                    "A campaign needs at least one approved OSM_TAG keyword from osm-tag-catalog.json");
        }

        StringBuilder areaDefinition = new StringBuilder();
        String area = regionPrefix(context.region(), areaDefinition);
        // Every statement gets the exclusion, so "Solarium" never arrives, whichever query found it.
        String exclude = nameFilter(context.negativeTerms())
                .map(regex -> "[\"name\"!~\"" + regex + "\",i]")
                .orElse("");

        List<String> statements = new ArrayList<>();
        for (String tag : tags) {
            OsmTagCatalog.Entry entry = catalog.find(tag).orElseThrow();
            statements.add("nwr[\"" + entry.key() + "\"=\"" + entry.value() + "\"]"
                    // A power plant is found for its operator, which is the company; a park without one is no lead.
                    + (OsmTagCatalog.PLANT_SOURCE_KEY.equals(entry.key()) ? "[\"operator\"]" : "")
                    + exclude
                    + area
                    + ";");
        }
        // A name regex is only asked of a radius. Over a Bundesland the public instance answers every one of these
        // with "Dispatcher_Client::request_read_and_idx::timeout. The server is probably too busy", because it has no
        // index on name and has to scan every element carrying the primary key: measured on DE-BW, ["industrial"] took
        // 110 s and ["office"], ["shop"], ["craft"] and ["building"] were refused outright (S3-19). Retrying them was
        // what saturated our four slots and left the whole run with connect timeouts. The terms are not lost: they are
        // what Jobsuche, Wikidata and the website crawl search by.
        if (context.region().type() == RegionType.RADIUS) {
            nameFilter(context.seedTerms()).ifPresent(regex -> {
                for (String key : catalog.primaryKeys().stream().sorted().toList()) {
                    statements.add("nwr[\"name\"~\"" + regex + "\",i][\"" + key + "\"]"
                            + (OsmTagCatalog.PLANT_SOURCE_KEY.equals(key) ? "[\"operator\"]" : "")
                            + exclude
                            + area
                            + ";");
                }
            });
        } else if (nameFilter(context.seedTerms()).isPresent()) {
            log.info(
                    "Overpass is asked for the {} approved tags only: a name regex over {} is refused by the public "
                            + "instance, so the search terms are left to the other sources",
                    tags.size(),
                    context.region().adminCode());
        }

        String header = "[out:json][timeout:" + TIMEOUT_SECONDS + "];\n" + areaDefinition;
        return statements.stream()
                .map(statement -> header + statement + "\nout center tags;")
                .toList();
    }

    /** Returns the area filter that every statement gets, and appends the area definition when one is needed. */
    private static String regionPrefix(CampaignRunContext.Region region, StringBuilder query) {
        if (region.type() == RegionType.ADMIN_AREA) {
            query.append("area[\"ISO3166-2\"=\"")
                    .append(region.adminCode())
                    .append("\"][\"admin_level\"=\"4\"]->.searchArea;\n");
            return "(area.searchArea)";
        }
        if (region.type() == RegionType.RADIUS) {
            return "(around:%d,%s,%s)"
                    .formatted(
                            region.radiusKm() * 1000,
                            format(region.centerLatitude()),
                            format(region.centerLongitude()));
        }
        throw new IllegalArgumentException("Region type " + region.type() + " is not supported by Overpass yet");
    }

    /** One case-insensitive alternation of the terms, or empty when there are none. */
    private static java.util.Optional<String> nameFilter(List<String> termsToMatch) {
        Set<String> terms = new LinkedHashSet<>();
        for (String term : termsToMatch) {
            String cleaned = term == null ? "" : term.trim();
            if (cleaned.length() >= 3) { // shorter terms match half of OSM
                terms.add(escape(cleaned));
            }
        }
        return terms.isEmpty() ? java.util.Optional.empty() : java.util.Optional.of(String.join("|", terms));
    }

    /** Keeps a term from breaking out of the quoted regex. */
    private static String escape(String term) {
        return term.replaceAll("[\\\\\"\\[\\]{}()*+?^$|.]", "");
    }

    private static String format(double coordinate) {
        return String.format(Locale.ROOT, "%.6f", coordinate);
    }

    /** Only for log messages: the tags a query will actually use. */
    static String describe(List<String> tags) {
        return tags.stream().sorted().collect(Collectors.joining(", "));
    }
}
