package dev.leadlens.extraction.internal.llm;

import dev.leadlens.extraction.llm.LlmCall;
import dev.leadlens.shared.Uuids;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.OptionalDouble;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * JdbcTemplate ≈ Dapper. The table is append-only, so there is no JPA entity for it.
 *
 * <p>Logging must never break a pipeline run: a failure here is warned about, not rethrown.
 *
 * <p>Every write runs in its own transaction (REQUIRES_NEW ≈ {@code TransactionScopeOption.RequiresNew}). Otherwise a
 * failed insert would poison the caller's transaction even though it is caught here, a read-only caller such as the
 * leads search (which embeds the query, S2-04) could not log at all, and a pipeline step that rolls back would take
 * the record of its LLM calls with it: exactly the calls worth seeing.
 */
@Component
class JdbcLlmCallLog implements LlmCallLog {

    private static final Logger log = LoggerFactory.getLogger(JdbcLlmCallLog.class);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate ownTransaction;
    private final MeterRegistry meters;

    JdbcLlmCallLog(JdbcTemplate jdbc, PlatformTransactionManager transactions, MeterRegistry meters) {
        this.jdbc = jdbc;
        this.meters = meters;
        this.ownTransaction = new TransactionTemplate(transactions);
        this.ownTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public void record(
            LlmCall call,
            String model,
            long latencyMs,
            boolean success,
            @Nullable Integer inputTokens,
            @Nullable Integer outputTokens,
            @Nullable String validationErrors) {
        // leadlens_llm_latency_seconds (S3-06): every call passes here, so the timer sees what llm_call stores
        meters.timer(
                        "leadlens.llm.latency",
                        "purpose",
                        call.purpose(),
                        "model",
                        model,
                        "outcome",
                        success ? "success" : "failure")
                .record(Duration.ofMillis(latencyMs));
        try {
            ownTransaction.executeWithoutResult(status -> jdbc.update(
                    """
                    insert into llm_call (id, purpose, model, prompt_version, input_tokens, output_tokens,
                                          latency_ms, success, validation_errors, raw_document_id)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?)
                    """,
                    Uuids.v7(),
                    call.purpose(),
                    model,
                    call.promptVersion(),
                    inputTokens,
                    outputTokens,
                    latencyMs,
                    success,
                    validationErrors,
                    call.rawDocumentId()));
        } catch (RuntimeException e) {
            // no prompt or document text here: it may contain personal data (CLAUDE.md)
            log.warn("Could not log LLM call purpose={} model={}", call.purpose(), model, e);
        }
    }

    @Override
    public OptionalDouble averageLatencyMsLast24h() {
        Double average = jdbc.queryForObject(
                "select avg(latency_ms) from llm_call where success and created_at > now() - interval '24 hours'",
                Double.class);
        return average == null ? OptionalDouble.empty() : OptionalDouble.of(average);
    }

    @Override
    public long countLast24h() {
        Long count = jdbc.queryForObject(
                "select count(*) from llm_call where created_at > now() - interval '24 hours'", Long.class);
        return count == null ? 0L : count;
    }

    @Override
    public void attachValidationErrors(LlmCall call, String validationErrors) {
        try {
            ownTransaction.executeWithoutResult(
                    status -> jdbc.update("""
                    update llm_call set validation_errors = ?::jsonb
                     where id = (select id from llm_call
                                  where purpose = ? and raw_document_id is not distinct from ?
                                  order by created_at desc limit 1)
                    """, validationErrors, call.purpose(), call.rawDocumentId()));
        } catch (RuntimeException e) {
            log.warn("Could not attach validation errors for purpose={}", call.purpose(), e);
        }
    }
}
