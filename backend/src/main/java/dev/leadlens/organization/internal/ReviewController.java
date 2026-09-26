package dev.leadlens.organization.internal;

import dev.leadlens.organization.internal.OrganizationDtos.AssignCategories;
import dev.leadlens.organization.internal.OrganizationDtos.MergeCandidateView;
import dev.leadlens.organization.internal.OrganizationDtos.MergeResult;
import dev.leadlens.organization.internal.OrganizationDtos.UnclassifiedView;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The review queues of docs/10: organizations the model could not place (S2-03), and pairs that might be one company
 * (S2-05). A person decides both.
 */
@RestController
class ReviewController {

    /** A queue longer than this is a taxonomy that does not fit the campaign, not a list to work through. */
    private static final int QUEUE_LIMIT = 200;

    private final ClassificationRepository classifications;
    private final ClassificationService service;
    private final MergeCandidates mergeCandidates;
    private final MergeService merges;
    private final MergeCandidateSides sides;

    ReviewController(
            ClassificationRepository classifications,
            ClassificationService service,
            MergeCandidates mergeCandidates,
            MergeService merges,
            MergeCandidateSides sides) {
        this.classifications = classifications;
        this.service = service;
        this.mergeCandidates = mergeCandidates;
        this.merges = merges;
        this.sides = sides;
    }

    @GetMapping("/api/v1/review/merge-candidates")
    @Operation(
            operationId = "listMergeCandidates",
            summary = "Pairs that might be the same company, oldest first, with both sides and the reason.")
    List<MergeCandidateView> mergeCandidates() {
        return mergeCandidates.pending(QUEUE_LIMIT).stream().map(sides::view).toList();
    }

    @PostMapping("/api/v1/review/merge-candidates/{id}:merge")
    @Operation(
            operationId = "mergeCandidate",
            summary = "Merges the pair into the older organization; the other keeps pointing at it.")
    MergeResult merge(@PathVariable UUID id) {
        return new MergeResult(merges.mergeCandidate(id));
    }

    @PostMapping("/api/v1/review/merge-candidates/{id}:reject")
    @Operation(operationId = "rejectCandidate", summary = "Keeps the pair apart; it is never proposed again.")
    ResponseEntity<Void> reject(@PathVariable UUID id) {
        merges.reject(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/v1/review/unclassified")
    @Operation(
            operationId = "listUnclassified",
            summary = "Organizations of a campaign that fit none of its categories, newest first.")
    List<UnclassifiedView> unclassified(@RequestParam UUID campaignId) {
        return classifications.unclassified(campaignId, QUEUE_LIMIT).stream()
                .map(row -> new UnclassifiedView(
                        row.organizationId(), row.name(), row.description(), row.city(), row.classifiedAt()))
                .toList();
    }

    @PutMapping("/api/v1/organizations/{id}/categories")
    @Operation(
            operationId = "assignCategories",
            summary = "Puts an organization into categories of a campaign by hand.",
            description = "Stored as a manual decision, which later classifications never overwrite.")
    ResponseEntity<Void> assign(@PathVariable UUID id, @Valid @RequestBody AssignCategories request) {
        service.assign(id, request.campaignId(), request.codes());
        return ResponseEntity.noContent().build();
    }
}
