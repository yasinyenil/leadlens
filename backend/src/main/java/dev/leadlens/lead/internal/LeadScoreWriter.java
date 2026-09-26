package dev.leadlens.lead.internal;

import dev.leadlens.scoring.LeadScored;
import dev.leadlens.scoring.Score;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** Stores the scores {@code scoring} computes (docs/02: lead listens to {@code LeadScored}). */
@Component
class LeadScoreWriter {

    private static final Logger log = LoggerFactory.getLogger(LeadScoreWriter.class);

    private final LeadRepository leads;
    private final ObjectMapper json = new ObjectMapper();

    LeadScoreWriter(LeadRepository leads) {
        this.leads = leads;
    }

    @ApplicationModuleListener
    void on(LeadScored event) {
        save(event.campaignId(), event.organizationId(), event.score(), event.scoredAt());
    }

    /** Also the entry point of the nightly rescoring and of a merge, which score without an event. */
    @Transactional
    void save(UUID campaignId, UUID organizationId, Score score, Instant scoredAt) {
        if (leads.saveScore(
                campaignId, organizationId, score.total(), json.writeValueAsString(score.components()), scoredAt)) {
            log.debug("Lead of {} in campaign {} scores {}", organizationId, campaignId, score.total());
        }
    }
}
