package dev.leadlens.organization.internal;

import dev.leadlens.campaign.CampaignTaxonomies;
import dev.leadlens.extraction.OrganizationEmbedder;
import dev.leadlens.extraction.llm.LlmException;
import dev.leadlens.organization.OrganizationSearch;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Implements the module read API on top of {@code organization} and {@code location}.
 *
 * <p>Merged records are never returned: after a merge the survivor carries the data, and the merged one only exists
 * so that old links keep working (docs/09 §5).
 */
@Repository
@EnableConfigurationProperties(SemanticSearchProperties.class)
class JdbcOrganizationSearch implements OrganizationSearch {

    private static final Logger log = LoggerFactory.getLogger(JdbcOrganizationSearch.class);

    private final JdbcClient jdbc;
    private final ClassificationRepository classifications;
    private final CampaignTaxonomies taxonomies;
    private final EmbeddingRepository embeddings;
    private final OrganizationEmbedder embedder;
    private final SemanticSearchProperties semantic;
    private final OrganizationProfileRepository profiles;

    JdbcOrganizationSearch(
            JdbcClient jdbc,
            ClassificationRepository classifications,
            CampaignTaxonomies taxonomies,
            EmbeddingRepository embeddings,
            OrganizationEmbedder embedder,
            SemanticSearchProperties semantic,
            OrganizationProfileRepository profiles) {
        this.jdbc = jdbc;
        this.classifications = classifications;
        this.taxonomies = taxonomies;
        this.embeddings = embeddings;
        this.embedder = embedder;
        this.semantic = semantic;
        this.profiles = profiles;
    }

    @Override
    public UUID current(UUID id) {
        return profiles.survivorOf(id);
    }

    @Override
    public Map<UUID, String> categoryLabels(UUID campaignId, List<UUID> ids) {
        Map<UUID, String> labelById = taxonomies.categories(campaignId).stream()
                .collect(Collectors.toMap(CampaignTaxonomies.Category::id, CampaignTaxonomies.Category::label));
        return classifications.topCategories(labelById.keySet(), ids).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> labelById.get(entry.getValue())));
    }

    /**
     * Full text and meaning together (S2-04): "Kühllager" finds the companies that say so, and also "Tiefkühllogistik
     * GmbH", whose description never uses the word. The semantic half is a bounded kNN on the HNSW index; when the
     * model is down the search falls back to full text alone rather than failing.
     */
    @Override
    public List<UUID> matching(Filter filter) {
        String text = blankToNull(filter.text());
        String[] semanticIds = text == null ? null : ids(semanticMatches(text));
        String[] similarIds = filter.similarTo() == null
                ? null
                : ids(embeddings.similarTo(filter.similarTo(), semantic.similarLimit()).stream()
                        .map(EmbeddingRepository.Neighbour::organizationId)
                        .toList());
        // websearch_to_tsquery understands what a person types, including quoted phrases and -exclusions, and
        // never throws on malformed input the way to_tsquery does.
        return jdbc.sql("""
                        select o.id
                          from organization o
                         where o.merged_into is null
                           and (:text::text is null
                                or o.search_vector @@ websearch_to_tsquery('german', :text)
                                or o.id = any(cast(:semanticIds as uuid[])))
                           and (cast(:similarIds as text[]) is null or o.id = any(cast(:similarIds as uuid[])))
                           and (:city::text is null or exists (
                                   select 1 from location l
                                    where l.organization_id = o.id
                                      and lower(l.city) = :city))
                           and (:category::text is null or exists (
                                   select 1
                                     from organization_category oc
                                     join taxonomy_category tc on tc.id = oc.category_id
                                    where oc.organization_id = o.id
                                      and tc.campaign_id = :campaignId
                                      and tc.code = :category))
                           and (not :hasSignal or exists (
                                   select 1 from signal s where s.organization_id = o.id))
                        """)
                .param("text", text)
                .param("semanticIds", semanticIds == null ? new String[0] : semanticIds)
                .param("similarIds", similarIds)
                .param("city", lowerOrNull(filter.city()))
                .param("category", filter.hasCategory() ? filter.category() : null)
                .param("campaignId", filter.campaignId())
                .param("hasSignal", filter.hasSignal())
                .query(UUID.class)
                .list();
    }

    private List<UUID> semanticMatches(String text) {
        try {
            return embeddings.nearest(embedder.query(text), semantic.topK(), semantic.minSimilarity());
        } catch (LlmException unreachable) {
            log.warn("Semantic search unavailable, using full text only: {}", unreachable.getMessage());
            return List.of();
        }
    }

    private static String[] ids(List<UUID> ids) {
        return ids.stream().map(UUID::toString).toArray(String[]::new);
    }

    @Override
    public List<Summary> summaries(List<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        select o.id, o.name, o.legal_form, o.domain, o.register_number,
                               l.city, l.postal_code,
                               (select c.value from contact_point c
                                 where c.organization_id = o.id and c.type = 'WEBSITE' limit 1) as website
                          from organization o
                          left join lateral (
                               select city, postal_code from location
                                where organization_id = o.id
                                order by created_at
                                limit 1) l on true
                         where o.id in (:ids)
                        """)
                .param("ids", ids)
                .query((rs, rowNum) -> new Summary(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString("legal_form"),
                        rs.getString("city"),
                        rs.getString("postal_code"),
                        rs.getString("website"),
                        rs.getString("domain"),
                        rs.getString("register_number") != null))
                .list();
    }

    @Override
    public List<MapPoint> points(List<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        // The geography column is cast to geometry before st_y/st_x: on a geography those functions would
        // measure on the sphere, and all we want here are the plain WGS84 degrees Leaflet expects.
        return jdbc.sql("""
                        select o.id as organization_id, l.id as location_id, o.name, l.city,
                               st_y(l.geom::geometry) as latitude, st_x(l.geom::geometry) as longitude
                          from location l
                          join organization o on o.id = l.organization_id
                         where l.organization_id in (:ids)
                           and l.geom is not null
                           and o.merged_into is null
                         order by o.name, l.created_at
                        """)
                .param("ids", ids)
                .query((rs, rowNum) -> new MapPoint(
                        rs.getObject("organization_id", UUID.class),
                        rs.getObject("location_id", UUID.class),
                        rs.getString("name"),
                        rs.getString("city"),
                        rs.getDouble("latitude"),
                        rs.getDouble("longitude")))
                .list();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String lowerOrNull(String value) {
        String trimmed = blankToNull(value);
        return trimmed == null ? null : trimmed.toLowerCase(Locale.GERMAN);
    }
}
