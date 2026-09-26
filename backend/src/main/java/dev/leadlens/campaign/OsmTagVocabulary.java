package dev.leadlens.campaign;

import java.util.List;

/**
 * The OSM tags a campaign may search for (docs/09 §3: the LLM suggests tags from this list only).
 *
 * <p>The list lives with the Overpass connector in {@code collection}, which depends on {@code campaign}; asking for it
 * the other way round would be a cycle. So {@code campaign} declares what it needs and {@code collection} provides
 * it. ≈ an interface in the domain project implemented by the infrastructure project, resolved by the DI container.
 */
public interface OsmTagVocabulary {

    /** Every allowed tag, sorted by tag. */
    List<Tag> tags();

    /**
     * @param tag e.g. {@code building=warehouse}
     * @param description a short German/English label, e.g. "Lagerhalle / Warehouse"
     */
    record Tag(String tag, String description) {}
}
