package dev.leadlens.organization.internal;

import dev.leadlens.campaign.SourceType;
import dev.leadlens.organization.OrganizationsMerged;
import dev.leadlens.shared.api.ResourceNotFoundException;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Merges two organizations (docs/09 §5, S2-05). The older ID survives; the other is kept as a record whose
 * {@code merged_into} points at the survivor, so old links still resolve and nothing is deleted.
 *
 * <p>Everything hanging off the merged record moves: locations, contacts, people, aliases, signals, provenance,
 * categories. The name follows the source priority of docs/09 §5, as on every sighting: the merged record's name wins
 * when a better source proved it (the Impressum over the sign at the gate), and the losing name becomes an alias.
 * Other fields the survivor lacks are filled from the merged one; fields both have keep the survivor's value, exactly
 * as a sighting only fills gaps. Leads belong to {@code lead} and move there, via {@link OrganizationsMerged}.
 */
@Service
class MergeService {

    private static final Logger log = LoggerFactory.getLogger(MergeService.class);

    private final JdbcClient jdbc;
    private final MergeCandidates candidates;
    private final OrganizationDetailRepository details;
    private final ApplicationEventPublisher events;

    MergeService(
            JdbcClient jdbc,
            MergeCandidates candidates,
            OrganizationDetailRepository details,
            ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.candidates = candidates;
        this.details = details;
        this.events = events;
    }

    /** The review queue's "Merge". */
    @Transactional
    UUID mergeCandidate(UUID candidateId) {
        MergeCandidates.Candidate candidate = candidates
                .find(candidateId)
                .orElseThrow(() -> new ResourceNotFoundException("No merge candidate " + candidateId));
        if (!candidates.decide(candidateId, "MERGED")) {
            throw new IllegalStateException("This pair has already been decided");
        }
        return merge(candidate.organizationA(), candidate.organizationB());
    }

    /** The review queue's "Keep apart". The pair is never proposed again. */
    @Transactional
    void reject(UUID candidateId) {
        candidates
                .find(candidateId)
                .orElseThrow(() -> new ResourceNotFoundException("No merge candidate " + candidateId));
        if (!candidates.decide(candidateId, "REJECTED")) {
            throw new IllegalStateException("This pair has already been decided");
        }
    }

    /** @return the id of the survivor */
    @Transactional
    UUID merge(UUID first, UUID second) {
        // Same lock order whichever side asked, so two merges touching the same pair cannot deadlock.
        UUID low = first.compareTo(second) < 0 ? first : second;
        UUID high = low.equals(first) ? second : first;
        details.lockIdentity("organization-merge:" + low);
        details.lockIdentity("organization-merge:" + high);

        UUID survivor = jdbc.sql("""
                        select id from organization
                         where id in (:first, :second) and merged_into is null
                         order by created_at, id
                         limit 1
                        """)
                .param("first", first)
                .param("second", second)
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> new IllegalStateException("Both organizations are already merged"));
        UUID merged = survivor.equals(first) ? second : first;
        Integer mergedStillStands = jdbc.sql("select count(*) from organization where id = :id and merged_into is null")
                .param("id", merged)
                .query(Integer.class)
                .single();
        if (mergedStillStands == 0) {
            throw new IllegalStateException("Organization " + merged + " is already merged");
        }

        // Retire the merged record first: its domain and register entry are unique among unmerged organizations,
        // and the survivor may be about to take them over.
        jdbc.sql("update organization set merged_into = :survivor where id = :merged")
                .param("survivor", survivor)
                .param("merged", merged)
                .update();
        boolean takeMergedName = outranks(
                details.sourceOf(merged, "name").orElse(null),
                details.sourceOf(survivor, "name").orElse(null));
        keepOneName(survivor, merged, takeMergedName);
        fillMissingFields(survivor, merged);
        moveChildren(survivor, merged);
        jdbc.sql("update organization set embedding_stale = true where id = :survivor")
                .param("survivor", survivor)
                .update();
        candidates.dropPendingOf(merged);

