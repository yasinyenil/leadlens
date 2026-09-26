package dev.leadlens.lead.internal;

import org.jobrunr.jobs.annotations.Job;
import org.springframework.stereotype.Component;

/** The nightly rescoring of docs/09 §7. Public because JobRunr calls it by reflection. */
@Component
public class RescoringJob {

    private final RescoringService rescoring;

    RescoringJob(RescoringService rescoring) {
        this.rescoring = rescoring;
    }

    @Job(name = "Rescore the leads of active campaigns")
    public void run() {
        rescoring.rescoreActiveCampaigns();
    }
}
