package dev.leadlens.lead.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LeadExportServiceTest {

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '`',
            value = {
                "=HYPERLINK(\"http://x\")|'=HYPERLINK(\"http://x\")",
                "+cmd|'+cmd",
                "-2+3+cmd|'-2+3+cmd",
                "@SUM(A1)|'@SUM(A1)",
                "Rheinlager GmbH|Rheinlager GmbH",
                "Hafenstraße 12|Hafenstraße 12"
            })
    void safe_formulaLikeCells_becomeText(String value, String expected) {
        assertThat(LeadExportService.safe(value)).isEqualTo(expected);
    }

    @Test
    void safe_nothing_isEmpty() {
        assertThat(LeadExportService.safe(null)).isEmpty();
    }

    @Test
    void readablePhone_e164_getsSpaces() {
        assertThat(LeadExportService.readablePhone("+492151555123")).isEqualTo("+49 2151 555123");
    }

    @Test
    void fileName_campaignName_becomesASlugWithTheDate() {
        assertThat(LeadExportService.fileName("Kühllager Köln & Umgebung"))
                .startsWith("leads-kuehllager-koeln-umgebung-")
                .endsWith(".csv");
    }
}
