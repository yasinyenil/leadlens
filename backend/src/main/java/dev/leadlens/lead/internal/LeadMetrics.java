package dev.leadlens.lead.internal;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MultiGauge;
import io.micrometer.core.instrument.Tags;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * {@code leadlens_leads{campaign, status}} (S3-06): the leads per campaign and status, as the dashboard's funnel. A
 * gauge read from the database once a minute rather than a counter, because leads also change status, merge and
 * disappear with their campaign. {@code @Scheduled} ≈ a .NET {@code BackgroundService} with a {@code PeriodicTimer}.
 */
@Component
class LeadMetrics {

    private final JdbcClient jdbc;
    private final MultiGauge leads;

    LeadMetrics(JdbcClient jdbc, MeterRegistry meters) {
        this.jdbc = jdbc;
        this.leads = MultiGauge.builder("leadlens.leads")
                .description("Leads per campaign and status")
                .register(meters);
    }

    @Scheduled(
            fixedDelayString = "${leadlens.metrics.refresh:60s}",
            initialDelayString = "${leadlens.metrics.refresh:60s}")
    void refresh() {
        List<MultiGauge.Row<?>> rows = jdbc
                .sql("""
                        select c.name, l.status, count(*)
                          from lead l join campaign c on c.id = l.campaign_id
                         group by c.name, l.status
                        """)
                .query((rs, n) -> MultiGauge.Row.of(
                        Tags.of("campaign", rs.getString(1), "status", rs.getString(2)), rs.getLong(3)))
                .list()
                .stream()
                .<MultiGauge.Row<?>>map(row -> row)
                .toList();
        // overwrite: a campaign that was deleted, or a status nobody has any more, drops out of the gauge
        leads.register(rows, true);
    }
}
