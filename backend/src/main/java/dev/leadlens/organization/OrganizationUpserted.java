package dev.leadlens.organization;

import java.util.UUID;

/**
 * An organization was created or updated (docs/02). {@code scoring} listens to this; until S2-06 exists, it is the
 * audit trail of what the pipeline produced.
 *
 * @param created true when this sighting created the organization, false when it updated a known one
 */
public record OrganizationUpserted(UUID organizationId, UUID campaignId, String name, boolean created) {}
