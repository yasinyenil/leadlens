package dev.leadlens.collection.internal.osm;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The curated {@code osm-tag-catalog.json} (docs/08, docs/09 §3). The LLM may only suggest OSM tags from this list, and
 * the query builder rejects anything else, so a hallucinated tag can never reach Overpass.
 */
@Component
public class OsmTagCatalog {

    /**
     * The key of the renewable power plant entries ({@code plant:source=wind}). Only power plants carry it, so it
     * selects parks without also matching every rooftop generator, and their operator is the company we want.
     */
    public static final String PLANT_SOURCE_KEY = "plant:source";

    private final Map<String, Entry> byTag;
    private final Set<String> primaryKeys;

    OsmTagCatalog() {
        this(new ClassPathResource("osm-tag-catalog.json"));
    }

    OsmTagCatalog(ClassPathResource resource) {
        try (InputStream in = resource.getInputStream()) {
            JsonNode root = new ObjectMapper().readTree(in);
            Map<String, Entry> entries = new LinkedHashMap<>();
            for (JsonNode node : root.path("tags")) {
                String tag = node.path("tag").asString();
                entries.put(
                        tag,
                        new Entry(
                                tag,
                                tag.substring(0, tag.indexOf('=')),
                                tag.substring(tag.indexOf('=') + 1),
                                node.path("de").asString(),
                                node.path("en").asString()));
            }
            if (entries.isEmpty()) {
                throw new IllegalStateException("osm-tag-catalog.json has no tags");
            }
            this.byTag = Map.copyOf(entries);
            this.primaryKeys = Set.copyOf(readPrimaryKeys(root));
        } catch (IOException e) {
            throw new IllegalStateException("Could not read osm-tag-catalog.json", e);
        }
    }

    public List<Entry> all() {
        return byTag.values().stream()
                .sorted(java.util.Comparator.comparing(Entry::tag))
                .toList();
    }

    public Optional<Entry> find(String tag) {
        return tag == null ? Optional.empty() : Optional.ofNullable(byTag.get(tag.trim()));
    }

    public boolean contains(String tag) {
        return find(tag).isPresent();
    }

    /** The keys a name search may be combined with, e.g. office, shop, craft (docs/08 §1). */
    public Set<String> primaryKeys() {
        return primaryKeys;
    }

    private static List<String> readPrimaryKeys(JsonNode root) {
        return root.path("primaryKeys").valueStream().map(JsonNode::asString).toList();
    }

    /** One catalog entry, e.g. {@code building=warehouse} with its German and English label. */
    public record Entry(String tag, String key, String value, String german, String english) {}
}
