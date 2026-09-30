package dev.leadlens.collection.internal.wikidata;

import dev.leadlens.campaign.RegionType;
import dev.leadlens.collection.spi.CampaignRunContext;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Builds the SPARQL query of docs/08 §7: companies whose headquarters (P159) lie in the campaign's region and whose
 * industry (P452) or name contains one of the search terms. Dissolved companies (P576) are left out.
 *
 * <p>The industry is optional, not required. Requiring it meant a company could never be found by its name alone, which
 * is half of what the filter promises: of the 6,301 companies Wikidata puts in Baden-Württemberg only 1,629 carry an
 * industry, and "Müller – Die lila Logistik" is one of the ones that do not (S3-19).
 *
 * <p>Starts from the region, not from "every business in Wikidata": the places in a Bundesland (P131+) or around a
 * point ({@code wikibase:around}) are a few thousand, the businesses of the world are millions, and the service stops
 * a query after 60 s.
 */
final class WikidataQueryBuilder {

    private WikidataQueryBuilder() {}

    static String build(CampaignRunContext context, List<String> terms, int limit) {
        if (terms.isEmpty()) {
            throw new WikidataException("Wikidata searches by term, and the campaign has no approved search term");
        }
        return """
                PREFIX wd: <http://www.wikidata.org/entity/>
                PREFIX wdt: <http://www.wikidata.org/prop/direct/>
                PREFIX wikibase: <http://wikiba.se/ontology#>
                PREFIX bd: <http://www.bigdata.com/rdf#>
                PREFIX geo: <http://www.opengis.net/ont/geosparql#>
                PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
                SELECT ?company (SAMPLE(?name) AS ?label) (SAMPLE(?site) AS ?website)
                       (MAX(?staff) AS ?employees) (SAMPLE(?hqName) AS ?headquarters) (SAMPLE(?zip) AS ?postalCode)
                       (SAMPLE(?street) AS ?address) (SAMPLE(?coordinate) AS ?location)
                       (SAMPLE(?formName) AS ?legalForm)
                       (GROUP_CONCAT(DISTINCT ?industryName; separator="|") AS ?industries)
                WHERE {
                %s
                  ?company wdt:P159 ?hq .
                  FILTER NOT EXISTS { ?company wdt:P576 ?dissolved }
                  OPTIONAL { ?company rdfs:label ?nameDe FILTER(LANG(?nameDe) = "de") }
                  OPTIONAL { ?company rdfs:label ?nameEn FILTER(LANG(?nameEn) = "en") }
                  BIND(COALESCE(?nameDe, ?nameEn) AS ?name)
                  FILTER(BOUND(?name))
                  OPTIONAL {
                    ?company wdt:P452 ?industry .
                    ?industry rdfs:label ?industryName .
                    FILTER(LANG(?industryName) IN ("de", "en"))
                  }
                  # BIND only sees what is bound above it, so this has to stand after the OPTIONAL, not before:
                  # a company without an industry must reach the filter with an empty label, not with an error.
                  BIND(COALESCE(?industryName, "") AS ?industryLabel)
                  FILTER(%s)
                  OPTIONAL { ?company wdt:P856 ?site }
                  OPTIONAL { ?company wdt:P1128 ?staff }
                  OPTIONAL { ?hq rdfs:label ?hqName FILTER(LANG(?hqName) = "de") }
                  OPTIONAL { ?company wdt:P281 ?zip }
                  OPTIONAL { ?company wdt:P6375 ?street }
                  OPTIONAL { ?company wdt:P625 ?coordinate }
                  OPTIONAL { ?company wdt:P1454 ?form . ?form rdfs:label ?formName FILTER(LANG(?formName) = "de") }
                }
                GROUP BY ?company
                LIMIT %d
                """.formatted(region(context.region()), termFilter(terms), limit);
    }

    /** Binds ?hq to the places inside the region. */
    private static String region(CampaignRunContext.Region region) {
        if (region.type() == RegionType.ADMIN_AREA && region.adminCode() != null) {
            return """
                      ?state wdt:P300 "%s" .
                      ?hq wdt:P131+ ?state .
                    """.formatted(literal(region.adminCode()));
        }
        if (region.type() == RegionType.RADIUS
                && region.centerLatitude() != null
                && region.centerLongitude() != null
                && region.radiusKm() != null) {
            return """
                      SERVICE wikibase:around {
                        ?hq wdt:P625 ?hqLocation .
                        bd:serviceParam wikibase:center "Point(%s %s)"^^geo:wktLiteral .
                        bd:serviceParam wikibase:radius "%d" .
                      }
                    """.formatted(
                    coordinate(region.centerLongitude()), coordinate(region.centerLatitude()), region.radiusKm());
        }
        throw new WikidataException("Wikidata needs a Bundesland or a radius around a point");
    }

    /** Case-insensitive: a term in the name of an industry ("Logistik") or of the company itself. */
    private static String termFilter(List<String> terms) {
        return terms.stream()
                .map(term -> "\"" + literal(term.trim().toLowerCase(Locale.GERMAN)) + "\"")
                .map(term -> "CONTAINS(LCASE(?industryLabel), " + term + ") || CONTAINS(LCASE(?name), " + term + ")")
                .collect(Collectors.joining(" || "));
    }

    /** A SPARQL string literal's content: the terms are typed by the operator, so quotes must not end the literal. */
    static String literal(String value) {
        return value.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", " ")
                .replace("\r", " ");
    }

    private static String coordinate(double value) {
        return String.format(Locale.ROOT, "%.6f", value);
    }
}
