package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.OsmTagVocabulary;
import dev.leadlens.campaign.internal.CampaignRunDtos.KeywordSuggestionsView;
import dev.leadlens.campaign.internal.CampaignRunDtos.OsmTagSuggestion;
import dev.leadlens.extraction.KeywordExpander;
import dev.leadlens.extraction.KeywordSuggestions;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * Keyword expansion for the wizard (S1-11, docs/09 §3).
 *
 * <p>Nothing is stored here: the wizard asks before the campaign exists, shows the suggestions as chips, and saves
 * what the operator ticked as approved and the rest as not approved through {@code PUT /campaigns/{id}/keywords}. No
 * {@code @Transactional} either, on purpose: the call waits up to two minutes for the model, and a transaction around
 * it would hold a database connection the whole time for nothing.
 */
@Service
class KeywordExpansionService {

    private final KeywordExpander expander;
    private final OsmTagVocabulary vocabulary;

    KeywordExpansionService(KeywordExpander expander, OsmTagVocabulary vocabulary) {
        this.expander = expander;
        this.vocabulary = vocabulary;
    }

    KeywordSuggestionsView expand(List<String> seeds) {
        Map<String, String> allowed = new LinkedHashMap<>();
        for (OsmTagVocabulary.Tag tag : vocabulary.tags()) {
            allowed.put(tag.tag(), tag.description());
        }
        KeywordSuggestions suggestions = expander.expand(seeds, allowed);
        return new KeywordSuggestionsView(
                Objects.requireNonNull(suggestions.synonyms()),
                Objects.requireNonNull(suggestions.osmTags()).stream()
                        .map(tag -> new OsmTagSuggestion(tag, allowed.get(tag)))
                        .toList(),
                Objects.requireNonNull(suggestions.negatives()));
    }
}
