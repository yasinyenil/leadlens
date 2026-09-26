package dev.leadlens.collection.internal.csv;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** The parsing decisions that do not need a database; the import itself is covered by {@code CsvImportIT}. */
class CsvImportServiceTest {

    @Test
    void detectDelimiter_germanExcelHeader_isSemicolon() {
        assertThat(CsvImportService.detectDelimiter("Firma;Straße;PLZ;Ort\nA;B;C;D"))
                .isEqualTo(';');
    }

    @Test
    void detectDelimiter_commaInsideQuotes_doesNotCount() {
        assertThat(CsvImportService.detectDelimiter("\"Firma, Name\";\"Ort, Stadt\";PLZ\n"))
                .isEqualTo(';');
    }

    @Test
    void detectDelimiter_tabs_areFound() {
        assertThat(CsvImportService.detectDelimiter("Firma\tOrt\tPLZ")).isEqualTo('\t');
    }

    @Test
    void detectDelimiter_singleColumn_defaultsToComma() {
        assertThat(CsvImportService.detectDelimiter("Firma\nA\nB")).isEqualTo(',');
    }

    @Test
    void decode_utf8WithBom_dropsTheBom() {
        byte[] bytes =
                concat(new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}, "Straße".getBytes(StandardCharsets.UTF_8));

        CsvImportService.Decoded decoded = CsvImportService.decode(bytes);

        assertThat(decoded.text()).isEqualTo("Straße");
        assertThat(decoded.encoding()).isEqualTo("UTF-8");
    }

    @Test
    void decode_windows1252FromExcel_isRecognised() {
        byte[] bytes = "Kölner Straße".getBytes(Charset.forName("windows-1252"));

        CsvImportService.Decoded decoded = CsvImportService.decode(bytes);

        assertThat(decoded.text()).isEqualTo("Kölner Straße");
        assertThat(decoded.encoding()).isEqualTo("windows-1252");
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] result = new byte[a.length + b.length];
        System.arraycopy(a, 0, result, 0, a.length);
        System.arraycopy(b, 0, result, a.length, b.length);
        return result;
    }
}
