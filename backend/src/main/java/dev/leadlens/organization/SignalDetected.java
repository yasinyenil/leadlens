package dev.leadlens.organization;

import java.time.Instant;
import java.util.UUID;

/**
 * A new intent signal for an organization, e.g. a job posting (docs/02, docs/09 §7). Published once per signal, not
 * again when a re-run sees the same posting. {@code scoring} listens to this from S2-06 on.
 *
 * @param type JOB_POSTING, NEW_LOCATION, WEBSITE_CHANGE or MANUAL (docs/07)
 */
public record SignalDetected(UUID signalId, UUID organizationId, UUID campaignId, String type, Instant occurredAt) {}
