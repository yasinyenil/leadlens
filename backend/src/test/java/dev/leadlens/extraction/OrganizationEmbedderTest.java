package dev.leadlens.extraction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import dev.leadlens.extraction.llm.LlmGateway;
import java.util.List;
import org.junit.jupiter.api.Test;

/** docs/09 §6: what an organization's embedding is made of, and the task prefixes nomic-embed-text expects. */
class OrganizationEmbedderTest {

    @Test
    void text_everything_isNameDescriptionCategoriesAndJobTitles() {
        String text = OrganizationEmbedder.text(
                "Rheinlager Krefeld GmbH",
                "Kontraktlogistik am Rhein",
                List.of("Kontraktlogistik", "Kühllager"),
                List.of("Fachkraft Lagerlogistik", "Staplerfahrer"));

        assertThat(text).isEqualTo("""
                        Rheinlager Krefeld GmbH
                        Kontraktlogistik am Rhein
                        Kategorien: Kontraktlogistik, Kühllager
                        Stellen: Fachkraft Lagerlogistik; Staplerfahrer""");
    }

    @Test
    void text_onlyAName_isJustTheName() {
        assertThat(OrganizationEmbedder.text("Muster GmbH", null, List.of(), List.of()))
                .isEqualTo("Muster GmbH");
    }

    @Test
    void text_manyJobTitles_keepsFive() {
        String text =
                OrganizationEmbedder.text("Muster GmbH", " ", List.of(), List.of("a", "b", "c", "d", "e", "f", "g"));

        assertThat(text).isEqualTo("Muster GmbH\nStellen: a; b; c; d; e");
    }

    @Test
    void document_andQuery_carryTheirTaskPrefixes() {
        LlmGateway llm = mock(LlmGateway.class);
        OrganizationEmbedder embedder = new OrganizationEmbedder(llm);

        embedder.document("Muster GmbH");
        embedder.query("  Kühllager ");

        verify(llm).embed("search_document: Muster GmbH");
        verify(llm).embed("search_query: Kühllager");
    }
}
