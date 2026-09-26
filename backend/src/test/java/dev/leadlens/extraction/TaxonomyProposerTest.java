package dev.leadlens.extraction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.leadlens.extraction.TaxonomyProposer.ProposedCategory;
import dev.leadlens.extraction.TaxonomyProposer.ProposedTaxonomy;
import dev.leadlens.extraction.llm.LlmCall;
import dev.leadlens.extraction.llm.LlmGateway;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

/** docs/09 §4: the model proposes, the operator decides; what reaches the operator is tidy and unambiguous. */
class TaxonomyProposerTest {

    private LlmGateway llm;
    private TaxonomyProposer proposer;

    @BeforeEach
    void setUp() {
        llm = mock(LlmGateway.class);
        proposer = new TaxonomyProposer(llm, new PromptLibrary());
    }

    @Test
    void propose_modelAnswer_isReturnedWithCleanCodes() {
        answer(List.of(
                new ProposedCategory("contract logistics", "Kontraktlogistik", "Lagert und kommissioniert für Kunden."),
                new ProposedCategory(null, "Kühl-Lager", "Temperaturgeführte Lagerung.")));

        List<ProposedCategory> categories = proposer.propose("Warehouse NRW", List.of("Lager"));

        assertThat(categories).extracting(ProposedCategory::code).containsExactly("CONTRACT_LOGISTICS", "KUHL_LAGER");
    }

    @Test
    void propose_repeatedReservedOrIncompleteEntries_areDroppedAndRecorded() {
        answer(List.of(
                new ProposedCategory("FULFILMENT", "Fulfilment", "E-Commerce-Versand."),
                new ProposedCategory("fulfilment", "Fulfilment 2", "Doppelt."),
                new ProposedCategory("UNCLASSIFIED", "Sonstige", "Alles andere."),
                new ProposedCategory("COLD", "Kühllager", " ")));

        List<ProposedCategory> categories = proposer.propose("Warehouse NRW", List.of("Lager"));

        assertThat(categories).extracting(ProposedCategory::code).containsExactly("FULFILMENT");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> errors = ArgumentCaptor.forClass(List.class);
        verify(llm).recordValidationErrors(any(), errors.capture());
        assertThat(errors.getValue()).hasSize(3);
    }

    @Test
    void propose_moreThanTen_isCutToTen() {
        List<ProposedCategory> many = new ArrayList<>();
        for (int i = 0; i < 14; i++) {
            many.add(new ProposedCategory("C" + i, "Kategorie " + i, "Beschreibung " + i));
        }
        answer(many);

        assertThat(proposer.propose("Warehouse NRW", List.of("Lager"))).hasSize(TaxonomyProposer.MAX_CATEGORIES);
    }

    @Test
    void propose_nothingUsable_isEmpty() {
        when(llm.structured(any(), eq(ProposedTaxonomy.class))).thenReturn(new ProposedTaxonomy(null));

        assertThat(proposer.propose("Warehouse NRW", List.of("Lager"))).isEmpty();
    }

    @Test
    void propose_prompt_carriesCampaignAndSeeds() {
        answer(List.of());

        proposer.propose("Warehouse NRW: Lagerbetreiber in NRW", List.of("Lager", "Logistik"));

        ArgumentCaptor<LlmCall> call = ArgumentCaptor.forClass(LlmCall.class);
        verify(llm).structured(call.capture(), eq(ProposedTaxonomy.class));
        assertThat(call.getValue().promptVersion()).isEqualTo("propose-taxonomy@v1");
        assertThat(call.getValue().userText()).contains("Lagerbetreiber in NRW").contains("Lager\nLogistik");
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "Contract Logistics|CONTRACT_LOGISTICS",
                "  e-commerce / fulfilment |E_COMMERCE_FULFILMENT",
                "Großhandel|GROSSHANDEL",
                "Kühl-Lager|KUHL_LAGER"
            })
    void code_label_becomesUpperSnakeCase(String raw, String expected) {
        String code = TaxonomyProposer.code(raw);
        // "ß" has no decomposition; upper-casing turns it into "SS"
        assertThat(code).isEqualTo(expected);
    }

    private void answer(List<ProposedCategory> categories) {
        when(llm.structured(any(), eq(ProposedTaxonomy.class))).thenReturn(new ProposedTaxonomy(categories));
    }
}
