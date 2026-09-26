package dev.leadlens.extraction.internal.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import dev.leadlens.extraction.llm.LlmCall;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class JdbcLlmCallLogTest {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    /** The database is a mock that fails; the timer must see the call anyway, and logging must not throw. */
    private final JdbcLlmCallLog log =
            new JdbcLlmCallLog(mock(JdbcTemplate.class), mock(PlatformTransactionManager.class), meters);

    @Test
    void record_anyCall_timesItByPurposeModelAndOutcome() {
        log.record(LlmCall.of("EXTRACTION", "v1", "text"), "qwen3.5:2b", 1500, true, 10, 20, null);
        log.record(LlmCall.of("EXTRACTION", "v1", "text"), "qwen3.5:2b", 500, false, null, null, "[]");

        Timer success = meters.find("leadlens.llm.latency")
                .tags("purpose", "EXTRACTION", "model", "qwen3.5:2b", "outcome", "success")
                .timer();
        Timer failure =
                meters.find("leadlens.llm.latency").tag("outcome", "failure").timer();
        assertThat(success).isNotNull();
        assertThat(success.count()).isOne();
        assertThat(success.totalTime(TimeUnit.MILLISECONDS)).isEqualTo(1500);
        assertThat(failure).isNotNull();
        assertThat(failure.count()).isOne();
    }
}
