package dev.leadlens.organization;

import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * What other modules may ask about organizations (docs/02). The leads list of docs/10 filters and displays company
 * data, and this is how it gets it: {@code lead} owns the score and the status, {@code organization} owns the
 * company, and neither reads the tables of the other.
 */
public interface OrganizationSearch {

    /**
     * @return the ids of organizations matching the filters, or all of them when no filter is set
     */
    List<UUID> matching(Filter filter);

    /**
     * The organization an id stands for now (S2-05): the id itself, or the survivor it was merged into. An event
     * about an organization can be handled after a person merged it away.
     */
    UUID current(UUID id);

    /** @return one summary per id that still exists, in no particular order */
    List<Summary> summaries(List<UUID> ids);

    /**
     * The map points of docs/10: one per location that has coordinates. An organization with two sites appears
     * twice, because that is what a map is for.
     */
    List<MapPoint> points(List<UUID> ids);

    /**
     * The best category label per organization within one campaign (S2-03), for the category column of the leads
     * table. Organizations without a category are left out.
     */
    java.util.Map<UUID, String> categoryLabels(UUID campaignId, List<UUID> ids);

    /**
     * @param text search over name and description (docs/10 {@code q}): full text, plus the organizations whose
     *     embedding is semantically close to it (S2-04)
     * @param city matched against the city of any of the locations
     * @param similarTo only the organizations most similar to this one (docs/10 {@code similarTo}, S2-04)
     * @param category only organizations the classifier put in this category of {@code campaignId} (S3-17); a
     *     category only means something within its campaign, so the two belong together
     * @param campaignId the campaign the category belongs to
     * @param hasSignal only organizations with at least one signal, i.e. with a reason to call them now (S3-17)
     */
    record Filter(
            @Nullable String text,
            @Nullable String city,
            @Nullable UUID similarTo,
            @Nullable String category,
            @Nullable UUID campaignId,
            boolean hasSignal) {

        public Filter(@Nullable String text, @Nullable String city) {
            this(text, city, null);
        }

        public Filter(@Nullable String text, @Nullable String city, @Nullable UUID similarTo) {
            this(text, city, similarTo, null, null, false);
        }

        public boolean isEmpty() {
            return isBlank(text) && isBlank(city) && similarTo == null && !hasCategory() && !hasSignal;
        }

        /** A category without its campaign cannot be resolved, so it is only a filter when both are given. */
        public boolean hasCategory() {
            return !isBlank(category) && campaignId != null;
        }

        private static boolean isBlank(@Nullable String value) {
            return value == null || value.isBlank();
        }
    }

    /** The company data the leads table shows (docs/11). */
    record Summary(
            UUID id,
            String name,
            @Nullable String legalForm,
            @Nullable String city,
            @Nullable String postalCode,
            @Nullable String website,
            @Nullable String domain,
            boolean hasRegisterEntry) {}

    /** One dot on the map (docs/10). Deliberately small: a campaign can have thousands. */
    record MapPoint(
            UUID organizationId,
            UUID locationId,
            String name,
            @Nullable String city,
            double latitude,
            double longitude) {}
}
