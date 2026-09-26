package dev.leadlens.campaign.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import org.jobrunr.scheduling.cron.CronExpression;
import org.jspecify.annotations.Nullable;

/**
 * The cron rules of a campaign schedule (S2-08). JobRunr runs the schedule, so JobRunr's parser decides what is valid:
 * the standard five fields ({@code 0 2 * * *} = every night at 02:00), or six with seconds first.
 *
 * <p>Times are German time. The users are there, and "02:00" has to stay 02:00 across the change to summer time.
 */
final class CampaignSchedules {

    static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    /**
     * A campaign asks Overpass and the Jobsuche API for a whole region; running it more often than hourly would be
     * a load on volunteer-run and public services that no lead list is worth (docs/08).
     */
    static final Duration MIN_INTERVAL = Duration.ofHours(1);

    private CampaignSchedules() {}

    /** @throws IllegalArgumentException with a message the operator can act on */
    static void validate(@Nullable String cron) {
        if (cron == null || cron.isBlank()) {
            return;
        }
        CronExpression expression = parse(cron);
        if (expression.durationBetweenSchedules().compareTo(MIN_INTERVAL) < 0) {
            throw new IllegalArgumentException(
                    "scheduleCron runs more often than once an hour, which the data sources do not allow: " + cron);
        }
    }

    /** @return the next time the schedule fires after now, or null for a manual-only campaign */
    static @Nullable Instant nextRun(@Nullable String cron, Instant now) {
        if (cron == null || cron.isBlank()) {
            return null;
        }
        return parse(cron).next(now, now, ZONE);
    }

    private static CronExpression parse(String cron) {
        try {
            return new CronExpression(cron.trim());
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException(
                    "scheduleCron is not a valid cron expression (e.g. \"0 2 * * *\" for 02:00 every night): " + cron);
        }
    }
}
