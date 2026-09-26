package dev.leadlens.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The shipped WZ 2008 list: 88 divisions, and the ways a model tends to write a code. */
class WzDivisionsTest {

    private final WzDivisions wz = new WzDivisions();

    @Test
    void all_hasTheEightyEightDivisionsInOrder() {
        assertThat(wz.all()).hasSize(88);
        assertThat(wz.all().getFirst().code()).isEqualTo("01");
        assertThat(wz.all().getLast().code()).isEqualTo("99");
        assertThat(wz.all()).allSatisfy(division -> {
            assertThat(division.german()).isNotBlank();
            assertThat(division.english()).isNotBlank();
        });
    }

    @ParameterizedTest
    @CsvSource({"52,52", "52.10,52", "WZ 52,52", "1,01", "01,01"})
    void find_codeAsAModelWritesIt_isTheDivision(String raw, String expected) {
        assertThat(wz.find(raw)).get().extracting(WzDivisions.Division::code).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"04", "40", "100", "Lagerei", ""})
    void find_unknownCode_isEmpty(String raw) {
        assertThat(wz.find(raw)).isEmpty();
    }

    @Test
    void find_warehousing_hasItsGermanTitle() {
        assertThat(wz.find("52"))
                .get()
                .extracting(WzDivisions.Division::german)
                .asString()
                .startsWith("Lagerei");
    }
}
