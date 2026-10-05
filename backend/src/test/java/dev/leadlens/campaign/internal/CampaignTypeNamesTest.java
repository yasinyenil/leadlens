package dev.leadlens.campaign.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class CampaignTypeNamesTest {

    @Test
    void normalise_untidyNames_trimsAndCollapsesWhitespace() {
        assertThat(CampaignTypeNames.normalise(List.of("  Erneuerbare   Energien ", "Wind")))
                .containsExactly("Erneuerbare Energien", "Wind");
    }

    @Test
    void normalise_sameNameInAnotherCase_keepsTheFirstSpelling() {
        assertThat(CampaignTypeNames.normalise(List.of("Solar", "solar", "SOLAR")))
                .containsExactly("Solar");
    }

    @Test
    void normalise_blankAndNullEntries_areDropped() {
        assertThat(CampaignTypeNames.normalise(Arrays.asList("", "   ", null, "Wind")))
                .containsExactly("Wind");
    }

    @Test
    void normalise_nameLongerThanTheLimit_isRejected() {
        String tooLong = "x".repeat(CampaignTypeNames.MAX_LENGTH + 1);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> CampaignTypeNames.normalise(List.of(tooLong)))
                .withMessageContaining("40 characters");
    }

    @Test
    void normalise_moreNamesThanACampaignMayHave_isRejected() {
        List<String> tooMany = IntStream.rangeClosed(0, CampaignTypeNames.MAX_PER_CAMPAIGN)
                .mapToObj(i -> "Type " + i)
                .toList();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> CampaignTypeNames.normalise(tooMany))
                .withMessageContaining("at most 10 types");
    }
}
