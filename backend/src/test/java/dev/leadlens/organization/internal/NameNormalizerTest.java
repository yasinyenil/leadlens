package dev.leadlens.organization.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class NameNormalizerTest {

    @ParameterizedTest
    @CsvSource({
        "Muster Logistik GmbH, muster logistik",
        "Muster Logistik GmbH & Co. KG, muster logistik",
        "MUSTER LOGISTIK AG, muster logistik",
        "Muster-Logistik e.K., muster logistik",
        "Muster Logistik UG (haftungsbeschränkt), muster logistik"
    })
    void normalize_legalForms_areStripped(String name, String expected) {
        assertThat(NameNormalizer.normalize(name)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
        "Kölner Spedition, kolner spedition",
        "Grüße Logistik, grusse logistik",
        "Müller & Söhne, muller und sohne"
    })
    void normalize_germanCharacters_areFolded(String name, String expected) {
        assertThat(NameNormalizer.normalize(name)).isEqualTo(expected);
    }

    @Test
    void normalize_sameCompanyWrittenDifferently_endsUpIdentical() {
        // this is what makes the fuzzy rules of S2-05 work at all
        assertThat(NameNormalizer.normalize("Muster Logistik GmbH"))
                .isEqualTo(NameNormalizer.normalize("muster-logistik"))
                .isEqualTo(NameNormalizer.normalize("  Muster   Logistik  "));
    }

    @Test
    void normalize_differentCompanies_stayDifferent() {
        assertThat(NameNormalizer.normalize("Muster Logistik GmbH"))
                .isNotEqualTo(NameNormalizer.normalize("Muster Transport GmbH"));
    }
}
