package dev.leadlens.extraction;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Turns one imported CSV row into a candidate (S2-10). The row was mapped to LeadLens fields at upload, so this only
 * normalises: a website gets a scheme and a registrable domain, phone numbers become E.164, an email must at least
 * look like one. A pure function of its input, like {@link OsmElementMapper} (ADR-0012).
 *
 * <p>A cell may hold several phone numbers or emails, separated by commas, semicolons or slashes, as spreadsheets do.
 */
@Component
public class CsvRowMapper {

    private final ObjectMapper json = new ObjectMapper();

    /** @return empty when the row has no company name */
    public Optional<OrganizationCandidate> map(UUID rawDocumentId, String rowJson) {
        JsonNode row = json.readTree(rowJson);
        String name = text(row, "name");
        if (name == null) {
            return Optional.empty();
        }
        String website = website(text(row, "website"));
        String domain = website == null
                ? null
                : OsmElementMapper.registrableDomain(website).orElse(null);

        LinkedHashSet<String> phones = new LinkedHashSet<>();
        for (String part : split(text(row, "phone"))) {
            OsmElementMapper.toE164(part).ifPresent(phones::add);
        }
        LinkedHashSet<String> emails = new LinkedHashSet<>();
        for (String part : split(text(row, "email"))) {
            if (part.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
                emails.add(part.toLowerCase(Locale.ROOT));
            }
        }
        OrganizationCandidate.Address address = new OrganizationCandidate.Address(
                text(row, "street"), text(row, "postalCode"), text(row, "city"), "DE");

        String label = text(row, "sourceLabel");
        long line = row.path("row").asLong(0);
        String evidence = (label == null ? "CSV" : label) + (line > 0 ? ", row " + line : "");
        Map<String, String> proof = new HashMap<>();
        for (String field : List.of("name", "website", "domain", "description", "legal_form")) {
            proof.put(field, evidence);
        }

        return Optional.of(OrganizationCandidate.fromCsv(
                rawDocumentId,
                name,
                website,
                domain,
                List.copyOf(phones),
                List.copyOf(emails),
                address.isEmpty() ? null : address,
                text(row, "description"),
                proof));
    }

    /** "www.rheinlager.de" → "https://www.rheinlager.de": a spreadsheet rarely carries the scheme. */
    static @Nullable String website(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.contains(" ") || !trimmed.contains(".")) {
            return null;
        }
        return trimmed.matches("(?i)^https?://.*") ? trimmed : "https://" + trimmed;
    }

    private static List<String> split(@Nullable String cell) {
        if (cell == null) {
            return List.of();
        }
        return java.util.Arrays.stream(cell.split("[,;/|]"))
                .map(String::trim)
                .filter(part -> !part.isEmpty())
                .toList();
    }

    private static @Nullable String text(JsonNode row, String field) {
        String value = row.path(field).asString("").trim();
        return value.isEmpty() ? null : value;
    }
}
