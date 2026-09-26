package dev.leadlens.compliance.internal;

import dev.leadlens.shared.subject.SubjectQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** docs/10: {@code POST /compliance/subject-requests} (S3-05). */
@RestController
class SubjectRequestController {

    private final SubjectRequestService requests;

    SubjectRequestController(SubjectRequestService requests) {
        this.requests = requests;
    }

    @PostMapping("/api/v1/compliance/subject-requests")
    @Operation(
            operationId = "handleSubjectRequest",
            summary = "Answers a data subject's request: EXPORT (access) or DELETE (erasure / objection).",
            description = "EXPORT returns everything stored about the person, per module, with the sources. DELETE "
                    + "removes it (lead notes are redacted, stored pages emptied) and puts the name at each company "
                    + "and the email address on the suppression list. DELETE needs organizationId or email, because "
                    + "the same name at another company is someone else. The audit log records counts, never the name.")
    SubjectRequestResult handle(@Valid @RequestBody SubjectRequest request, Principal principal) {
        String user = principal == null ? null : principal.getName();
        SubjectQuery subject = new SubjectQuery(request.name(), request.organizationId(), request.email());
        return switch (request.type()) {
            case EXPORT -> {
                SubjectRequestService.Export export = requests.export(subject, user);
                yield new SubjectRequestResult(RequestType.EXPORT, export.generatedAt(), export.holdings(), null, null);
            }
            case DELETE -> {
                SubjectRequestService.Deletion deletion = requests.delete(subject, user);
                yield new SubjectRequestResult(
                        RequestType.DELETE, Instant.now(), null, deletion.deleted(), deletion.suppressed());
            }
        };
    }

    enum RequestType {
        EXPORT,
        DELETE
    }

    @Schema(name = "SubjectRequest")
    record SubjectRequest(
            @NotNull RequestType type,
            @NotBlank @Size(max = 200) String name,
            @Nullable UUID organizationId,
            @Nullable @Email @Size(max = 320) String email) {}

    /**
     * @param holdings EXPORT: per module ({@code person}, {@code leadActivity}, {@code rawDocument}) its records
     * @param deleted DELETE: rows deleted or redacted per module
     * @param suppressed DELETE: masked hints of the suppression entries added
     */
    @Schema(name = "SubjectRequestResult")
    record SubjectRequestResult(
            RequestType type,
            Instant processedAt,
            @Nullable Map<String, List<Map<String, Object>>> holdings,
            @Nullable Map<String, Integer> deleted,
            @Nullable List<String> suppressed) {}
}
