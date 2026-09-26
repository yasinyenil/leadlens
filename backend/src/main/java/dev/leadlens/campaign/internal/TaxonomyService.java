package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.CampaignTaxonomies;
import dev.leadlens.campaign.internal.TaxonomyDtos.CategoryView;
import dev.leadlens.campaign.internal.TaxonomyDtos.ProposeTaxonomy;
import dev.leadlens.extraction.TaxonomyProposer;
import dev.leadlens.shared.api.ResourceNotFoundException;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A campaign's taxonomy (docs/09 §4): proposed by the model, edited and saved by the operator, read by
 * {@code organization} to classify.
 */
@Service
class TaxonomyService implements CampaignTaxonomies {

    static final int MAX_CATEGORIES = 20;

    private final TaxonomyRepository taxonomy;
    private final CampaignRepository campaigns;
    private final TaxonomyProposer proposer;

    TaxonomyService(TaxonomyRepository taxonomy, CampaignRepository campaigns, TaxonomyProposer proposer) {
        this.taxonomy = taxonomy;
        this.campaigns = campaigns;
        this.proposer = proposer;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Category> categories(UUID campaignId) {
        return taxonomy.findAll(campaignId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Category> byIds(Collection<UUID> categoryIds) {
        return taxonomy.findByIds(categoryIds);
    }

    @Transactional(readOnly = true)
    List<CategoryView> list(UUID campaignId) {
        requireCampaign(campaignId);
        return taxonomy.findAll(campaignId).stream().map(TaxonomyService::view).toList();
    }

    /**
     * Replaces the taxonomy. A code that stays keeps its id, so the companies already sorted into it stay sorted; a
     * code that goes takes its classifications with it. A changed description reaches the companies on their next
     * classification, because the category list is part of what decides whether to classify again.
     */
    @Transactional
    List<CategoryView> replace(UUID campaignId, List<CategoryView> requested) {
        requireCampaign(campaignId);
        if (requested.size() > MAX_CATEGORIES) {
            throw new IllegalArgumentException("A campaign has at most " + MAX_CATEGORIES + " categories");
        }
        Set<String> codes = new LinkedHashSet<>();
        for (CategoryView category : requested) {
            String code = TaxonomyProposer.code(category.code());
            if (code.isEmpty() || code.equals(TaxonomyProposer.UNCLASSIFIED)) {
                throw new IllegalArgumentException("Category code " + category.code() + " is empty or reserved");
            }
            if (!codes.add(code)) {
                throw new IllegalArgumentException("Category code " + code + " appears twice");
            }
        }
        taxonomy.deleteAllExcept(campaignId, codes);
        for (CategoryView category : requested) {
            taxonomy.upsert(
                    campaignId,
                    TaxonomyProposer.code(category.code()),
                    category.label().trim(),
                    category.description().trim());
        }
        return list(campaignId);
    }

    /** Not transactional: it waits for the model, and holding a connection that long helps nobody (as in S1-11). */
    List<CategoryView> propose(ProposeTaxonomy request) {
        String campaign = request.description() == null || request.description().isBlank()
                ? request.name()
                : request.name() + ": " + request.description();
        return proposer.propose(campaign, request.seeds()).stream()
                .map(category -> new CategoryView(category.code(), category.label(), category.description()))
                .toList();
    }

    private void requireCampaign(UUID campaignId) {
        if (!campaigns.existsById(campaignId)) {
            throw new ResourceNotFoundException("No campaign " + campaignId);
        }
    }

    private static CategoryView view(Category category) {
        return new CategoryView(category.code(), category.label(), category.description());
    }
}
