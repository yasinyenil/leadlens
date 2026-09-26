package dev.leadlens.extraction;

import dev.leadlens.extraction.llm.LlmGateway;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Embeds organizations and search queries with {@code nomic-embed-text} (docs/09 §6). Stateless: the caller passes the
 * facts and gets 768 floats back (ADR-0012).
 *
 * <p>nomic-embed-text is trained with task prefixes, and documents and queries must carry different ones or the
 * similarities come out skewed; that is why both ways in are here rather than at the call sites.
 */
@Component
public class OrganizationEmbedder {

    static final String DOCUMENT_PREFIX = "search_document: ";
    static final String QUERY_PREFIX = "search_query: ";

    private final LlmGateway llm;

    public OrganizationEmbedder(LlmGateway llm) {
        this.llm = llm;
    }

    /**
     * The text that represents an organization: name, description, category labels and up to five job titles. Also
     * what the caller hashes to decide whether the embedding is still current.
     */
    public static String text(
            String name, @Nullable String description, List<String> categories, List<String> jobTitles) {
        return Stream.of(
                        name,
                        description,
                        categories.isEmpty() ? null : "Kategorien: " + String.join(", ", categories),
                        jobTitles.isEmpty()
                                ? null
                                : "Stellen: " + jobTitles.stream().limit(5).collect(Collectors.joining("; ")))
                .filter(part -> part != null && !part.isBlank())
                .collect(Collectors.joining("\n"));
    }

    /** @throws dev.leadlens.extraction.llm.LlmException when the model is unreachable */
    public float[] document(String text) {
        return llm.embed(DOCUMENT_PREFIX + text);
    }

    /** @throws dev.leadlens.extraction.llm.LlmException when the model is unreachable */
    public float[] query(String query) {
        return llm.embed(QUERY_PREFIX + query.trim());
    }
}
