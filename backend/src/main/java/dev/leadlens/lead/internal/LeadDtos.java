package dev.leadlens.lead.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Wire format of the leads list (docs/10). */
final class LeadDtos {

    private LeadDtos() {}

    /**
     * One row of the leads table (docs/11).
     *
     * @param score 0–100 (docs/09 §7); 0 with an empty breakdown means not scored yet
     * @param scoreBreakdown the components of the score, for the tooltip of docs/11
     * @param category the best of the campaign's categories (S2-03); null when unclassified or not classified yet
     */
    @Schema(name = "LeadListItem")
    record LeadListItem(
            UUID id,
            UUID organizationId,
            String name,
            @Nullable String legalForm,
            @Nullable String city,
            @Nullable String postalCode,
            @Nullable String website,
            @Nullable String category,
            boolean hasRegisterEntry,
            int score,
            List<ScoreComponent> scoreBreakdown,
            String status,
            Instant firstSeenAt) {}

    /** One line of the score tooltip, e.g. "Job postings 15/25 — 2 job postings in the last 30 days". */
    @Schema(name = "ScoreComponent")
    record ScoreComponent(String code, String label, int points, int max, String reason) {}

    /**
     * The dashboard KPIs of docs/11 (S2-07).
     *
     * @param qualified leads that reached QUALIFIED or went further (CONTACTED, WON)
     * @param averageScore over the scored leads; null while none is scored
     * @param byStatus every status in pipeline order, zeros included
     * @param newPerDay the last 30 days in German time, oldest first, zeros included
     */
    @Schema(name = "CampaignStats")
    record CampaignStats(
            int leadsTotal,
            int newLast7Days,
            int qualified,
            int scoredLeads,
            @Nullable Integer averageScore,
            List<StatusCount> byStatus,
            List<DayCount> newPerDay) {}

    @Schema(name = "StatusCount")
    record StatusCount(String status, int count) {}

    @Schema(name = "DayCount")
    record DayCount(java.time.LocalDate date, int count) {}

    /**
     * One lead of an organization, for its profile (S3-01).
     *
     * @param campaignName empty when the campaign no longer exists
     */
    @Schema(name = "Lead")
    record LeadView(
            UUID id,
            UUID campaignId,
            String campaignName,
            UUID organizationId,
            int score,
            List<ScoreComponent> scoreBreakdown,
            String status) {}

    /**
     * One entry of a lead's history (S3-01).
     *
     * @param type NOTE, CALL, MEETING (written by a person), STATUS_CHANGE or EXPORT (written by the system)
     * @param body for a status change "NEW → QUALIFIED"
     */
    @Schema(name = "LeadActivity")
    record ActivityView(
            UUID id,
            String type,
            @Nullable String body,
            @Nullable String author,
            Instant createdAt) {

        static ActivityView of(LeadActivityRepository.Activity a) {
            return new ActivityView(a.id(), a.type(), a.body(), a.author(), a.createdAt());
        }
    }

    @Schema(name = "LeadStatusChange")
    record StatusChange(
            @jakarta.validation.constraints.NotBlank String status) {}

    @Schema(name = "NewLeadActivity")
    record NewActivity(
            @jakarta.validation.constraints.NotBlank String type,

            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 4000) String body) {}
}
