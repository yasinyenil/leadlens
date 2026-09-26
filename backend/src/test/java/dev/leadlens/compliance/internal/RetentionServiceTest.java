package dev.leadlens.compliance.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import dev.leadlens.shared.retention.RetentionTask;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class RetentionServiceTest {

    private static final Instant NOW = Instant.parse("2026-09-27T01:30:00Z");

    private final RetentionAudit audit = mock(RetentionAudit.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @Test
    void run_allTasksSucceed_countsEveryRuleAndAuditsOnce() {
        List<Instant> seen = new ArrayList<>();
        RetentionService service =
                new RetentionService(List.of(task("person", 2, seen), task("llm_call", 40, seen)), audit, meters);

        RetentionService.Result result = service.run(NOW);

        assertThat(result.removed()).containsExactly(Map.entry("llm_call", 40), Map.entry("person", 2));
        assertThat(result.failed()).isEmpty();
        assertThat(seen).containsOnly(NOW);
        assertThat(meters.counter("leadlens.retention.rows", "rule", "llm_call").count())
                .isEqualTo(40);
        verify(audit).record(result);
    }

    @Test
    void run_oneTaskThrows_runsTheOthersAndNamesTheFailure() {
        RetentionTask broken = new RetentionTask() {
            @Override
            public String name() {
                return "raw_document.content";
            }

            @Override
            public int apply(Instant now) {
                throw new IllegalStateException("database gone");
            }
        };
        RetentionService service =
                new RetentionService(List.of(broken, task("signal.JOB_POSTING", 3, new ArrayList<>())), audit, meters);

        RetentionService.Result result = service.run(NOW);

        assertThat(result.removed()).containsExactly(Map.entry("signal.JOB_POSTING", 3));
        assertThat(result.failed()).containsExactly("raw_document.content");
        assertThat(meters.counter("leadlens.retention.failures", "rule", "raw_document.content")
                        .count())
                .isEqualTo(1);
        ArgumentCaptor<RetentionService.Result> audited = ArgumentCaptor.forClass(RetentionService.Result.class);
        verify(audit).record(audited.capture());
        assertThat(audited.getValue().failed()).containsExactly("raw_document.content");
    }

    @Test
    void run_noTasks_stillAuditsTheRun() {
        new RetentionService(List.of(), audit, meters).run(NOW);

        verify(audit).record(any());
    }

    private static RetentionTask task(String name, int rows, List<Instant> seen) {
        return new RetentionTask() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public int apply(Instant now) {
                seen.add(now);
                return rows;
            }
        };
    }
}
