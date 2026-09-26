package dev.leadlens.scoring;

import java.util.Optional;
import java.util.UUID;

/** Scores on request: the nightly rescoring and a merge in {@code lead} ask here instead of waiting for an event. */
public interface LeadScorer {

    /** @return empty when the campaign or the organization does not exist */
    Optional<Scored> score(UUID campaignId, UUID organizationId);

    /** @param organizationId the organization actually scored: the survivor when the id asked about was merged */
    record Scored(UUID organizationId, Score score) {}
}
