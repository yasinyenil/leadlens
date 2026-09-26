package dev.leadlens.extraction;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * What the model proposes for a set of seed terms (docs/09 §3). Also the shape the model is asked to answer in, which
 * is why the lists may arrive as null: {@link KeywordExpander} never hands out anything but the cleaned-up copy.
 *
 * @param synonyms German/English terms a company of this kind uses, at most 15
 * @param osmTags tags from {@code osm-tag-catalog.json} only, at most 8
 * @param negatives look-alike terms to exclude, at most 5
 */
public record KeywordSuggestions(
        @Nullable List<String> synonyms,
        @Nullable List<String> osmTags,
        @Nullable List<String> negatives) {}
