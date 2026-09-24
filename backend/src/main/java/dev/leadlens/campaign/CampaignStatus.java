package dev.leadlens.campaign;

/** Lifecycle of a campaign. {@code DELETE /campaigns/{id}} archives instead of deleting (docs/10). */
public enum CampaignStatus {
    ACTIVE,
    PAUSED,
    ARCHIVED
}
