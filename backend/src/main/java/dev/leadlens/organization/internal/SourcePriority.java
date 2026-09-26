package dev.leadlens.organization.internal;

import dev.leadlens.campaign.SourceType;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The conflict rule of docs/09 §5, for the sources that exist today: WEBSITE (Impressum) &gt; PLACES &gt; WIKIDATA &gt;
 * OSM &gt; JOBSUCHE &gt; CSV. Wikidata's name is curated, but it is the common name, not the registered one (S3-09). MANUAL sits above all of them and joins the list with S3-01, which is what creates it.
 *
 * <p>The rule earns its keep on the company name: OSM carries the name on the sign at the gate, the Impressum
 * carries the registered name. For a B2B lead list the registered one is the useful one, and the other becomes an
 * alias rather than being thrown away.
 */
final class SourcePriority {

    private static final List<SourceType> HIGHEST_FIRST = List.of(
            SourceType.WEBSITE,
            SourceType.PLACES,
            SourceType.WIKIDATA,
            SourceType.OSM,
            SourceType.JOBSUCHE,
            SourceType.CSV);

    private SourcePriority() {}

    /** @return true when {@code candidate} may overwrite a value that {@code current} produced */
    static boolean outranks(SourceType candidate, @Nullable SourceType current) {
        return current == null || rank(candidate) < rank(current);
    }

    private static int rank(SourceType source) {
        int rank = HIGHEST_FIRST.indexOf(source);
        return rank < 0 ? HIGHEST_FIRST.size() : rank;
    }
}
