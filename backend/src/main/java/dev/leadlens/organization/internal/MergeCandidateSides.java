package dev.leadlens.organization.internal;

import dev.leadlens.organization.internal.OrganizationDtos.MergeCandidateView;
import dev.leadlens.organization.internal.OrganizationDtos.MergeSide;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Reads both sides of a merge candidate for the side-by-side review of docs/11. */
@Component
class MergeCandidateSides {

    private final JdbcClient jdbc;

    MergeCandidateSides(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    MergeCandidateView view(MergeCandidates.Candidate candidate) {
        return new MergeCandidateView(
                candidate.id(),
                candidate.rule(),
                candidate.reason(),
                candidate.similarity(),
                side(candidate.organizationA()),
                side(candidate.organizationB()));
    }

    private MergeSide side(UUID id) {
        return jdbc.sql("""
                        select o.id, o.name, o.legal_form, o.domain,
                               nullif(concat_ws(' · ', o.register_court, o.register_number), '') as register,
                               (select nullif(concat_ws(', ', l.street, concat_ws(' ', l.postal_code, l.city)), '')
                                  from location l where l.organization_id = o.id
                                 order by l.created_at limit 1) as address,
                               array(select c.value from contact_point c
                                      where c.organization_id = o.id and c.type = 'PHONE' order by c.value) as phones,
                               array(select distinct d.source from field_provenance p
                                       join raw_document d on d.id = p.raw_document_id
                                      where p.entity_type = 'organization' and p.entity_id = o.id
                                      order by d.source) as sources
                          from organization o
                         where o.id = :id
                        """)
                .param("id", id)
                .query((rs, rowNum) -> new MergeSide(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString("legal_form"),
                        rs.getString("domain"),
                        rs.getString("register"),
                        rs.getString("address"),
                        List.of((String[]) rs.getArray("phones").getArray()),
                        List.of((String[]) rs.getArray("sources").getArray())))
                .single();
    }
}
