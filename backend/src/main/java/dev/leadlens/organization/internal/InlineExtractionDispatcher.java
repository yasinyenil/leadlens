package dev.leadlens.organization.internal;

import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Fallback for tests and for any deployment without a background job server: the extraction happens on the calling
 * thread, exactly as it did before S3-15. Correct, just slow.
 */
@Component
@ConditionalOnProperty(name = "jobrunr.background-job-server.enabled", havingValue = "false")
class InlineExtractionDispatcher implements ExtractionDispatcher {

    private final WebsiteExtractionJob job;

    InlineExtractionDispatcher(WebsiteExtractionJob job) {
        this.job = job;
    }

    @Override
    public void dispatch(UUID documentId, UUID campaignId) {
        job.extract(documentId, campaignId);
    }
}
