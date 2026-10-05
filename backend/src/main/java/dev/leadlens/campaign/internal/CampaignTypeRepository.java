package dev.leadlens.campaign.internal;

import dev.leadlens.shared.Uuids;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The {@code campaign_type} and {@code campaign_type_assignment} rows of docs/07 (S3-24): a many-to-many between
 * campaigns and the types they are sorted by. Plain SQL like the other campaign side tables, ≈ Dapper next to EF Core.
 */
@Repository
class CampaignTypeRepository {

    private final JdbcClient jdbc;

    CampaignTypeRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Every type there is, for the picker. A type exists for as long as a campaign has it, archived ones included. */
    List<String> findAll() {
        return jdbc.sql("select name from campaign_type order by lower(name)")
                .query(String.class)
                .list();
    }

    /** The types of each of the given campaigns, in one query. A campaign without types is missing from the map. */
    Map<UUID, List<String>> findByCampaigns(Collection<UUID> campaignIds) {
        if (campaignIds.isEmpty()) {
            return Map.of();
        }
        return jdbc
                .sql("""
                        select a.campaign_id, t.name
                          from campaign_type_assignment a
                          join campaign_type t on t.id = a.campaign_type_id
                         where a.campaign_id in (:campaignIds)
                         order by lower(t.name)
                        """)
                .param("campaignIds", campaignIds)
                .query((rs, rowNum) -> Map.entry(rs.getObject("campaign_id", UUID.class), rs.getString("name")))
                .list()
                .stream()
                .collect(Collectors.groupingBy(
                        Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    /** The campaigns that have every one of the given types. */
    List<UUID> findCampaignsWithAll(List<String> names) {
        return jdbc.sql("""
                        select a.campaign_id
                          from campaign_type_assignment a
                          join campaign_type t on t.id = a.campaign_type_id
                         where lower(t.name) in (:names)
                         group by a.campaign_id
                        having count(*) = :count
                        """)
                .param("names", lower(names))
                .param("count", names.size())
                .query(UUID.class)
                .list();
    }

    /**
     * Makes the given names the campaign's types. A name that is new becomes a type; one that exists in another
     * spelling keeps the spelling it has; a type no campaign has any more is removed, so a typo does not stay in the
     * picker for ever.
     */
    void replaceAll(UUID campaignId, List<String> names) {
        for (String name : names) {
            jdbc.sql("insert into campaign_type (id, name) values (:id, :name) on conflict (lower(name)) do nothing")
                    .param("id", Uuids.v7())
                    .param("name", name)
                    .update();
        }
        jdbc.sql("delete from campaign_type_assignment where campaign_id = :campaignId")
                .param("campaignId", campaignId)
                .update();
        if (!names.isEmpty()) {
            jdbc.sql("""
                            insert into campaign_type_assignment (campaign_id, campaign_type_id)
                            select :campaignId, id from campaign_type where lower(name) in (:names)
                            """)
                    .param("campaignId", campaignId)
                    .param("names", lower(names))
                    .update();
        }
        jdbc.sql("""
                        delete from campaign_type t
                         where not exists (select 1 from campaign_type_assignment a where a.campaign_type_id = t.id)
                        """).update();
    }

    private static List<String> lower(List<String> names) {
        return names.stream().map(name -> name.toLowerCase(Locale.ROOT)).toList();
    }
}
