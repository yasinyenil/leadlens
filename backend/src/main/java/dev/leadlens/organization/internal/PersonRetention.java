package dev.leadlens.organization.internal;

import dev.leadlens.shared.retention.RetentionProperties;
import dev.leadlens.shared.retention.RetentionTask;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/07: a person no source has confirmed for 12 months is deleted, together with their personal contact points
 * ({@code on delete cascade}), unless someone worked on a lead of their company in that time. An {@code EXPORT}
 * activity does not count: exporting a list every week must not keep stale names forever.
 */
@Service
@Transactional
class PersonRetention implements RetentionTask {

    private final JdbcClient jdbc;
    private final RetentionProperties properties;

    PersonRetention(JdbcClient jdbc, RetentionProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @Override
    public String name() {
        return "person";
    }

    @Override
    public int apply(Instant now) {
        // lead_activity belongs to the lead module, which depends on this one; reading its table keeps the modules
        // acyclic, as the organization profile already does for raw_document
        return jdbc.sql("""
                        delete from person p
                         where p.last_confirmed_at < :cutoff
                           and not exists (select 1 from lead l join lead_activity a on a.lead_id = l.id
                                            where l.organization_id = p.organization_id
                                              and a.type <> 'EXPORT' and a.created_at >= :cutoff)
                        """)
                .param("cutoff", Timestamp.from(now.minus(properties.persons())))
                .update();
    }
}
