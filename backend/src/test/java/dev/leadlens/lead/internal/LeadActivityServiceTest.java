package dev.leadlens.lead.internal;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.leadlens.campaign.CampaignPlans;
import dev.leadlens.organization.OrganizationSearch;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LeadActivityServiceTest {

    private final LeadActivityRepository leads = mock(LeadActivityRepository.class);
    private final LeadActivityService service =
            new LeadActivityService(leads, mock(CampaignPlans.class), mock(OrganizationSearch.class));
    private final UUID leadId = UUID.randomUUID();

    @Test
    void changeStatus_differentStatus_logsTheTransition() {
        given("NEW");

        service.changeStatus(leadId, "qualified", "admin");

        verify(leads).setStatus(leadId, "QUALIFIED");
        verify(leads).add(leadId, "STATUS_CHANGE", "NEW → QUALIFIED", "admin");
    }

    @Test
    void changeStatus_sameStatus_changesNothing() {
        given("WON");

        service.changeStatus(leadId, "WON", "admin");

        verify(leads, never()).setStatus(any(), anyString());
        verify(leads, never()).add(any(), anyString(), any(), any());
    }

    @Test
    void changeStatus_unknownStatus_isRejectedWithTheValidOnes() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.changeStatus(leadId, "HOT", "admin"))
                .withMessageContaining("QUALIFIED");
    }

    @Test
    void addActivity_systemTypes_cannotBeTyped() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.addActivity(leadId, "EXPORT", "exported", "admin"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.addActivity(leadId, "STATUS_CHANGE", "NEW → WON", "admin"));
    }

    @Test
    void addActivity_tooLong_isRejected() {
        given("NEW");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.addActivity(leadId, "NOTE", "x".repeat(4001), "admin"))
                .withMessageContaining("4000");
    }

    private void given(String status) {
        when(leads.find(any(), anyBoolean()))
                .thenReturn(Optional.of(new LeadActivityRepository.LeadRef(
                        leadId, UUID.randomUUID(), UUID.randomUUID(), status, 0, "[]")));
    }
}
