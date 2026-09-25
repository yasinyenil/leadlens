package dev.leadlens.campaign;

import java.util.UUID;

/**
 * An operator asked for a campaign to run (docs/10). Published after the {@code campaign_run} row commits and kept
 * by the Modulith event registry, so a restart between the click and the first query replays it.
 *
 * <p>The payload stays small on purpose: {@code collection} reads what it needs through
 * {@link CampaignPlans}, which keeps one source of truth for what a campaign is asking for.
 */
public record CampaignRunStarted(UUID runId, UUID campaignId) {}
