package dev.leadlens.shared.retention;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code leadlens.retention.*}: how long each kind of data is kept (docs/07 "Retention", S3-04).
 *
 * @param rawContent the fetched payload of a {@code raw_document}; hash and metadata stay
 * @param persons a person not confirmed by any source for this long, and whose company had no lead activity in the
 *     same time, is deleted with their contact points
 * @param jobPostings {@code JOB_POSTING} signals (about 18 months)
 * @param llmCalls the {@code llm_call} log
 */
@ConfigurationProperties("leadlens.retention")
public record RetentionProperties(
        @DefaultValue("90d") Duration rawContent,
        @DefaultValue("365d") Duration persons,
        @DefaultValue("548d") Duration jobPostings,
        @DefaultValue("180d") Duration llmCalls) {}
