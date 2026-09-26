package dev.leadlens.lead.internal;

import dev.leadlens.shared.subject.PersonalDataHolder;
import dev.leadlens.shared.subject.SubjectQuery;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Subject requests for lead history (S3-05): notes, calls and meetings on the leads of the person's companies that
 * mention their name or email address. Erasure redacts the mention and keeps the entry, because the sales history
 * of the company is not the person's data.
 */
@Service
@Transactional
@Order(10)
class LeadNoteDataHolder implements PersonalDataHolder {

    static final String REDACTED = "[removed]";

    /** The same normalisation as SubjectQuery.normalisedName(), in SQL. */
    private static final String NAME = "lower(regexp_replace(btrim(%s), '\\s+', ' ', 'g'))";

    private final JdbcClient jdbc;

    LeadNoteDataHolder(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String name() {
        return "leadActivity";
    }

    @Override
    @Transactional(readOnly = true)
    public List<Map<String, Object>> find(SubjectQuery subject) {
        return mentions(subject, false).stream()
                .map(m -> {
                    Map<String, Object> record = new LinkedHashMap<>();
                    record.put("organizationId", m.organizationId());
                    record.put("campaign", m.campaign());
                    record.put("type", m.type());
                    record.put("body", m.body());
                    record.put("createdBy", m.createdBy());
                    record.put("createdAt", m.createdAt());
                    return record;
                })
                .toList();
    }

    @Override
    public Erasure erase(SubjectQuery subject) {
        List<Pattern> patterns = new ArrayList<>();
        patterns.add(Pattern.compile(
                Pattern.quote(subject.normalisedName()).replace(" ", "\\E\\s+\\Q"),
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
        if (subject.normalisedEmail() != null) {
            patterns.add(Pattern.compile(
                    Pattern.quote(subject.normalisedEmail()), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
        }
        Set<UUID> organizations = new HashSet<>();
        int rows = 0;
        for (Mention mention : mentions(subject, true)) {
            String body = mention.body();
            for (Pattern pattern : patterns) {
                body = pattern.matcher(body).replaceAll(REDACTED);
            }
            organizations.add(mention.organizationId());
            rows += jdbc.sql("update lead_activity set body = :body where id = :id")
                    .param("body", body)
                    .param("id", mention.id())
                    .update();
        }
        return new Erasure(rows, organizations);
    }

    /**
     * The person's companies come from the organization module's tables (lead depends on organization, so reading
     * them is the allowed direction). Erasing by name is limited to the given company.
     */
    private List<Mention> mentions(SubjectQuery subject, boolean erasing) {
        boolean byName = !erasing || subject.organizationId() != null;
        return jdbc.sql("""
                        with companies as (
                            select organization_id from person
                             where :byName and %s = :name
                               and (cast(:org as uuid) is null or organization_id = cast(:org as uuid))
                            union
                            select organization_id from contact_point
                             where type = 'EMAIL' and lower(value) = cast(:email as text)
                            union
                            select cast(:org as uuid) where cast(:org as uuid) is not null
                        )
                        select a.id, l.organization_id, c.name, a.type, a.body, a.created_by, a.created_at
                          from lead_activity a
                          join lead l on l.id = a.lead_id
                          join campaign c on c.id = l.campaign_id
                         where l.organization_id in (select organization_id from companies)
                           and a.body is not null
                           and (position(:name in %s) > 0
                                or (cast(:email as text) is not null and position(cast(:email as text) in lower(a.body)) > 0))
                         order by a.created_at
                        """.formatted(NAME.formatted("full_name"), NAME.formatted("a.body")))
                .param("byName", byName)
                .param("name", subject.normalisedName())
                .param("org", subject.organizationId())
                .param("email", subject.normalisedEmail())
                .query((rs, n) -> new Mention(
                        rs.getObject(1, UUID.class),
                        rs.getObject(2, UUID.class),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getString(6),
                        rs.getObject(7, OffsetDateTime.class)))
                .list();
    }

    private record Mention(
            UUID id,
            UUID organizationId,
            String campaign,
            String type,
            String body,
            String createdBy,
            OffsetDateTime createdAt) {}
}
