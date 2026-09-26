package dev.leadlens.compliance.internal;

import dev.leadlens.compliance.SuppressionKind;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** docs/10: {@code /compliance/suppressions} (S3-03). */
@RestController
class SuppressionController {

    private final SuppressionService suppressions;

    SuppressionController(SuppressionService suppressions) {
        this.suppressions = suppressions;
    }

    @GetMapping("/api/v1/compliance/suppressions")
    @Operation(operationId = "listSuppressions", summary = "The suppression list, newest first; values masked.")
    List<SuppressionView> list() {
        return suppressions.list().stream().map(SuppressionView::of).toList();
    }

    @PostMapping("/api/v1/compliance/suppressions")
    @Operation(
            operationId = "addSuppression",
            summary = "Puts a value on the suppression list.",
            description = "DOMAIN and ORG_REGISTER (\"court|number\") keep a whole company out; EMAIL, PHONE and "
                    + "PERSON_NAME_ORG (a name, with organizationId) keep one value out. From then on it is not "
                    + "collected, and it is left out of every export. Only a hash and a masked hint are stored. 409 when "
                    + "the value is already on the list.")
    ResponseEntity<SuppressionView> add(@Valid @RequestBody NewSuppression request, Principal principal) {
        SuppressionService.Entry entry = suppressions.add(
                request.kind(),
                request.value(),
                request.organizationId(),
                request.reason(),
                principal == null ? null : principal.getName());
        return ResponseEntity.created(URI.create("/api/v1/compliance/suppressions/" + entry.id()))
                .body(SuppressionView.of(entry));
    }

    @DeleteMapping("/api/v1/compliance/suppressions/{id}")
    @Operation(operationId = "removeSuppression", summary = "Takes an entry off the suppression list.")
    ResponseEntity<Void> remove(@PathVariable UUID id, Principal principal) {
        suppressions.remove(id, principal == null ? null : principal.getName());
        return ResponseEntity.noContent().build();
    }

    @Schema(name = "NewSuppression")
    record NewSuppression(
            @NotNull SuppressionKind kind,
            @NotBlank @Size(max = 500) String value,
            @Nullable UUID organizationId,
            @NotBlank @Size(max = 500) String reason) {}

    @Schema(name = "Suppression")
    record SuppressionView(
            UUID id,
            SuppressionKind kind,
            String hint,
            String reason,
            @Nullable String createdBy,
            java.time.Instant createdAt) {

        static SuppressionView of(SuppressionService.Entry e) {
            return new SuppressionView(e.id(), e.kind(), e.hint(), e.reason(), e.createdBy(), e.createdAt());
        }
    }
}
