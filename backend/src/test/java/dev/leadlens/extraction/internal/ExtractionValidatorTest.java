package dev.leadlens.extraction.internal;

import static org.assertj.core.api.Assertions.assertThat;

import dev.leadlens.extraction.llm.ExtractedOrganization;
import dev.leadlens.extraction.llm.ExtractedOrganization.Address;
import dev.leadlens.extraction.llm.ExtractedOrganization.ExtractedPerson;
import dev.leadlens.extraction.rules.ExtractedFacts;
import dev.leadlens.extraction.rules.PostalCodes;
import dev.leadlens.extraction.rules.RuleExtractor;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** docs/09 §2: nothing the model says is believed unless the page says it too. */
class ExtractionValidatorTest {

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

    private final PostalCodes postalCodes = new PostalCodes("/fixtures/plz-test.csv");
    private final RuleExtractor ruleExtractor = new RuleExtractor(postalCodes);
    private final ExtractionValidator validator = new ExtractionValidator(postalCodes);

    @Test
    void validate_nameThatIsOnThePage_isKept() {
        ExtractionValidator.Validated result = validate(model().legalName("Rheinlager GmbH & Co. KG"));

        assertThat(result.accepted().legalName()).isEqualTo("Rheinlager GmbH & Co. KG");
        assertThat(result.errors()).isEmpty();
    }

    @Test
    void validate_inventedName_isDropped() {
        ExtractionValidator.Validated result = validate(model().legalName("Musterfirma Logistik GmbH"));

        assertThat(result.accepted().legalName()).isNull();
        assertThat(result.errors()).contains("legalName is not in the text");
    }

    @Test
    void validate_nameWithTidiedWhitespace_isStillAccepted() {
        // the model normalising "GmbH  &  Co. KG" is not an invention
        ExtractionValidator.Validated result = validate(model().legalName("Rheinlager  GmbH & Co. KG"));

        assertThat(result.accepted().legalName()).isNotNull();
    }

    @Test
    void validate_inventedPerson_isDroppedWithoutNamingThem() {
        ExtractionValidator.Validated result =
                validate(model().person(new ExtractedPerson("Erika Mustermann", "Geschäftsführerin")));

        // the rule found the one person the page names; the invented one is gone
        assertThat(result.accepted().managingDirectors())
                .extracting(ExtractedPerson::name)
                .containsExactly("Anna Bergmann");
        // docs/12: the log must not repeat the invented name
        assertThat(result.errors()).containsExactly("managingDirector is not in the text");
    }

    @Test
    void validate_vatIdWithABrokenChecksum_isDropped() {
        ExtractionValidator.Validated result =
                validator.validate(model().vatId("DE123456789").build(), PAGE, ExtractedFacts.empty());

        assertThat(result.accepted().vatId()).isNull();
        assertThat(result.errors()).contains("vatId=DE123456789 fails the checksum");
    }

    @Test
    void validate_postalCodeThatDoesNotExist_dropsTheWholeAddress() {
        ExtractionValidator.Validated result = validator.validate(
                model().address(new Address("Hafenstraße 14", "99999", "Krefeld", "DE"))
                        .build(),
                PAGE,
                ExtractedFacts.empty());

        assertThat(result.accepted().address()).isNull();
        assertThat(result.errors()).contains("postalCode=99999 does not exist");
    }

    @Test
    void validate_ruleAddress_beatsTheModel() {
        ExtractionValidator.Validated result =
                validate(model().address(new Address("Woanders 1", "40213", "Düsseldorf", "DE")));

        assertThat(result.accepted().address().city()).isEqualTo("Krefeld");
    }

    @Test
    void validate_registerNumberWithoutACourt_isDropped() {
        ExtractionValidator.Validated result =
                validator.validate(model().registerNumber("HRB 12345").build(), PAGE, ExtractedFacts.empty());

        assertThat(result.accepted().registerNumber()).isNull();
        assertThat(result.accepted().registerCourt()).isNull();
    }

    @Test
    void validate_registerNumberThatIsNotOnThePage_isDropped() {
        ExtractionValidator.Validated result = validator.validate(
                model().registerNumber("HRB 99999")
                        .registerCourt("Amtsgericht Krefeld")
                        .build(),
                PAGE,
                ExtractedFacts.empty());

        assertThat(result.errors()).contains("registerNumber=HRB 99999 is not in the text");
    }

    @Test
    void validate_employeeRangeOutsideTheAllowedValues_isDropped() {
        ExtractionValidator.Validated result = validate(model().employeeRange("about 120"));

        assertThat(result.accepted().employeeRangeGuess()).isNull();
        assertThat(result.errors()).anyMatch(error -> error.startsWith("employeeRangeGuess=about 120"));
    }

    @Test
    void validate_descriptionLongerThan300Characters_isTruncated() {
        ExtractionValidator.Validated result = validate(model().description("x".repeat(500)));

        assertThat(result.accepted().shortDescription()).hasSize(300);
        assertThat(result.errors()).contains("shortDescription was longer than 300 characters");
    }

    @Test
    void validate_contactDetails_alwaysComeFromTheRules() {
        ExtractionValidator.Validated result = validate(model().email("vertrieb@woanders.de"));

        assertThat(result.accepted().emails()).containsExactly("info@rheinlager-krefeld.de");
        assertThat(result.errors()).contains("model returned phone or email values the rules did not find; ignored");
    }

    private ExtractionValidator.Validated validate(ModelBuilder model) {
        return validator.validate(model.build(), PAGE, ruleExtractor.extract(PAGE));
    }

    private static ModelBuilder model() {
        return new ModelBuilder();
    }

    /** Keeps the tests readable: a twelve-argument record constructor in every test would not be. */
    private static final class ModelBuilder {
        private String legalName;
        private Address address;
        private String registerCourt;
        private String registerNumber;
        private String vatId;
        private String description;
        private String employeeRange;
        private final List<ExtractedPerson> people = new ArrayList<>();
        private final List<String> emails = new ArrayList<>();

        ModelBuilder legalName(String value) {
            this.legalName = value;
            return this;
        }

        ModelBuilder address(Address value) {
            this.address = value;
            return this;
        }

        ModelBuilder registerCourt(String value) {
            this.registerCourt = value;
            return this;
        }

        ModelBuilder registerNumber(String value) {
            this.registerNumber = value;
            return this;
        }

        ModelBuilder vatId(String value) {
            this.vatId = value;
            return this;
        }

        ModelBuilder description(String value) {
            this.description = value;
            return this;
        }

        ModelBuilder employeeRange(String value) {
            this.employeeRange = value;
            return this;
        }

        ModelBuilder person(ExtractedPerson value) {
            people.add(value);
            return this;
        }

        ModelBuilder email(String value) {
            emails.add(value);
            return this;
        }

        ExtractedOrganization build() {
            return new ExtractedOrganization(
                    legalName,
                    null,
                    address,
                    registerCourt,
                    registerNumber,
                    vatId,
                    people,
                    List.of(),
                    emails,
                    description,
                    employeeRange,
                    false);
        }
    }
}
