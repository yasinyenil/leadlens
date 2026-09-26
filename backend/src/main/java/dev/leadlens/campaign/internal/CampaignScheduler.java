package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.CampaignStatus;
import java.util.UUID;
import org.jobrunr.scheduling.JobScheduler;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Keeps one JobRunr recurring job per scheduled, ACTIVE campaign (S2-08), with the id {@code campaign-run-<id>}.
 *
 * <p>Updated after the campaign's transaction commits, so a rolled-back change never leaves a job behind; and
 * re-synchronised from the table at every start, so the jobs can never drift from what the campaigns say.
 */
@Component
class CampaignScheduler {

    private static final Logger log = LoggerFactory.getLogger(CampaignScheduler.class);

    private final JobScheduler jobs;
    private final CampaignRepository campaigns;

    CampaignScheduler(JobScheduler jobs, CampaignRepository campaigns) {
        this.jobs = jobs;
        this.campaigns = campaigns;
    }

    /** Published by {@link CampaignService} when a campaign's schedule or status may have changed. */
    record ScheduleChanged(UUID campaignId, @Nullable String cron, CampaignStatus status) {}

    @TransactionalEventListener(fallbackExecution = true)
    void on(ScheduleChanged change) {
        sync(change.campaignId(), change.cron(), change.status());
    }

    @EventListener(ApplicationReadyEvent.class)
    void syncAll() {
        campaigns.findAll().forEach(c -> sync(c.getId(), c.getScheduleCron(), c.getStatus()));
    }

    static String jobId(UUID campaignId) {
        return "campaign-run-" + campaignId;
    }

    private void sync(UUID campaignId, @Nullable String cron, CampaignStatus status) {
        if (cron == null || status != CampaignStatus.ACTIVE) {
            jobs.deleteRecurringJob(jobId(campaignId));
            return;
        }
        jobs.<ScheduledCampaignRunJob>scheduleRecurrently(
                jobId(campaignId), cron, CampaignSchedules.ZONE, job -> job.run(campaignId));
        log.info("Campaign {} runs on schedule '{}' ({})", campaignId, cron, CampaignSchedules.ZONE);
    }
}
