package dev.leadlens.compliance.internal;

import dev.leadlens.shared.retention.RetentionTask;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Runs every {@link RetentionTask} of every module (docs/07 "Retention", S3-04) and writes one {@code RETENTION_RUN}
 * audit event with what each rule removed. Not transactional itself: each task commits on its own, so one failing
 * rule neither rolls back nor stops the others; the failure is logged and named in the audit event.
 */
@Service
class RetentionService {

    private static final Logger log = LoggerFactory.getLogger(RetentionService.class);

    private final List<RetentionTask> tasks;
    private final RetentionAudit audit;
    private final MeterRegistry meters;

    /** Spring injects every bean implementing the interface ≈ {@code IEnumerable<IRetentionTask>} in .NET. */
    RetentionService(List<RetentionTask> tasks, RetentionAudit audit, MeterRegistry meters) {
        this.tasks =
                tasks.stream().sorted(Comparator.comparing(RetentionTask::name)).toList();
        this.audit = audit;
        this.meters = meters;
    }

    Result run(Instant now) {
        Map<String, Integer> removed = new LinkedHashMap<>();
        List<String> failed = new ArrayList<>();
        for (RetentionTask task : tasks) {
            try {
                int rows = task.apply(now);
                removed.put(task.name(), rows);
                meters.counter("leadlens.retention.rows", "rule", task.name()).increment(rows);
                log.info("Retention {}: {} rows", task.name(), rows);
            } catch (RuntimeException e) {
                failed.add(task.name());
                meters.counter("leadlens.retention.failures", "rule", task.name())
                        .increment();
                log.error("Retention {} failed", task.name(), e);
            }
        }
        Result result = new Result(removed, failed);
        audit.record(result);
        return result;
    }

    /**
     * @param removed rows deleted or emptied per rule, by name
     * @param failed the rules that threw
     */
    record Result(Map<String, Integer> removed, List<String> failed) {}
}
