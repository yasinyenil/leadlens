package dev.leadlens.campaign;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * The categories a campaign sorts its companies into (docs/09 §4). {@code organization} reads them to classify, and
 * hands them to {@code extraction} as arguments (ADR-0012).
 */
public interface CampaignTaxonomies {

    /** @return the campaign's categories by code; empty when it has none, in which case nothing is classified */
    List<Category> categories(UUID campaignId);

    /** Looks categories up by id, across campaigns; unknown ids are left out. For labels on pages that span them. */
    List<Category> byIds(Collection<UUID> categoryIds);

    /**
     * @param description what the classifier reads to decide whether a company belongs here
     */
    record Category(UUID id, UUID campaignId, String code, String label, String description) {}
}
