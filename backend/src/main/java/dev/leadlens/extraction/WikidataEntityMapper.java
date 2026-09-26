package dev.leadlens.extraction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Turns one row of the Wikidata query (S3-09, docs/08 §7) into a candidate. A pure function of its input, like the
 * OSM mapper, so {@code extraction} stays a leaf module (ADR-0012). Structured data: no LLM.
 */
@Component
public class WikidataEntityMapper {

    private static final String ENTITY = "http://www.wikidata.org/entity/";
    private static final Pattern POINT = Pattern.compile("Point\\(([-0-9.]+) ([-0-9.]+)\\)");

    /** Wikidata names the legal form in full; the organization stores the abbreviation an Impressum would show. */
    private static final Map<String, String> LEGAL_FORMS = new LinkedHashMap<>();

    static {
        // most specific first: "GmbH & Co. KG" also contains "Kommanditgesellschaft"
        LEGAL_FORMS.put("gmbh & co. kg", "GmbH & Co. KG");
        LEGAL_FORMS.put("kommanditgesellschaft auf aktien", "KGaA");
        LEGAL_FORMS.put("gesellschaft mit beschränkter haftung", "GmbH");
        LEGAL_FORMS.put("unternehmergesellschaft", "UG (haftungsbeschränkt)");
        LEGAL_FORMS.put("europäische gesellschaft", "SE");
        LEGAL_FORMS.put("societas europaea", "SE");
        LEGAL_FORMS.put("aktiengesellschaft", "AG");
        LEGAL_FORMS.put("kommanditgesellschaft", "KG");
        LEGAL_FORMS.put("offene handelsgesellschaft", "OHG");
        LEGAL_FORMS.put("eingetragener kaufmann", "e.K.");
        LEGAL_FORMS.put("eingetragene genossenschaft", "eG");
    }

    private final ObjectMapper json = new ObjectMapper();

    /** @return empty when the row has no item or no name */
    public Optional<OrganizationCandidate> map(UUID rawDocumentId, String rowJson) {
        JsonNode row = json.readTree(rowJson);
        String item = value(row, "company");
        String name = value(row, "label");
        if (item == null || !item.startsWith(ENTITY) || name == null) {
            return Optional.empty();
        }
        String id = item.substring(ENTITY.length());

        String website = value(row, "website");
        String domain = website == null
                ? null
                : OsmElementMapper.registrableDomain(website).orElse(null);
        String city = value(row, "headquarters");
        OrganizationCandidate.Address headquarters =
                new OrganizationCandidate.Address(value(row, "address"), value(row, "postalCode"), city, "DE");
        Double[] point = point(value(row, "location"));

        Map<String, String> evidence = new LinkedHashMap<>();
        evidence.put("name", "Wikidata " + id + ": " + name);
        if (website != null) {
            evidence.put("website", "Wikidata " + id + ", official website (P856)");
        }
        if (city != null) {
            evidence.put("location", "Wikidata " + id + ", headquarters (P159): " + city);
        }

        return Optional.of(OrganizationCandidate.fromWikidata(
                rawDocumentId,
                name,
                legalForm(value(row, "legalForm")),
                website,
                domain,
                headquarters.isEmpty() ? null : headquarters,
                point == null ? null : point[1],
                point == null ? null : point[0],
                description(value(row, "industries")),
                employeeRange(value(row, "employees")),
                evidence));
    }

    static @Nullable String legalForm(@Nullable String label) {
        if (label == null) {
            return null;
        }
        String lower = label.toLowerCase(Locale.GERMAN);
        return LEGAL_FORMS.entrySet().stream()
                .filter(e -> lower.contains(e.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    /** docs/07 {@code organization.employee_range}: 1-9, 10-49, 50-249, 250-999, 1000+. */
    static @Nullable String employeeRange(@Nullable String employees) {
        if (employees == null) {
            return null;
        }
        double count;
        try {
            count = Double.parseDouble(employees);
        } catch (NumberFormatException e) {
            return null;
        }
        if (count < 1) {
            return null;
        }
        if (count < 10) {
            return "1-9";
        }
        if (count < 50) {
            return "10-49";
        }
        if (count < 250) {
            return "50-249";
        }
        return count < 1000 ? "250-999" : "1000+";
    }

    /** "Logistik|logistics|Lagerhaltung" → "Industry: Logistik, Lagerhaltung" (German and English labels, deduplicated). */
    static @Nullable String description(@Nullable String industries) {
        if (industries == null || industries.isBlank()) {
            return null;
        }
        List<String> unique = new ArrayList<>();
        for (String industry : industries.split("\\|")) {
            String trimmed = industry.trim();
            if (!trimmed.isEmpty() && unique.stream().noneMatch(u -> sameWord(u, trimmed))) {
                unique.add(trimmed);
            }
        }
        return unique.isEmpty()
                ? null
                : "Industry: " + String.join(", ", unique.subList(0, Math.min(5, unique.size())));
    }

    /** "Logistik" and "logistics" are the same industry in two languages; a shared stem of 6 letters says so. */
    private static boolean sameWord(String a, String b) {
        String x = a.toLowerCase(Locale.ROOT);
        String y = b.toLowerCase(Locale.ROOT);
        int stem = Math.min(6, Math.min(x.length(), y.length()));
        return x.equals(y) || (stem >= 5 && x.regionMatches(0, y, 0, stem));
    }

    /** WKT "Point(lon lat)" → [lon, lat]. */
    private static Double @Nullable [] point(@Nullable String wkt) {
        if (wkt == null) {
            return null;
        }
        Matcher m = POINT.matcher(wkt);
        return m.find() ? new Double[] {Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2))} : null;
    }

    private static @Nullable String value(JsonNode row, String field) {
        String text = row.path(field).path("value").asString("");
        return text.isBlank() ? null : text.trim();
    }
}
