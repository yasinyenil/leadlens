package dev.leadlens.collection.internal.csv;

import dev.leadlens.shared.api.ResourceNotFoundException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import java.io.IOException;
import java.net.URI;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** CSV import endpoints of docs/10 (S2-10). */
@RestController
class CsvImportController {

    private final CsvImportService service;
    private final CsvImportRepository imports;
    private final ObjectMapper json = new ObjectMapper();

    CsvImportController(CsvImportService service, CsvImportRepository imports) {
        this.service = service;
        this.imports = imports;
    }

    @PostMapping(value = "/api/v1/imports/csv", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(
            operationId = "importCsv",
            summary = "Imports a CSV list into a campaign.",
            description = "Up to 10 MB. UTF-8 or Windows-1252, separator ; , or tab (detected unless given). "
                    + "`mapping` is a JSON object from LeadLens field (name, website, street, postalCode, city, phone, "
                    + "email, description) to CSV column; name is required. Rows without a name are skipped; rows "
                    + "identical to an earlier import of the same list are not processed again.")
    ResponseEntity<CsvImportView> importCsv(
            @RequestPart("file") MultipartFile file,
            @RequestParam UUID campaignId,
            @RequestParam String sourceLabel,
            @RequestParam String mapping,
            @RequestParam(required = false) @Nullable String delimiter,
            Principal principal)
            throws IOException {
        if (file.isEmpty()) {
            throw new IllegalArgumentException("The file is empty");
        }
        Map<String, String> fields;
        try {
            fields = json.readValue(mapping, new TypeReference<Map<String, String>>() {});
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException("mapping must be a JSON object of field to column");
        }
        CsvImportRepository.CsvImport result = service.importCsv(
                campaignId,
                sourceLabel,
                file.getOriginalFilename() == null ? "upload.csv" : file.getOriginalFilename(),
                file.getBytes(),
                fields,
                delimiter,
                principal == null ? null : principal.getName());
        return ResponseEntity.created(URI.create("/api/v1/imports/" + result.id()))
                .body(CsvImportView.of(result));
    }

    @GetMapping("/api/v1/imports/{id}")
    @Operation(operationId = "getImport", summary = "One CSV import and what became of its rows.")
    CsvImportView get(@PathVariable UUID id) {
        return imports.find(id)
                .map(CsvImportView::of)
                .orElseThrow(() -> new ResourceNotFoundException("No import " + id));
    }

    @GetMapping("/api/v1/campaigns/{campaignId}/imports")
    @Operation(operationId = "listImports", summary = "The latest CSV imports of a campaign, newest first.")
    List<CsvImportView> list(@PathVariable UUID campaignId) {
        return imports.ofCampaign(campaignId, 20).stream()
                .map(CsvImportView::of)
                .toList();
    }

    /** @param rowsUnchanged identical to a row of an earlier import of the same list; not processed again */
    @Schema(name = "CsvImport")
    record CsvImportView(
            UUID id,
            UUID campaignId,
            String fileName,
            String sourceLabel,
            Map<String, String> mapping,
            String delimiter,
            String encoding,
            int rowsTotal,
            int rowsStored,
            int rowsUnchanged,
            int rowsSkipped,
            List<String> errors,
            java.time.Instant createdAt) {

        static CsvImportView of(CsvImportRepository.CsvImport i) {
            return new CsvImportView(
                    i.id(),
                    i.campaignId(),
                    i.fileName(),
                    i.sourceLabel(),
                    i.mapping(),
                    i.delimiter(),
                    i.encoding(),
                    i.rowsTotal(),
                    i.rowsStored(),
                    i.rowsUnchanged(),
                    i.rowsSkipped(),
                    i.errors(),
                    i.createdAt());
        }
    }
}
