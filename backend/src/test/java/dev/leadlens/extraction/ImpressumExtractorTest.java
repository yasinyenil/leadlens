package dev.leadlens.extraction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.leadlens.extraction.internal.ExtractionValidator;
import dev.leadlens.extraction.llm.ExtractedOrganization;
import dev.leadlens.extraction.llm.ExtractedOrganization.ExtractedPerson;
import dev.leadlens.extraction.llm.LlmException;
import dev.leadlens.extraction.llm.LlmGateway;
import dev.leadlens.extraction.rules.PostalCodes;
import dev.leadlens.extraction.rules.RuleExtractor;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** docs/09: rules first, model second, and the page has the last word. */
class ImpressumExtractorTest {

    private static final UUID DOCUMENT = UUID.randomUUID();
    private static final String URL = "https://rheinlager-krefeld.de/impressum";

    private static final String PAGE = """
            Impressum
            Rheinlager GmbH & Co. KG
            Hafenstraße 14
            47809 Krefeld
            Vertreten durch: Anna Bergmann
            Registergericht: Amtsgericht Krefeld
            Registernummer: HRB 12345
            USt-IdNr.: DE123456788
            Telefon: +49 2151 555123
            E-Mail: info@rheinlager-krefeld.de
            """;

    private LlmGateway llm;
    private ImpressumExtractor extractor;

    @BeforeEach
    void setUp() {
        PostalCodes postalCodes = new PostalCodes("/fixtures/plz-test.csv");
        llm = mock(LlmGateway.class);
        extractor = new ImpressumExtractor(
                new RuleExtractor(postalCodes),
                llm,
                new ExtractionValidator(postalCodes),
                new PromptLibrary(),
                new StaffingAgencyDetector());
    }

    @Test
    void extract_impressum_buildsACandidateWithTheLegalData() {
        answer(model("Rheinlager GmbH & Co. KG", new ExtractedPerson("Anna Bergmann", "Geschäftsführerin")));

        OrganizationCandidate candidate = extract();

        assertThat(candidate.name()).isEqualTo("Rheinlager GmbH & Co. KG");
        assertThat(candidate.legalForm()).isEqualTo("GmbH & Co. KG");
        assertThat(candidate.registerCourt()).isEqualTo("Amtsgericht Krefeld");
        assertThat(candidate.registerNumber()).isEqualTo("HRB 12345");
        assertThat(candidate.vatId()).isEqualTo("DE123456788");
        assertThat(candidate.address().street()).isEqualTo("Hafenstraße 14");
        assertThat(candidate.phones()).containsExactly("+492151555123");
        assertThat(candidate.emails()).containsExactly("info@rheinlager-krefeld.de");
        assertThat(candidate.people())
                .extracting(OrganizationCandidate.Person::fullName)
                .containsExactly("Anna Bergmann");
        assertThat(candidate.domain()).isEqualTo("rheinlager-krefeld.de");
    }

    @Test
    void extract_everyStoredField_carriesAQuoteFromThePage() {
        answer(model("Rheinlager GmbH & Co. KG"));

        OrganizationCandidate candidate = extract();

        assertThat(candidate.evidence())
                .containsKeys("name", "register_number", "register_court", "vat_id", "location");
        assertThat(candidate.evidence().get("register_number")).isEqualTo("Registernummer: HRB 12345");
        // the quote is a line of the page, so it can never contain something the model made up
        candidate.evidence().values().forEach(quote -> assertThat(PAGE).contains(quote));
    }

    @Test
    void extract_modelUnreachable_stillReturnsWhatTheRulesFound() {
        when(llm.structured(any(), eq(ExtractedOrganization.class))).thenThrow(new LlmException("connection refused"));

        Optional<ExtractionResult> result = extractor.extract(DOCUMENT, URL, PAGE);

        assertThat(result).isPresent();
        assertThat(result.get().usedLlm()).isFalse();
        assertThat(result.get().candidate().registerNumber()).isEqualTo("HRB 12345");
        // the name falls back to the line carrying the legal form
        assertThat(result.get().candidate().name()).isEqualTo("Rheinlager GmbH & Co. KG");
    }

    @Test
    void extract_droppedFields_areRecordedAgainstTheCall() {
        answer(model("Erfundene Logistik GmbH"));

        extractor.extract(DOCUMENT, URL, PAGE);

        verify(llm).recordValidationErrors(any(), eq(List.of("legalName is not in the text")));
    }

