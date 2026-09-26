package dev.leadlens.campaign.internal;

import dev.leadlens.shared.api.ResourceNotFoundException;
import java.util.UUID;
import org.jobrunr.jobs.annotations.Job;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * What a campaign's schedule starts (S2-08): the same run as "Run now", recorded as triggered by {@value #TRIGGER}.
 * Public because JobRunr calls it by reflection. ≈ a Hangfire recurring job per campaign.
 */
@Component
public class ScheduledCampaignRunJob {

    static final String TRIGGER = "schedule";

    private static final Logger log = LoggerFactory.getLogger(ScheduledCampaignRunJob.class);

    private final CampaignRunService runs;

    ScheduledCampaignRunJob(CampaignRunService runs) {
        this.runs = runs;
    }

    /**
     * A run that cannot start is skipped, not failed: a campaign still running from the last time, or one whose
     * keywords were all withdrawn, is a normal state, and JobRunr would otherwise retry it ten times.
     */
    @Job(name = "Scheduled run of campaign %0", retries = 0)
    public void run(UUID campaignId) {
        try {
            runs.start(campaignId, TRIGGER);
        } catch (IllegalStateException | ResourceNotFoundException skipped) {
            log.info("Scheduled run of campaign {} skipped: {}", campaignId, skipped.getMessage());
        }
    }
}
