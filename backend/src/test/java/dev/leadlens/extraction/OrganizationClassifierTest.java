package dev.leadlens.extraction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.leadlens.extraction.OrganizationClassifier.Answer;
import dev.leadlens.extraction.OrganizationClassifier.CategoryOption;
import dev.leadlens.extraction.OrganizationClassifier.CategoryScore;
import dev.leadlens.extraction.OrganizationClassifier.Classification;
import dev.leadlens.extraction.OrganizationClassifier.Company;
import dev.leadlens.extraction.llm.LlmCall;
import dev.leadlens.extraction.llm.LlmGateway;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** docs/09 §4: codes only from the list, at most two, below 0.5 is UNCLASSIFIED, WZ only from the 88 divisions. */
class OrganizationClassifierTest {

    private static final List<CategoryOption> OPTIONS = List.of(
            new CategoryOption("CONTRACT_LOGISTICS", "Kontraktlogistik", "Lagert für Kunden."),
            new CategoryOption("FORWARDING", "Spedition", "Organisiert Transporte."),
            new CategoryOption("COLD_STORAGE", "Kühllager", "Temperaturgeführt."));

    private static final Company COMPANY =
            new Company("Rheinlager Krefeld GmbH", "Kontraktlogistik am Rhein", List.of("building=warehouse"));

    private LlmGateway llm;
    private OrganizationClassifier classifier;

    @BeforeEach
    void setUp() {
        llm = mock(LlmGateway.class);
        classifier = new OrganizationClassifier(llm, new PromptLibrary(), new WzDivisions());
    }

    @Test
    void classify_confidentAnswer_keepsTheBestTwoBestFirst() {
        answer(new Answer(
                List.of(
                        new Answer.Score("FORWARDING", 0.6),
                        new Answer.Score("CONTRACT_LOGISTICS", 0.9),
                        new Answer.Score("COLD_STORAGE", 0.55)),
                "52"));

        Classification result = classifier.classify(COMPANY, OPTIONS);

        assertThat(result.categories())
                .containsExactly(new CategoryScore("CONTRACT_LOGISTICS", 0.9), new CategoryScore("FORWARDING", 0.6));
        assertThat(result.wzCode()).isEqualTo("52");
        assertThat(result.isUnclassified()).isFalse();
    }

    @Test
    void classify_lowConfidence_isUnclassified() {
        answer(new Answer(List.of(new Answer.Score("CONTRACT_LOGISTICS", 0.4)), "52"));

        Classification result = classifier.classify(COMPANY, OPTIONS);

        assertThat(result.isUnclassified()).isTrue();
        assertThat(result.wzCode()).isEqualTo("52");
    }

    @Test
    void classify_inventedCodeAndUnknownDivision_areDroppedAndRecorded() {
        answer(new Answer(List.of(new Answer.Score("WAREHOUSING", 0.95)), "40"));

        Classification result = classifier.classify(COMPANY, OPTIONS);

        assertThat(result.isUnclassified()).isTrue();
        assertThat(result.wzCode()).isNull();
        verify(llm)
                .recordValidationErrors(
                        any(),
                        eq(List.of(
                                "categories: WAREHOUSING is not one of the categories",
                                "wzCode: 40 is not a WZ 2008 division")));
    }

    @Test
    void classify_confidenceOutOfRange_isClamped() {
        answer(new Answer(List.of(new Answer.Score("COLD_STORAGE", 7.5)), null));

        assertThat(classifier.classify(COMPANY, OPTIONS).categories())
                .containsExactly(new CategoryScore("COLD_STORAGE", 1.0));
    }

    @Test
    void classify_wzWithSubclass_isTheDivision() {
        answer(new Answer(List.of(), "52.10"));

        assertThat(classifier.classify(COMPANY, OPTIONS).wzCode()).isEqualTo("52");
    }

    @Test
    void classify_emptyAnswer_isUnclassifiedWithoutWz() {
        answer(new Answer(null, null));

        Classification result = classifier.classify(COMPANY, OPTIONS);

        assertThat(result.isUnclassified()).isTrue();
        assertThat(result.wzCode()).isNull();
    }

    @Test
    void classify_prompt_showsTheCompanyTheCategoriesAndTheDivisions() {
        answer(new Answer(List.of(), null));

        classifier.classify(COMPANY, OPTIONS);

        ArgumentCaptor<LlmCall> call = ArgumentCaptor.forClass(LlmCall.class);
        verify(llm).structured(call.capture(), eq(Answer.class));
        assertThat(call.getValue().promptVersion()).isEqualTo("classify@v1");
        assertThat(call.getValue().userText())
                .contains("Rheinlager Krefeld GmbH")
                .contains("building=warehouse")
                .contains("COLD_STORAGE: Kühllager - Temperaturgeführt.")
                .contains("52 Lagerei")
                .doesNotContain("{company}", "{categories}", "{wz}");
    }

    private void answer(Answer answer) {
        when(llm.structured(any(), eq(Answer.class))).thenReturn(answer);
    }
}
