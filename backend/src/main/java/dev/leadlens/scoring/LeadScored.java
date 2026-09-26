package dev.leadlens.scoring;

import java.time.Instant;
import java.util.UUID;

/**
 * An organization was scored for a campaign (docs/02). {@code lead} stores it on the lead.
 *
 * @param scoredAt when the facts were read, so a late event cannot overwrite a newer score
 */
public record LeadScored(UUID campaignId, UUID organizationId, Score score, Instant scoredAt) {}
