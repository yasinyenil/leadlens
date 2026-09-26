package dev.leadlens.campaign.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;

import java.time.Instant;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CampaignSchedulesTest {

    @ParameterizedTest
    @ValueSource(strings = {"0 2 * * *", "30 6 * * 1", "0 0 1 * *", "0 0 2 * * *", "0 */6 * * *"})
    void validate_hourlyOrRarer_isAccepted(String cron) {
        assertThatNoException().isThrownBy(() -> CampaignSchedules.validate(cron));
    }

    @Test
    void validate_blank_meansManualOnly() {
        assertThatNoException().isThrownBy(() -> CampaignSchedules.validate(null));
        assertThatNoException().isThrownBy(() -> CampaignSchedules.validate(" "));
        assertThat(CampaignSchedules.nextRun(null, Instant.now())).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"every night please", "0 25 * * *", "* * *"})
    void validate_notACron_isRejectedWithAnExample(String cron) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CampaignSchedules.validate(cron))
                .withMessageContaining("0 2 * * *");
    }

    @ParameterizedTest
    @ValueSource(strings = {"* * * * *", "*/15 * * * *", "0 * * * * *"})
    void validate_moreOftenThanHourly_isRejected(String cron) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CampaignSchedules.validate(cron))
                .withMessageContaining("once an hour");
    }

    @Test
    void nextRun_nightly_isTwoOClockGermanTimeAcrossSummerTime() {
        // Sunday 25 Oct 2026 the clocks go back at 03:00. 02:00 must stay 02:00 on the wall on both sides.
        Instant before =
                ZonedDateTime.parse("2026-10-24T12:00:00+02:00[Europe/Berlin]").toInstant();

        Instant changeNight = CampaignSchedules.nextRun("0 2 * * *", before);
        Instant winterNight = CampaignSchedules.nextRun("0 2 * * *", changeNight.plusSeconds(4 * 3600));

        assertThat(changeNight.atZone(CampaignSchedules.ZONE).getDayOfMonth()).isEqualTo(25);
        assertThat(changeNight.atZone(CampaignSchedules.ZONE).getHour()).isEqualTo(2);
        assertThat(winterNight.atZone(CampaignSchedules.ZONE).getDayOfMonth()).isEqualTo(26);
        assertThat(winterNight.atZone(CampaignSchedules.ZONE).getHour()).isEqualTo(2);
        assertThat(winterNight.atZone(CampaignSchedules.ZONE).getOffset().getTotalSeconds())
                .isEqualTo(3600);
    }
}
