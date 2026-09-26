package dev.leadlens.scoring.internal;

import dev.leadlens.organization.OrganizationClassified;
import dev.leadlens.organization.OrganizationUpserted;
import dev.leadlens.organization.SignalDetected;
import dev.leadlens.scoring.LeadScored;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Scores again whenever something the score depends on changed (docs/09 §7): a sighting, a new signal, a
 * classification. What changes with time alone — signals ageing out of their window — is the nightly job's.
 */
@Component
class ScoringListener {

    private final ScoringService scoring;
    private final ApplicationEventPublisher events;
    private final Clock clock = Clock.systemUTC();

    ScoringListener(ScoringService scoring, ApplicationEventPublisher events) {
        this.scoring = scoring;
        this.events = events;
    }

    @ApplicationModuleListener
    void on(OrganizationUpserted event) {
        score(event.campaignId(), event.organizationId());
    }

    @ApplicationModuleListener
    void on(SignalDetected event) {
        score(event.campaignId(), event.organizationId());
    }

    @ApplicationModuleListener
    void on(OrganizationClassified event) {
        score(event.campaignId(), event.organizationId());
    }

    private void score(UUID campaignId, UUID organizationId) {
        Instant scoredAt = clock.instant();
        scoring.score(campaignId, organizationId)
                .ifPresent(scored -> events.publishEvent(
                        new LeadScored(campaignId, scored.organizationId(), scored.score(), scoredAt)));
    }
}
