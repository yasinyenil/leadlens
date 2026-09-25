package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.internal.CampaignRunDtos.KeywordView;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The keyword list of a campaign (docs/10).
 *
 * <p>S1-11 will add the LLM that proposes terms; saving and approving them is separate on purpose, because nothing
 * reaches a source without a human having ticked it (docs/09 §3).
 */
@Service
@Transactional
class CampaignKeywordService {

    private static final Set<String> KINDS = Set.of("SEED", "EXPANDED", "OSM_TAG", "NEGATIVE");

    private final CampaignKeywordRepository keywords;
    private final CampaignRepository campaigns;

    CampaignKeywordService(CampaignKeywordRepository keywords, CampaignRepository campaigns) {
        this.keywords = keywords;
        this.campaigns = campaigns;
    }

    @Transactional(readOnly = true)
    List<KeywordView> list(UUID campaignId) {
        requireCampaign(campaignId);
        return keywords.findAll(campaignId).stream()
                .map(keyword -> new KeywordView(keyword.term(), keyword.language(), keyword.kind(), keyword.approved()))
                .toList();
    }

    List<KeywordView> replace(UUID campaignId, List<KeywordView> requested) {
        requireCampaign(campaignId);
        List<CampaignKeywordRepository.Keyword> rows = requested.stream()
                .map(CampaignKeywordService::validate)
                .distinct()
                .toList();
        keywords.replaceAll(campaignId, rows);
        return list(campaignId);
    }

    private static CampaignKeywordRepository.Keyword validate(KeywordView view) {
        String kind = view.kind().trim().toUpperCase(java.util.Locale.ROOT);
        if (!KINDS.contains(kind)) {
            throw new IllegalArgumentException("kind must be one of " + KINDS + ", was " + view.kind());
        }
        String term = view.term().trim();
        if (kind.equals("OSM_TAG") && !term.matches("[a-z_:]+=[A-Za-z0-9_:*|-]+")) {
            // The connector drops unknown tags anyway, but a clear error beats a run that silently finds nothing.
            throw new IllegalArgumentException("An OSM_TAG must look like key=value, was " + term);
        }
        String language = view.language() == null || view.language().isBlank()
                ? "de"
                : view.language().trim();
        return new CampaignKeywordRepository.Keyword(term, language, kind, view.approved());
    }

    private void requireCampaign(UUID campaignId) {
        if (!campaigns.existsById(campaignId)) {
            throw new dev.leadlens.shared.api.ResourceNotFoundException("No campaign " + campaignId);
        }
    }
}
