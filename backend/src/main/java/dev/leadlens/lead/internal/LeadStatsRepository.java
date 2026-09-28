package dev.leadlens.lead.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Aggregates over the {@code lead} rows of one campaign, or of every campaign when {@code campaignId} is null, for
 * the dashboard of docs/11 (S2-07, overall view added in S3-16).
 */
@Repository
class LeadStatsRepository {

    /**
     * Days are counted in German time: the users are there, and a lead found at 00:30 on a Tuesday is a Tuesday lead
     * to them, not a Monday one (as it would be in UTC).
     */
    static final String ZONE = "Europe/Berlin";

    private final JdbcClient jdbc;

    LeadStatsRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Totals totals(@Nullable UUID campaignId) {
        return jdbc.sql("""
                        select count(*) as total,
                               count(*) filter (where first_seen_at >= now() - interval '7 days') as new7d,
                               count(*) filter (where status in ('QUALIFIED','CONTACTED','WON')) as qualified,
                               count(*) filter (where last_scored_at > '-infinity') as scored,
                               round(avg(score) filter (where last_scored_at > '-infinity'))::int as average
                          from lead
                         where (:campaignId::uuid is null or campaign_id = :campaignId::uuid)
                        """)
                .param("campaignId", campaignId)
                .query((rs, rowNum) -> new Totals(
                        rs.getInt("total"), rs.getInt("new7d"), rs.getInt("qualified"), rs.getInt("scored"), (Integer)
                                rs.getObject("average")))
                .single();
    }

    /** Status to count; statuses without a lead are missing. */
    Map<String, Integer> byStatus(@Nullable UUID campaignId) {
        return jdbc
                .sql("""
                        select status, count(*) as n
                          from lead
                         where (:campaignId::uuid is null or campaign_id = :campaignId::uuid)
                         group by status
                        """)
                .param("campaignId", campaignId)
                .query((rs, rowNum) -> Map.entry(rs.getString("status"), rs.getInt("n")))
                .list()
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** One row per day of the last {@code days} days, today included, with zero for a day without new leads. */
    List<DayCount> newPerDay(@Nullable UUID campaignId, int days) {
        return jdbc.sql("""
                        with today as (select (now() at time zone :zone)::date as d)
                        select day::date as day, count(l.id) as n
                          from today,
                               generate_series(today.d - (:days - 1), today.d, interval '1 day') as day
                          left join lead l
                            on (:campaignId::uuid is null or l.campaign_id = :campaignId::uuid)
                           and (l.first_seen_at at time zone :zone)::date = day::date
                         group by day
                         order by day
                        """)
                .param("zone", ZONE)
                .param("days", days)
                .param("campaignId", campaignId)
                .query((rs, rowNum) -> new DayCount(rs.getObject("day", LocalDate.class), rs.getInt("n")))
                .list();
    }

    /**
     * @param qualified leads that reached QUALIFIED or went further (CONTACTED, WON)
     * @param averageScore over scored leads only; null when none is scored yet
     */
    record Totals(
            int total,
            int newLast7Days,
            int qualified,
            int scored,
            @Nullable Integer averageScore) {}

    record DayCount(LocalDate date, int count) {}
}
