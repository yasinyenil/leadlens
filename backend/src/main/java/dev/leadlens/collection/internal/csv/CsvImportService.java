package dev.leadlens.collection.internal.csv;

import dev.leadlens.campaign.CampaignPlans;
import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.RawDocumentStored;
import dev.leadlens.collection.internal.RawDocumentStore;
import dev.leadlens.collection.internal.SourceRunRepository;
import dev.leadlens.collection.spi.RawDocumentDraft;
import dev.leadlens.shared.Uuids;
import dev.leadlens.shared.api.ResourceNotFoundException;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.commons.csv.DuplicateHeaderMode;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The CSV import of docs/08 row 4 (S2-10): a list the operator legitimately has, e.g. a trade fair's exhibitors. Each
 * row with a company name becomes a {@code raw_document} (source CSV) and runs through the same pipeline as OSM:
 * entity resolution, website crawl, classification, scoring.
 *
 * <p>One transaction for the whole file: an import either happens or it does not, and a half-imported list would be
 * impossible to re-import cleanly. The rows are processed after the commit, by the listeners.
 *
 * <p>German spreadsheets are saved as Windows-1252 with semicolons more often than as UTF-8 with commas, so both are
 * detected rather than asked for.
 */
@Service
class CsvImportService {

    private static final Logger log = LoggerFactory.getLogger(CsvImportService.class);

    static final int MAX_ROWS = 50_000;
    /** Enough to see what went wrong without storing a report as long as the file. */
    static final int MAX_ERRORS = 20;

    private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");

    private final CampaignPlans campaigns;
    private final SourceRunRepository sourceRuns;
    private final RawDocumentStore documents;
    private final CsvImportRepository imports;
    private final ApplicationEventPublisher events;
    private final ObjectMapper json = new ObjectMapper();

    CsvImportService(
            CampaignPlans campaigns,
            SourceRunRepository sourceRuns,
            RawDocumentStore documents,
            CsvImportRepository imports,
            ApplicationEventPublisher events) {
        this.campaigns = campaigns;
        this.sourceRuns = sourceRuns;
        this.documents = documents;
        this.imports = imports;
        this.events = events;
    }

    /**
     * @param mapping LeadLens field (see {@link CsvFields}) to the CSV column that holds it; {@code name} is required
     * @param delimiter null to detect it from the header line
     * @throws IllegalArgumentException for a file or mapping that cannot be imported, with a message for the operator
     */
    @Transactional
    CsvImportRepository.CsvImport importCsv(
            UUID campaignId,
            String sourceLabel,
            String fileName,
            byte[] content,
            Map<String, String> mapping,
            @Nullable String delimiter,
            @Nullable String user) {
        if (campaigns.find(campaignId).isEmpty()) {
            throw new ResourceNotFoundException("No campaign " + campaignId);
        }
        if (sourceLabel == null || sourceLabel.isBlank()) {
            throw new IllegalArgumentException("Say where the list comes from (source label)");
        }
        Map<String, String> fields = validMapping(mapping);

        Decoded text = decode(content);
        char separator = delimiter == null || delimiter.isEmpty() ? detectDelimiter(text.text()) : delimiter.charAt(0);
        UUID importId = Uuids.v7();
        UUID sourceRunId = sourceRuns.start(campaignId, SourceType.CSV, null);

        int total = 0;
        int stored = 0;
        int unchanged = 0;
        int skipped = 0;
        List<String> errors = new ArrayList<>();
        try (CSVParser parser = format(separator).parse(new StringReader(text.text()))) {
            List<String> missing = fields.values().stream()
                    .filter(column -> !parser.getHeaderNames().contains(column))
                    .toList();
            if (!missing.isEmpty()) {
                throw new IllegalArgumentException("The file has no column " + String.join(", ", missing)
                        + ". Its columns are: " + String.join(", ", parser.getHeaderNames()));
            }
            for (CSVRecord record : parser) {
                total++;
                if (total > MAX_ROWS) {
                    throw new IllegalArgumentException("The file has more than " + MAX_ROWS + " rows; split it");
                }
                long row = record.getRecordNumber() + 1; // the header is row 1, as in a spreadsheet
                Optional<ObjectNode> values = values(record, fields);
                if (values.isEmpty()) {
                    skipped++;
                    if (errors.size() < MAX_ERRORS) {
                        errors.add("Row " + row + ": no company name");
                    }
                    continue;
                }
                ObjectNode document = values.get();
                document.put("sourceLabel", sourceLabel.trim());
                document.put("fileName", fileName);
                document.put("row", row);
                String externalId = externalId(sourceLabel, document);
                Optional<UUID> documentId = documents.store(
                        sourceRunId, RawDocumentDraft.json(SourceType.CSV, externalId, document.toString()));
                if (documentId.isPresent()) {
                    stored++;
                    events.publishEvent(
                            new RawDocumentStored(documentId.get(), campaignId, SourceType.CSV, externalId));
                } else {
                    unchanged++;
                }
            }
        } catch (IOException | java.io.UncheckedIOException malformed) {
            throw new IllegalArgumentException("The file is not a readable CSV: " + malformed.getMessage());
        }

        sourceRuns.finish(sourceRunId, "SUCCEEDED", total, stored, unchanged, null);
        CsvImportRepository.CsvImport result = new CsvImportRepository.CsvImport(
                importId,
                campaignId,
                fileName,
                sourceLabel.trim(),
                fields,
                String.valueOf(separator),
                text.encoding(),
                total,
                stored,
                unchanged,
                skipped,
                errors,
                java.time.Instant.now());
        imports.save(result, sourceRunId, user);
        log.info(
                "CSV import {} into campaign {}: {} rows, {} new, {} unchanged, {} skipped",
                importId,
                campaignId,
                total,
                stored,
                unchanged,
                skipped);
        return result;
    }

