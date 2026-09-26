package dev.leadlens.lead.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Wire format of the leads list (docs/10). */
final class LeadDtos {

    private LeadDtos() {}

    /**
     * One row of the leads table (docs/11).
     *
     * @param score 0 until the scoring of S2-06 exists; the UI shows it as "not scored yet"
     * @param category the best of the campaign's categories (S2-03); null when unclassified or not classified yet
     */
    @Schema(name = "LeadListItem")
    record LeadListItem(
            UUID id,
            UUID organizationId,
            String name,
            @Nullable String legalForm,
            @Nullable String city,
            @Nullable String postalCode,
            @Nullable String website,
            @Nullable String category,
            boolean hasRegisterEntry,
            int score,
            String status,
            Instant firstSeenAt) {}
}
