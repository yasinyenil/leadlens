package dev.leadlens.organization.internal;

import dev.leadlens.campaign.CampaignTaxonomies;
import dev.leadlens.extraction.OrganizationEmbedder;
import dev.leadlens.extraction.llm.LlmException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Keeps organization embeddings current (docs/09 §6). Runs from the EmbeddingJob, never inline with a sighting: the
 * embedding model and the chat model share a small GPU, and batching the embeddings after the extraction work avoids
 * swapping models for every company (docs/02, EmbeddingJob).
 */
@Service
class EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingService.class);
    private static final int JOB_TITLES = 5;

    private final EmbeddingRepository embeddings;
    private final OrganizationEmbedder embedder;
    private final CampaignTaxonomies taxonomies;
    private final TransactionTemplate transactions;
    private final MergeCandidates mergeCandidates;

    EmbeddingService(
            EmbeddingRepository embeddings,
            OrganizationEmbedder embedder,
            CampaignTaxonomies taxonomies,
            TransactionTemplate transactions,
            MergeCandidates mergeCandidates) {
        this.embeddings = embeddings;
        this.embedder = embedder;
        this.taxonomies = taxonomies;
        this.transactions = transactions;
        this.mergeCandidates = mergeCandidates;
    }

    /**
     * Embeds up to {@code batchSize} stale organizations, one transaction each, so a model that goes away halfway
     * keeps what was already done.
     *
     * @return how many were embedded or confirmed current
     */
    int embedStale(int batchSize) {
        int done = 0;
        for (UUID organizationId : embeddings.stale(batchSize)) {
            try {
                if (Boolean.TRUE.equals(transactions.execute(status -> embed(organizationId)))) {
                    done++;
                }
            } catch (LlmException unreachable) {
                // The rest stay stale and the next run picks them up; no point in failing 199 more calls.
                log.warn("Embedding stopped after {} organizations: {}", done, unreachable.getMessage());
                break;
            }
        }
        if (done > 0) {
            log.info("Embedded {} organizations", done);
        }
        return done;
    }

    private boolean embed(UUID organizationId) {
        Optional<EmbeddingRepository.Source> found = embeddings.source(organizationId);
        if (found.isEmpty()) {
            return false;
        }
        EmbeddingRepository.Source source = found.get();
        List<String> categories = taxonomies.byIds(embeddings.categoryIds(organizationId)).stream()
                .map(CampaignTaxonomies.Category::label)
                .distinct()
                .sorted()
                .toList();
        String text = OrganizationEmbedder.text(
                source.name(),
                source.description(),
                categories,
                embeddings.recentJobTitles(organizationId, JOB_TITLES));
        String hash = sha256(text);
        if (Objects.equals(hash, source.embeddingHash())) {
            embeddings.save(organizationId, null, hash); // a sighting that changed nothing the vector is made of
        } else {
            embeddings.save(organizationId, embedder.document(text), hash);
            // Rule 5, second half (S2-05): a nearly identical text is worth a look by a person.
            embeddings.similarTo(organizationId, 1).stream()
                    .filter(nearest -> nearest.similarity() >= MergeCandidates.EMBEDDING_MIN_SIMILARITY)
                    .forEach(nearest -> mergeCandidates.proposeByEmbedding(
                            organizationId, nearest.organizationId(), nearest.similarity()));
        }
        return true;
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is part of every JDK", e);
        }
    }
}