    @Test
    void extract_modelSaysAgencyAndTheTextProvesIt_isFlaggedWithTheLine() {
        answer(agency("Rheinlager GmbH & Co. KG"));

        OrganizationCandidate candidate = extractor
                .extract(
                        DOCUMENT, URL, PAGE + "Erlaubnis zur Arbeitnehmerüberlassung erteilt durch die BA Düsseldorf\n")
                .orElseThrow()
                .candidate();

        assertThat(candidate.staffingAgency()).isTrue();
        assertThat(candidate.evidence())
                .containsEntry(
                        "is_staffing_agency", "Erlaubnis zur Arbeitnehmerüberlassung erteilt durch die BA Düsseldorf");
    }

    @Test
    void extract_modelSaysAgencyWithoutProof_isNotFlaggedAndTheClaimIsRecorded() {
        answer(agency("Rheinlager GmbH & Co. KG"));

        OrganizationCandidate candidate = extract();

        // a wrong flag would silence the company's job postings, so a hunch without a line in the text is dropped
        assertThat(candidate.staffingAgency()).isFalse();
        verify(llm).recordValidationErrors(any(), eq(List.of("isStaffingAgency: the text names no staffing business")));
    }

    @Test
    void extract_agencyInTheLegalName_isFlaggedWithoutTheModel() {
        answer(model("Rhein Personaldienstleistungen GmbH"));

        OrganizationCandidate candidate = extractor
                .extract(DOCUMENT, URL, PAGE.replace("Rheinlager GmbH & Co. KG", "Rhein Personaldienstleistungen GmbH"))
                .orElseThrow()
                .candidate();

        assertThat(candidate.staffingAgency()).isTrue();
        assertThat(candidate.evidence()).containsEntry("is_staffing_agency", "Rhein Personaldienstleistungen GmbH");
    }

    @Test
    void extract_ordinaryCompany_isNotAnAgency() {
        answer(model("Rheinlager GmbH & Co. KG"));

        assertThat(extract().staffingAgency()).isFalse();
    }

    @Test
    void extract_textTooShortToBeWorthACall_skipsTheModel() {
        extractor.extract(DOCUMENT, URL, "Rheinlager GmbH");

        verify(llm, never()).structured(any(), any());
    }

    @Test
    void extract_pageWithoutACompany_returnsEmpty() {
        answer(ExtractedOrganization.empty());

        assertThat(extractor.extract(DOCUMENT, URL, "Willkommen auf unserer Seite. ".repeat(10)))
                .isEmpty();
    }

    @Test
    void truncate_longPage_startsAtTheImpressum() {
        String padding = "Lorem ipsum. ".repeat(600);

        String truncated = ImpressumExtractor.truncate(padding + "Impressum\nRheinlager GmbH");

        assertThat(truncated).startsWith("Impressum").contains("Rheinlager GmbH");
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "https://firma.de/impressum|true",
                "https://firma.de/imprint|true",
                "https://firma.de/legal-notice|true",
                "https://firma.de/karriere|false"
            })
    void isLegalNotice_urlAlone_decides(String url, boolean expected) {
        assertThat(ImpressumExtractor.isLegalNotice(url, "")).isEqualTo(expected);
    }

    @Test
    void isLegalNotice_homePageWithLegalWordingInTheFooter_isRecognised() {
        assertThat(ImpressumExtractor.isLegalNotice("https://firma.de/", "Registergericht: Amtsgericht Krefeld"))
                .isTrue();
    }

    @Test
    void isLegalNotice_ordinaryContentPage_isNot() {
        assertThat(ImpressumExtractor.isLegalNotice("https://firma.de/leistungen", "Wir lagern und liefern."))
                .isFalse();
    }

    private OrganizationCandidate extract() {
        return extractor.extract(DOCUMENT, URL, PAGE).orElseThrow().candidate();
    }

    private void answer(ExtractedOrganization response) {
        when(llm.structured(any(), eq(ExtractedOrganization.class))).thenReturn(response);
    }

    private static ExtractedOrganization model(String legalName, ExtractedPerson... people) {
        return new ExtractedOrganization(
                legalName, null, null, null, null, null, List.of(people), List.of(), List.of(), null, null, false);
    }

    private static ExtractedOrganization agency(String legalName) {
        return new ExtractedOrganization(
                legalName, null, null, null, null, null, List.of(), List.of(), List.of(), null, null, true);
    }
}
