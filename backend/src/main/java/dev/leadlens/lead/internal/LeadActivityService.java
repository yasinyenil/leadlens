package dev.leadlens.lead.internal;

import dev.leadlens.campaign.CampaignPlans;
import dev.leadlens.organization.OrganizationSearch;
import dev.leadlens.shared.api.ResourceNotFoundException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The sales side of a lead (S3-01): where it stands in the pipeline of docs/01 and what people did about it. A status
 * change is written into the history as it happens, so the timeline shows who moved a lead and when, next to the
 * notes that explain why.
 */
@Service
@Transactional
class LeadActivityService {

    static final Set<String> STATUSES = Set.copyOf(LeadStatsService.STATUSES);
    /** STATUS_CHANGE and EXPORT are written by the system, never typed. */
    static final Set<String> MANUAL_TYPES = Set.of("NOTE", "CALL", "MEETING");

    static final int MAX_BODY = 4000;

    private final LeadActivityRepository leads;
    private final CampaignPlans campaigns;
    private final OrganizationSearch organizations;

    LeadActivityService(LeadActivityRepository leads, CampaignPlans campaigns, OrganizationSearch organizations) {
        this.leads = leads;
        this.campaigns = campaigns;
        this.organizations = organizations;
    }

    /** Changing to the same status is not a change and writes nothing. */
    LeadDtos.LeadView changeStatus(UUID leadId, String status, @Nullable String user) {
        String next = status == null ? "" : status.trim().toUpperCase(java.util.Locale.ROOT);
        if (!STATUSES.contains(next)) {
            throw new IllegalArgumentException(
                    "Unknown status " + status + ". Statuses are: " + LeadStatsService.STATUSES);
        }
        LeadActivityRepository.LeadRef lead = require(leadId, true);
        if (!lead.status().equals(next)) {
            leads.setStatus(leadId, next);
            leads.add(leadId, "STATUS_CHANGE", lead.status() + " → " + next, user);
        }
        return view(require(leadId, false));
    }

    LeadDtos.ActivityView addActivity(UUID leadId, String type, String body, @Nullable String user) {
        String kind = type == null ? "" : type.trim().toUpperCase(java.util.Locale.ROOT);
        if (!MANUAL_TYPES.contains(kind)) {
            throw new IllegalArgumentException("An activity is a NOTE, CALL or MEETING");
        }
        if (body == null || body.isBlank()) {
            throw new IllegalArgumentException("Write what happened");
        }
        if (body.length() > MAX_BODY) {
            throw new IllegalArgumentException("Keep it under " + MAX_BODY + " characters");
        }
        require(leadId, false);
        return LeadDtos.ActivityView.of(leads.add(leadId, kind, body.trim(), user));
    }

    @Transactional(readOnly = true)
    List<LeadDtos.ActivityView> activities(UUID leadId) {
        require(leadId, false);
        return leads.of(leadId).stream().map(LeadDtos.ActivityView::of).toList();
    }

    /** The leads of an organization in every campaign, for its profile; a merged id answers for the survivor. */
    @Transactional(readOnly = true)
    List<LeadDtos.LeadView> ofOrganization(UUID organizationId) {
        return leads.ofOrganization(organizations.current(organizationId)).stream()
                .map(this::view)
                .toList();
    }

    private LeadActivityRepository.LeadRef require(UUID leadId, boolean lock) {
        return leads.find(leadId, lock).orElseThrow(() -> new ResourceNotFoundException("No lead " + leadId));
    }

    private LeadDtos.LeadView view(LeadActivityRepository.LeadRef lead) {
        String campaign = campaigns
                .find(lead.campaignId())
                .map(CampaignPlans.RunPlan::name)
                .orElse("");
        return new LeadDtos.LeadView(
                lead.id(),
                lead.campaignId(),
                campaign,
                lead.organizationId(),
                lead.score(),
                LeadService.breakdown(lead.breakdownJson()),
                lead.status());
    }
}
