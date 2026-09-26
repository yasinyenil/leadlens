package dev.leadlens.compliance.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.leadlens.compliance.SuppressionKind;
import dev.leadlens.shared.subject.PersonalDataHolder;
import dev.leadlens.shared.subject.SubjectQuery;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

class SubjectRequestServiceTest {

    private static final UUID RHEINLAGER = UUID.fromString("0199a000-0000-7000-8000-000000000001");
    private static final UUID KUEHLHAUS = UUID.fromString("0199a000-0000-7000-8000-000000000002");

    private final SuppressionService suppressions = mock(SuppressionService.class);
    private final JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
    private final List<String> calls = new ArrayList<>();

    @Test
    void delete_nameWithoutCompanyOrEmail_isRefusedBeforeAnythingIsErased() {
        SubjectRequestService service = service(holder("person", Set.of()));

        assertThatThrownBy(() -> service.delete(new SubjectQuery("Max Muster", null, null), "admin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("organizationId");
        assertThat(calls).isEmpty();
    }

    @Test
    void export_invalidEmailOrShortName_isRefused() {
        SubjectRequestService service = service(holder("person", Set.of()));

        assertThatThrownBy(() -> service.export(new SubjectQuery("Max Muster", null, "max@"), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.export(new SubjectQuery(" M ", null, null), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void delete_byEmail_runsHoldersInOrderAndSuppressesEveryCompanyAndTheAddress() {
        when(suppressions.addIfAbsent(any(), any(), any(), any(), any())).thenReturn(Optional.empty());
        SubjectRequestService service =
                service(holder("leadActivity", Set.of(KUEHLHAUS)), holder("person", Set.of(RHEINLAGER)));

        SubjectRequestService.Deletion deletion =
                service.delete(new SubjectQuery("Max Muster", null, "Max.Muster@Rheinlager.example"), "admin");

        assertThat(calls).containsExactly("erase leadActivity", "erase person");
        assertThat(deletion.deleted()).containsExactly(Map.entry("leadActivity", 1), Map.entry("person", 1));
        verify(suppressions)
                .addIfAbsent(eq(SuppressionKind.PERSON_NAME_ORG), eq("Max Muster"), eq(KUEHLHAUS), any(), eq("admin"));
        verify(suppressions)
                .addIfAbsent(eq(SuppressionKind.PERSON_NAME_ORG), eq("Max Muster"), eq(RHEINLAGER), any(), eq("admin"));
        verify(suppressions)
                .addIfAbsent(eq(SuppressionKind.EMAIL), eq("max.muster@rheinlager.example"), eq(null), any(), any());
    }

    @Test
    void export_collectsEveryHolderWithoutErasing() {
        SubjectRequestService service = service(holder("rawDocument", Set.of()), holder("person", Set.of()));

        SubjectRequestService.Export export = service.export(new SubjectQuery("Max Muster", RHEINLAGER, null), null);

        assertThat(export.holdings()).containsOnlyKeys("rawDocument", "person");
        assertThat(calls).containsExactly("find rawDocument", "find person");
        verify(suppressions, never()).addIfAbsent(any(), any(), any(), any(), any());
    }

    private SubjectRequestService service(PersonalDataHolder... holders) {
        return new SubjectRequestService(List.of(holders), suppressions, jdbc);
    }

    private PersonalDataHolder holder(String name, Set<UUID> organizations) {
        return new PersonalDataHolder() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public List<Map<String, Object>> find(SubjectQuery subject) {
                calls.add("find " + name);
                return List.of(Map.of("kind", name));
            }

            @Override
            public Erasure erase(SubjectQuery subject) {
                calls.add("erase " + name);
                return new Erasure(1, organizations);
            }
        };
    }
}
