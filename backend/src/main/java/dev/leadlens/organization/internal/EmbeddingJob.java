package dev.leadlens.organization.internal;

import org.jobrunr.jobs.annotations.Job;
import org.springframework.stereotype.Component;

/**
 * The EmbeddingJob of docs/02: works off the organizations whose embedding is stale. Public because JobRunr calls it
 * by reflection from its own threads. ≈ a Hangfire recurring job.
 */
@Component
public class EmbeddingJob {

    /** Enough to keep up with a run, small enough that one job does not occupy the GPU for an hour. */
    static final int BATCH_SIZE = 200;

    private final EmbeddingService embeddings;

    EmbeddingJob(EmbeddingService embeddings) {
        this.embeddings = embeddings;
    }

    @Job(name = "Embed stale organizations")
    public void run() {
        embeddings.embedStale(BATCH_SIZE);
    }
}
