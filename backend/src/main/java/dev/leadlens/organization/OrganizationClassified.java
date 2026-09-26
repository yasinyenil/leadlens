package dev.leadlens.organization;

import java.util.UUID;

/**
 * An organization was classified for a campaign (S2-03), which changes its category fit. Classification runs after
 * the sighting that triggered it, so without this event the score would only catch up at night (S2-06).
 */
public record OrganizationClassified(UUID organizationId, UUID campaignId) {}
