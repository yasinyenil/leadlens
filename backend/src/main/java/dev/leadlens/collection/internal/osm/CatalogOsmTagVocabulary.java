package dev.leadlens.collection.internal.osm;

import dev.leadlens.campaign.OsmTagVocabulary;
import java.util.List;
import org.springframework.stereotype.Component;

/** Hands the catalog the Overpass query builder already trusts to keyword expansion (S1-11), so both use one list. */
@Component
class CatalogOsmTagVocabulary implements OsmTagVocabulary {

    private final OsmTagCatalog catalog;

    CatalogOsmTagVocabulary(OsmTagCatalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public List<Tag> tags() {
        return catalog.all().stream()
                .map(entry -> new Tag(entry.tag(), entry.german() + " / " + entry.english()))
                .toList();
    }
}
