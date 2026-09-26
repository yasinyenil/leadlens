package dev.leadlens.extraction;

import dev.leadlens.extraction.llm.LlmCall;
import dev.leadlens.extraction.llm.LlmGateway;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Proposes synonyms, OSM tags and negative terms for a campaign's seed terms (docs/09 §3, prompt
 * {@code expand-keywords@v1}).
 *
 * <p>Stateless like the rest of {@code extraction} (ADR-0012): the caller passes the seeds and the tags the model may
 * choose from, and gets suggestions back. Storing them, unapproved, is the caller's business.
 *
 * <p>The model's answer is not trusted: a tag outside the allowed list is dropped (and recorded on the call, where a
 * drifting model shows), and the lists are cut to the sizes docs/09 promises.
 */
@Component
public class KeywordExpander {

    static final String PROMPT_VERSION = "expand-keywords@v1";
    static final int MAX_SYNONYMS = 15;
    static final int MAX_OSM_TAGS = 8;
    static final int MAX_NEGATIVES = 5;
    private static final int MAX_TERM_LENGTH = 200;

    private final LlmGateway llm;
    private final PromptLibrary prompts;

    public KeywordExpander(LlmGateway llm, PromptLibrary prompts) {
        this.llm = llm;
        this.prompts = prompts;
    }

    /**
     * @param seeds what the operator typed, e.g. "Lager"
     * @param allowedTags tag to a short description, e.g. {@code building=warehouse} → "Lagerhalle / Warehouse"
     * @throws dev.leadlens.extraction.llm.LlmException when the model is unreachable; there is nothing sensible to
     *     fall back to, and the wizard works without suggestions
     */
    public KeywordSuggestions expand(List<String> seeds, Map<String, String> allowedTags) {
        List<String> cleanSeeds = distinct(seeds, Integer.MAX_VALUE, Set.of());
        if (cleanSeeds.isEmpty()) {
            throw new IllegalArgumentException("At least one search term is needed to suggest more");
        }
        LlmCall call = LlmCall.of("expand-keywords", PROMPT_VERSION, prompt(cleanSeeds, allowedTags));
        KeywordSuggestions answer = llm.structured(call, KeywordSuggestions.class);

        List<String> errors = new ArrayList<>();
        Set<String> seen = lowerCase(cleanSeeds);
        List<String> synonyms = distinct(answer.synonyms(), MAX_SYNONYMS, seen);
        seen.addAll(lowerCase(synonyms));
        List<String> negatives = distinct(answer.negatives(), MAX_NEGATIVES, seen);

        List<String> tags = new ArrayList<>();
        for (String tag : distinct(answer.osmTags(), Integer.MAX_VALUE, Set.of())) {
            if (!allowedTags.containsKey(tag)) {
                errors.add("osmTags: " + tag + " is not in osm-tag-catalog.json");
            } else if (tags.size() < MAX_OSM_TAGS) {
                tags.add(tag);
            }
        }
        llm.recordValidationErrors(call, errors);
        return new KeywordSuggestions(synonyms, List.copyOf(tags), negatives);
    }

    private String prompt(List<String> seeds, Map<String, String> allowedTags) {
        String tags = allowedTags.entrySet().stream()
                .map(entry -> entry.getKey() + ": " + entry.getValue())
                .collect(Collectors.joining("\n"));
        return prompts.render(PROMPT_VERSION, Map.of("seeds", String.join("\n", seeds), "tags", tags));
    }

    /** Trimmed, non-blank, case-insensitively unique, not already in {@code exclude}, at most {@code limit}. */
    private static List<String> distinct(@Nullable List<String> terms, int limit, Set<String> exclude) {
        if (terms == null) {
            return List.of();
        }
        Map<String, String> byLowerCase = new LinkedHashMap<>();
        for (String term : terms) {
            if (term == null) {
                continue;
            }
            String trimmed = term.trim();
            String key = trimmed.toLowerCase(Locale.ROOT);
            if (trimmed.isEmpty() || trimmed.length() > MAX_TERM_LENGTH || exclude.contains(key)) {
                continue;
            }
            byLowerCase.putIfAbsent(key, trimmed);
            if (byLowerCase.size() == limit) {
                break;
            }
        }
        return List.copyOf(byLowerCase.values());
    }

    private static Set<String> lowerCase(List<String> terms) {
        return terms.stream()
                .map(term -> term.toLowerCase(Locale.ROOT))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