    private static Map<String, String> validMapping(Map<String, String> mapping) {
        Map<String, String> fields = new LinkedHashMap<>();
        mapping.forEach((field, column) -> {
            if (!CsvFields.ALL.contains(field)) {
                throw new IllegalArgumentException(
                        "Unknown field " + field + ". Fields are: " + String.join(", ", CsvFields.ALL));
            }
            if (column != null && !column.isBlank()) {
                fields.put(field, column);
            }
        });
        if (!fields.containsKey(CsvFields.NAME)) {
            throw new IllegalArgumentException("Map a column to the company name");
        }
        return fields;
    }

    /** The mapped values of one row, or empty when it has no company name. */
    private Optional<ObjectNode> values(CSVRecord record, Map<String, String> fields) {
        ObjectNode document = json.createObjectNode();
        fields.forEach((field, column) -> {
            String value = record.isMapped(column) && record.isSet(column)
                    ? record.get(column).trim()
                    : "";
            if (!value.isEmpty()) {
                document.put(field, value);
            }
        });
        return document.path(CsvFields.NAME).asString("").isBlank() ? Optional.empty() : Optional.of(document);
    }

    /**
     * Stable across uploads of the same list, so re-importing an unchanged row stores nothing: the label, the name and
     * the postal code identify a company within one list.
     */
    private static String externalId(String sourceLabel, ObjectNode document) {
        return (sourceLabel.trim() + "|" + document.path(CsvFields.NAME).asString() + "|"
                        + document.path("postalCode").asString(""))
                .toLowerCase(Locale.GERMAN);
    }

    private static CSVFormat format(char delimiter) {
        return CSVFormat.DEFAULT
                .builder()
                .setDelimiter(delimiter)
                .setHeader()
                .setSkipHeaderRecord(true)
                .setIgnoreEmptyLines(true)
                .setIgnoreSurroundingSpaces(true)
                .setAllowMissingColumnNames(true)
                .setDuplicateHeaderMode(DuplicateHeaderMode.ALLOW_ALL)
                .get();
    }

    /** The separator that occurs most often in the header line, outside quotes: {@code ;}, {@code ,} or a tab. */
    static char detectDelimiter(String text) {
        int end = text.indexOf('\n');
        String header = end < 0 ? text : text.substring(0, end);
        char best = ',';
        long bestCount = 0;
        for (char candidate : new char[] {';', ',', '\t'}) {
            long count = 0;
            boolean quoted = false;
            for (char c : header.toCharArray()) {
                if (c == '"') {
                    quoted = !quoted;
                } else if (c == candidate && !quoted) {
                    count++;
                }
            }
            if (count > bestCount) {
                best = candidate;
                bestCount = count;
            }
        }
        return best;
    }

    /** UTF-8 (with or without BOM) when the bytes are valid UTF-8, otherwise Windows-1252 as Excel writes it. */
    static Decoded decode(byte[] content) {
        int offset = content.length >= 3
                        && (content[0] & 0xFF) == 0xEF
                        && (content[1] & 0xFF) == 0xBB
                        && (content[2] & 0xFF) == 0xBF
                ? 3
                : 0;
        ByteBuffer bytes = ByteBuffer.wrap(content, offset, content.length - offset);
        try {
            String text = StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(bytes)
                    .toString();
            return new Decoded(text, "UTF-8");
        } catch (CharacterCodingException notUtf8) {
            return new Decoded(new String(content, offset, content.length - offset, WINDOWS_1252), "windows-1252");
        }
    }

    record Decoded(String text, String encoding) {}
}