        log.info("Merged organization {} into {}", merged, survivor);
        events.publishEvent(new OrganizationsMerged(survivor, merged));
        return survivor;
    }

    private static boolean outranks(@Nullable SourceType merged, @Nullable SourceType survivor) {
        return merged != null && survivor != null && SourcePriority.outranks(merged, survivor);
    }

    /**
     * One name stays, the other becomes an alias with source MERGE. The losing name's provenance is relabelled
     * {@code alias}: it still proves where that spelling came from, and the next sighting's source comparison only
     * sees the documents that stand behind the current name.
     */
    private void keepOneName(UUID survivor, UUID merged, boolean takeMergedName) {
        UUID loser = takeMergedName ? survivor : merged;
        jdbc.sql("""
                        insert into organization_alias (organization_id, alias, source)
                        select :survivor, l.name, 'MERGE'
                          from organization l, organization s, organization m
                         where l.id = :loser and s.id = :survivor and m.id = :merged
                           and lower(s.name) <> lower(m.name)
                        on conflict do nothing
                        """)
                .param("survivor", survivor)
                .param("merged", merged)
                .param("loser", loser)
                .update();
        jdbc.sql("""
                        update field_provenance set field = 'alias'
                         where entity_type = 'organization' and entity_id = :loser and field = 'name'
                        """).param("loser", loser).update();
        if (takeMergedName) {
            String name = jdbc.sql("select name from organization where id = :merged")
                    .param("merged", merged)
                    .query(String.class)
                    .single();
            jdbc.sql("update organization set name = :name, name_normalized = :normalized where id = :survivor")
                    .param("name", name)
                    .param("normalized", NameNormalizer.normalize(name))
                    .param("survivor", survivor)
                    .update();
        }
    }

    private void fillMissingFields(UUID survivor, UUID merged) {
        jdbc.sql("""
                        update organization s
                           set legal_form = coalesce(s.legal_form, m.legal_form),
                               register_court = case when s.register_number is null then m.register_court
                                                     else s.register_court end,
                               register_number = coalesce(s.register_number, m.register_number),
                               vat_id = coalesce(s.vat_id, m.vat_id),
                               domain = coalesce(s.domain, m.domain),
                               wz_code = coalesce(s.wz_code, m.wz_code),
                               employee_range = coalesce(s.employee_range, m.employee_range),
                               description = coalesce(s.description, m.description),
                               is_staffing_agency = s.is_staffing_agency or m.is_staffing_agency
                          from organization m
                         where s.id = :survivor and m.id = :merged
                        """).param("survivor", survivor).param("merged", merged).update();
    }

    /**
     * Moves the children. Where the survivor already has the same row (the same phone, alias, person, category), the
     * survivor's row stays and the merged one is dropped; otherwise the row is re-pointed.
     */
    private void moveChildren(UUID survivor, UUID merged) {
        String[] statements = {
            "update location set organization_id = :survivor where organization_id = :merged",
            "update signal set organization_id = :survivor where organization_id = :merged",
            """
            update field_provenance set entity_id = :survivor
             where entity_type = 'organization' and entity_id = :merged
            """,
            """
            update contact_point c set organization_id = :survivor
             where c.organization_id = :merged
               and not exists (select 1 from contact_point s where s.organization_id = :survivor
                                  and s.type = c.type and s.value = c.value)
            """,
            "delete from contact_point where organization_id = :merged",
            """
            update person p set organization_id = :survivor
             where p.organization_id = :merged
               and not exists (select 1 from person s where s.organization_id = :survivor
                                  and s.full_name = p.full_name)
            """,
            "delete from person where organization_id = :merged",
            """
            update organization_alias a set organization_id = :survivor
             where a.organization_id = :merged
               and not exists (select 1 from organization_alias s where s.organization_id = :survivor
                                  and s.alias = a.alias)
            """,
            "delete from organization_alias where organization_id = :merged",
            """
            insert into organization_category (organization_id, category_id, confidence)
            select :survivor, category_id, confidence from organization_category where organization_id = :merged
            on conflict (organization_id, category_id)
              do update set confidence = greatest(organization_category.confidence, excluded.confidence)
            """,
            "delete from organization_category where organization_id = :merged",
            """
            insert into organization_classification (organization_id, campaign_id, status, input_hash, classified_at)
            select :survivor, campaign_id, status, null, classified_at
              from organization_classification where organization_id = :merged
            on conflict (organization_id, campaign_id) do nothing
            """,
            // the survivor's input changed, so its own classifications are due again (a MANUAL one stays)
            """
            update organization_classification set input_hash = null
             where organization_id = :survivor and status <> 'MANUAL'
            """,
            "delete from organization_classification where organization_id = :merged",
        };
        for (String sql : statements) {
            jdbc.sql(sql).param("survivor", survivor).param("merged", merged).update();
        }
    }
}
