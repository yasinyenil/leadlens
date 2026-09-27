package dev.leadlens.collection.internal.osm;

import dev.leadlens.campaign.RegionType;
import dev.leadlens.collection.spi.CampaignRunContext;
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
 * <p>Two rules from the doc are enforced here, both about not overloading a public service:
 * a name search is always combined with a primary tag, because a bare name regex over a Bundesland times out, and
 * only tags from {@link OsmTagCatalog} are used.
 */
@Component
class OverpassQueryBuilder {

    private static final Logger log = LoggerFactory.getLogger(OverpassQueryBuilder.class);
    private static final int TIMEOUT_SECONDS = 180;

    private final OsmTagCatalog catalog;

    OverpassQueryBuilder(OsmTagCatalog catalog) {
        this.catalog = catalog;
    }

    String build(CampaignRunContext context) {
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

        StringBuilder query =
                new StringBuilder("[out:json][timeout:").append(TIMEOUT_SECONDS).append("];\n");
        String area = regionPrefix(context.region(), query);
        // Every statement gets the exclusion, so "Solarium" never arrives, whichever line of the union found it.
        String exclude = nameFilter(context.negativeTerms())
                .map(regex -> "[\"name\"!~\"" + regex + "\",i]")
                .orElse("");

        query.append("(\n");
        for (String tag : tags) {
            OsmTagCatalog.Entry entry = catalog.find(tag).orElseThrow();
            query.append("  nwr[\"")
                    .append(entry.key())
                    .append("\"=\"")
                    .append(entry.value())
                    .append("\"]")
                    // A power plant is found for its operator, which is the company; a park without one is no lead.
                    .append(OsmTagCatalog.PLANT_SOURCE_KEY.equals(entry.key()) ? "[\"operator\"]" : "")
                    .append(exclude)
                    .append(area)
                    .append(";\n");
        }
        nameFilter(context.seedTerms()).ifPresent(regex -> {
            for (String key : catalog.primaryKeys().stream().sorted().toList()) {
                query.append("  nwr[\"name\"~\"")
                        .append(regex)
                        .append("\",i][\"")
                        .append(key)
                        .append("\"]")
                        .append(OsmTagCatalog.PLANT_SOURCE_KEY.equals(key) ? "[\"operator\"]" : "")
                        .append(exclude)
                        .append(area)
                        .append(";\n");
            }
        });
        query.append(");\nout center tags;");
        return query.toString();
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
