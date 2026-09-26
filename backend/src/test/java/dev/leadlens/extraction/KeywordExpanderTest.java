package dev.leadlens.extraction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.leadlens.extraction.llm.LlmCall;
import dev.leadlens.extraction.llm.LlmException;
import dev.leadlens.extraction.llm.LlmGateway;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** docs/09 §3: the model suggests, the catalog decides, and the sizes are what the wizard was promised. */
class KeywordExpanderTest {

    private static final Map<String, String> CATALOG = Map.of(
            "building=warehouse", "Lagerhalle / Warehouse",
            "industrial=logistics", "Logistik / Logistics",
            "office=logistics", "Logistikbüro / Logistics office");

    private LlmGateway llm;
    private KeywordExpander expander;

    @BeforeEach
    void setUp() {
        llm = mock(LlmGateway.class);
        expander = new KeywordExpander(llm, new PromptLibrary());
    }

    @Test
    void expand_modelAnswer_isReturnedCleanedUp() {
        answer(new KeywordSuggestions(
                List.of(" Lagerhalle ", "Logistikzentrum"), List.of("building=warehouse"), List.of("Lagerfeuer")));

        KeywordSuggestions suggestions = expander.expand(List.of("Lager"), CATALOG);

        assertThat(suggestions.synonyms()).containsExactly("Lagerhalle", "Logistikzentrum");
        assertThat(suggestions.osmTags()).containsExactly("building=warehouse");
        assertThat(suggestions.negatives()).containsExactly("Lagerfeuer");
    }

    @Test
    void expand_tagOutsideTheCatalog_isDroppedAndRecorded() {
        answer(new KeywordSuggestions(List.of(), List.of("building=warehouse", "landuse=warehouse"), List.of()));

        KeywordSuggestions suggestions = expander.expand(List.of("Lager"), CATALOG);

        assertThat(suggestions.osmTags()).containsExactly("building=warehouse");
        verify(llm)
                .recordValidationErrors(
                        any(LlmCall.class), eq(List.of("osmTags: landuse=warehouse is not in osm-tag-catalog.json")));
    }

    @Test
    void expand_seedRepeatedAsSynonym_isNotSuggestedAgain() {
        answer(new KeywordSuggestions(List.of("lager", "Lagerhalle", "LAGERHALLE"), List.of(), List.of("Lagerhalle")));

        KeywordSuggestions suggestions = expander.expand(List.of("Lager"), CATALOG);

        assertThat(suggestions.synonyms()).containsExactly("Lagerhalle");
        // a term cannot be both wanted and excluded
        assertThat(suggestions.negatives()).isEmpty();
    }

    @Test
    void expand_tooManySuggestions_isCutToTheDocumentedSizes() {
        List<String> many = IntStream.range(0, 30).mapToObj(i -> "Begriff " + i).toList();
        answer(new KeywordSuggestions(
                many, List.of(), many.stream().map(t -> "Nicht " + t).toList()));

        KeywordSuggestions suggestions = expander.expand(List.of("Lager"), CATALOG);

        assertThat(suggestions.synonyms()).hasSize(KeywordExpander.MAX_SYNONYMS);
        assertThat(suggestions.negatives()).hasSize(KeywordExpander.MAX_NEGATIVES);
    }

    @Test
    void expand_modelReturnsNulls_givesEmptyLists() {
        answer(new KeywordSuggestions(null, null, null));

        KeywordSuggestions suggestions = expander.expand(List.of("Lager"), CATALOG);

        assertThat(suggestions.synonyms()).isEmpty();
        assertThat(suggestions.osmTags()).isEmpty();
        assertThat(suggestions.negatives()).isEmpty();
    }

    @Test
    void expand_prompt_listsTheSeedsAndOnlyTheAllowedTags() {
        answer(new KeywordSuggestions(List.of(), List.of(), List.of()));

        expander.expand(List.of("Lager", "Spedition"), CATALOG);

        ArgumentCaptor<LlmCall> call = ArgumentCaptor.forClass(LlmCall.class);
        verify(llm).structured(call.capture(), eq(KeywordSuggestions.class));
        assertThat(call.getValue().promptVersion()).isEqualTo("expand-keywords@v1");
        assertThat(call.getValue().userText())
                .contains("Lager\nSpedition")
                .contains("building=warehouse: Lagerhalle / Warehouse")
                .doesNotContain("{seeds}", "{tags}");
    }

    @Test
    void expand_blankSeeds_isRejectedWithoutCallingTheModel() {
        assertThatThrownBy(() -> expander.expand(List.of(" "), CATALOG)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void expand_modelUnreachable_passesTheFailureOn() {
        when(llm.structured(any(), eq(KeywordSuggestions.class))).thenThrow(new LlmException("connection refused"));

        assertThatThrownBy(() -> expander.expand(List.of("Lager"), CATALOG)).isInstanceOf(LlmException.class);
    }

    private void answer(KeywordSuggestions suggestions) {
        when(llm.structured(any(), eq(KeywordSuggestions.class))).thenReturn(suggestions);
    }
}
