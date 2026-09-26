package dev.leadlens.organization.internal;

import dev.leadlens.campaign.CampaignTaxonomies;
import dev.leadlens.organization.OrganizationFacts;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Implements the scoring read API: a handful of small queries, each on a table this module owns. */
@Repository
@Transactional(readOnly = true)
class JdbcOrganizationFacts implements OrganizationFacts {

    private final JdbcClient jdbc;
    private final OrganizationProfileRepository profiles;
    private final ClassificationRepository classifications;
    private final CampaignTaxonomies taxonomies;

    JdbcOrganizationFacts(
            JdbcClient jdbc,
            OrganizationProfileRepository profiles,
            ClassificationRepository classifications,
            CampaignTaxonomies taxonomies) {
        this.jdbc = jdbc;
        this.profiles = profiles;
        this.classifications = classifications;
        this.taxonomies = taxonomies;
    }

    @Override
    public Optional<Facts> of(UUID requested, UUID campaignId) {
        UUID id = profiles.survivorOf(requested);
        return jdbc.sql("""
                        select employee_range, is_staffing_agency,
                               exists (select 1 from contact_point c
                                        where c.organization_id = o.id and c.type in ('PHONE','FORM_URL')) as reachable
                          from organization o
                         where o.id = :id
                        """)
                .param("id", id)
                .query((rs, rowNum) -> new Facts(
                        id,
                        classifications
                                .find(id, campaignId)
                                .map(ClassificationRepository.State::status)
                                .orElse(null),
                        topCategory(id, campaignId),
                        rs.getString("employee_range"),
                        rs.getBoolean("is_staffing_agency"),
                        sites(id),
                        signals(id, "JOB_POSTING"),
                        signals(id, "NEW_LOCATION"),
                        rs.getBoolean("reachable")))
                .optional();
    }

    private OrganizationFacts.Category topCategory(UUID id, UUID campaignId) {
        Map<UUID, String> labels = taxonomies.categories(campaignId).stream()
                .collect(Collectors.toMap(CampaignTaxonomies.Category::id, CampaignTaxonomies.Category::label));
        return classifications.assignmentsOf(id).stream()
                .filter(assignment -> labels.containsKey(assignment.categoryId()))
                .findFirst() // best first
                .map(assignment -> new OrganizationFacts.Category(
                        assignment.categoryId(), labels.get(assignment.categoryId()), assignment.confidence()))
                .orElse(null);
    }

    private List<Site> sites(UUID id) {
        return jdbc.sql("""
                        select st_y(geom::geometry) as lat, st_x(geom::geometry) as lon
                          from location where organization_id = :id and geom is not null
                        """)
                .param("id", id)
                .query((rs, rowNum) -> new Site(rs.getDouble("lat"), rs.getDouble("lon")))
                .list();
    }

    private List<java.time.Instant> signals(UUID id, String type) {
        return jdbc.sql("""
                        select occurred_at from signal
                         where organization_id = :id and type = :type
                         order by occurred_at desc
                        """)
                .param("id", id)
                .param("type", type)
                .query((rs, rowNum) ->
                        rs.getObject("occurred_at", OffsetDateTime.class).toInstant())
                .list();
    }
}
