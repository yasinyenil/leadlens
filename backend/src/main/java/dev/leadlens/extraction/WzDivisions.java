package dev.leadlens.extraction;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The 88 divisions of WZ 2008 (Destatis) from {@code wz2008-divisions.json}. The model may only pick a code from this
 * list, like the OSM tags from their catalog (docs/09 §4).
 */
@Component
public class WzDivisions {

    private final Map<String, Division> byCode;

    public WzDivisions() {
        try (InputStream in = new ClassPathResource("wz2008-divisions.json").getInputStream()) {
            JsonNode root = new ObjectMapper().readTree(in);
            Map<String, Division> divisions = new LinkedHashMap<>();
            for (JsonNode node : root.path("divisions")) {
                Division division = new Division(
                        node.path("code").asString(),
                        node.path("de").asString(),
                        node.path("en").asString());
                divisions.put(division.code(), division);
            }
            if (divisions.size() != 88) {
                throw new IllegalStateException(
                        "wz2008-divisions.json must have 88 divisions, has " + divisions.size());
            }
            this.byCode = Map.copyOf(divisions);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read wz2008-divisions.json", e);
        }
    }

    public List<Division> all() {
        return byCode.values().stream()
                .sorted(java.util.Comparator.comparing(Division::code))
                .toList();
    }

    /**
     * Accepts what a model tends to answer: "52", "52.10" or "WZ 52" all mean division 52. Anything that is not a
     * known division is empty.
     */
    public Optional<Division> find(@Nullable String code) {
        if (code == null) {
            return Optional.empty();
        }
        String digits = code.replaceAll("[^0-9.]", "");
        int dot = digits.indexOf('.');
        String division = dot < 0 ? digits : digits.substring(0, dot);
        if (division.length() == 1) {
            division = "0" + division;
        }
        return Optional.ofNullable(byCode.get(division));
    }

    /** One division, e.g. 52 "Lagerei sowie Erbringung von sonstigen Dienstleistungen für den Verkehr". */
    public record Division(String code, String german, String english) {}
}
