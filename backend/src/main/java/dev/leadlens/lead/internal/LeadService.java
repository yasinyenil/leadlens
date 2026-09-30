package dev.leadlens.lead.internal;

import dev.leadlens.lead.internal.LeadDtos.LeadListItem;
import dev.leadlens.organization.OrganizationSearch;
import dev.leadlens.shared.api.PageResponse;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The leads list of docs/10.
 *
 * <p>Two queries, not a join: {@code lead} owns the score and the status, {@code organization} owns the company, and
 * a join across both would tie this module to the other module's tables. The filter is resolved to a set of ids by
 * {@code organization}, and the page of leads is then read here.
 */
@Service
@Transactional(readOnly = true)
class LeadService {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final LeadRepository leads;
    private final OrganizationSearch organizations;

    LeadService(LeadRepository leads, OrganizationSearch organizations) {
        this.leads = leads;
        this.organizations = organizations;
    }

    PageResponse<LeadListItem> list(UUID campaignId, LeadFilter filter, @Nullable String cursor, int limit) {
        OrganizationSearch.Filter organizationFilter = filter.organizationFilter(campaignId);
        List<UUID> matching = organizationFilter.isEmpty() ? null : organizations.matching(organizationFilter);
        if (matching != null && matching.isEmpty()) {
            return new PageResponse<>(List.of(), null);
        }

        // One row more than asked for: if it comes back, there is another page.
        List<LeadRepository.LeadRow> rows = leads.page(
                campaignId,
                matching,
                filter.status(),
                filter.minScore(),
                filter.seenFrom(),
                filter.seenTo(),
                LeadCursor.decode(cursor).orElse(null),
                limit + 1);
        boolean hasMore = rows.size() > limit;
        List<LeadRepository.LeadRow> page = hasMore ? rows.subList(0, limit) : rows;

        Map<UUID, OrganizationSearch.Summary> summaries =
                organizations
                        .summaries(page.stream()
                                .map(LeadRepository.LeadRow::organizationId)
                                .toList())
                        .stream()
                        .collect(
                                java.util.stream.Collectors.toMap(OrganizationSearch.Summary::id, Function.identity()));

        Map<UUID, String> categories = organizations.categoryLabels(
                campaignId,
                page.stream().map(LeadRepository.LeadRow::organizationId).toList());

        List<LeadListItem> items = page.stream()
                .filter(row -> summaries.containsKey(row.organizationId()))
                .map(row -> toItem(row, summaries.get(row.organizationId()), categories.get(row.organizationId())))
                .toList();
        LeadRepository.LeadRow last = page.isEmpty() ? null : page.getLast();
        return new PageResponse<>(items, hasMore && last != null ? LeadCursor.encode(last.score(), last.id()) : null);
    }

    /**
     * The same leads as {@link #list}, as GeoJSON (docs/10).
     *
     * <p>No cursor: a map needs every point at once or it lies about where the companies are. It is capped
     * instead, and says so, because a Bundesland-wide campaign can produce more dots than a browser can draw.
     */
    MapDtos.FeatureCollection map(UUID campaignId, LeadFilter filter, int maxPoints) {
        OrganizationSearch.Filter organizationFilter = filter.organizationFilter(campaignId);
        List<UUID> matching = organizationFilter.isEmpty() ? null : organizations.matching(organizationFilter);
        if (matching != null && matching.isEmpty()) {
            return MapDtos.FeatureCollection.of(List.of(), false);
        }

        List<LeadRepository.LeadRow> rows = leads.page(
                campaignId,
                matching,
                filter.status(),
                filter.minScore(),
                filter.seenFrom(),
                filter.seenTo(),
                null,
                maxPoints + 1);
        boolean truncated = rows.size() > maxPoints;
        List<LeadRepository.LeadRow> capped = truncated ? rows.subList(0, maxPoints) : rows;

        Map<UUID, LeadRepository.LeadRow> byOrganization = capped.stream()
                .collect(java.util.stream.Collectors.toMap(LeadRepository.LeadRow::organizationId, row -> row));
        List<MapDtos.Feature> features = organizations.points(List.copyOf(byOrganization.keySet())).stream()
                .map(point -> toFeature(point, byOrganization.get(point.organizationId())))
                .toList();
        return MapDtos.FeatureCollection.of(features, truncated);
    }

    private static MapDtos.Feature toFeature(OrganizationSearch.MapPoint point, LeadRepository.LeadRow lead) {
        return MapDtos.Feature.of(
                MapDtos.PointGeometry.of(point.latitude(), point.longitude()),
                new MapDtos.Properties(
                        point.organizationId(), point.name(), point.city(), lead.score(), lead.status()));
    }

    /** Rows scored before S2-06 hold {@code {}}, which reads as no breakdown. */
    static List<LeadDtos.ScoreComponent> breakdown(String json) {
        JsonNode node = JSON.readTree(json);
        if (!node.isArray()) {
            return List.of();
        }
        return node.valueStream()
                .map(component -> new LeadDtos.ScoreComponent(
                        component.path("code").asString(),
                        component.path("label").asString(),
                        component.path("points").asInt(),
                        component.path("max").asInt(),
                        component.path("reason").asString()))
                .toList();
    }

    private static LeadListItem toItem(
            LeadRepository.LeadRow row, OrganizationSearch.Summary organization, @Nullable String category) {
        return new LeadListItem(
                row.id(),
                organization.id(),
                organization.name(),
                organization.legalForm(),
                organization.city(),
                organization.postalCode(),
                organization.website(),
                category,
                organization.hasRegisterEntry(),
                row.score(),
                breakdown(row.breakdownJson()),
                row.status(),
                row.firstSeenAt());
    }

    /** @param minScore only leads scoring at least this much (docs/10) */
    /**
     * @param category a category code of this campaign (S3-17)
     * @param hasSignal only leads whose company has a signal, i.e. a reason to call now (S3-17)
     * @param seenFrom only leads first seen on this calendar day or later (S3-20)
     * @param seenTo only leads first seen on this calendar day or earlier. The same day in both is how the UI asks for
     *     one exact day; one side alone is an open-ended range
     */
    record LeadFilter(
            @Nullable String text,
            @Nullable String city,
            @Nullable String status,
            @Nullable Integer minScore,
            @Nullable UUID similarTo,
            @Nullable String category,
            boolean hasSignal,
            @Nullable LocalDate seenFrom,
            @Nullable LocalDate seenTo) {

        LeadFilter {
            if (seenFrom != null && seenTo != null && seenFrom.isAfter(seenTo)) {
                throw new IllegalArgumentException(
                        "seenFrom " + seenFrom + " is after seenTo " + seenTo + ": no lead can be first seen in both");
            }
        }

        LeadFilter(
                @Nullable String text,
                @Nullable String city,
                @Nullable String status,
                @Nullable Integer minScore,
                @Nullable UUID similarTo) {
            this(text, city, status, minScore, similarTo, null, false, null, null);
        }

        LeadFilter(
                @Nullable String text,
                @Nullable String city,
                @Nullable String status,
                @Nullable Integer minScore,
                @Nullable UUID similarTo,
                @Nullable String category,
                boolean hasSignal) {
            this(text, city, status, minScore, similarTo, category, hasSignal, null, null);
        }

        OrganizationSearch.Filter organizationFilter(UUID campaignId) {
            return new OrganizationSearch.Filter(text, city, similarTo, category, campaignId, hasSignal);
        }
    }
}
