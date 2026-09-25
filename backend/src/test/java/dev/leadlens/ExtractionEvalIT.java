package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;

import dev.leadlens.collection.WebPageText;
import dev.leadlens.extraction.ExtractionResult;
import dev.leadlens.extraction.ImpressumExtractor;
import dev.leadlens.extraction.OrganizationCandidate;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * S1-08: measures what the extractor actually reads out of the twenty pages in {@code src/eval/golden}.
 *
 * <p>Tagged {@code eval} and run only by {@code ./gradlew extractionEval}, because it needs a real Ollama, which
 * never exists in CI (CLAUDE.md). It prints a field-accuracy table and fails below the target of docs/13.
 */
@Tag("eval")
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ExtractionEvalIT {

    private static final Path GOLDEN = Path.of("src/eval/golden");

    /** docs/13: name, address and register must be right in at least this share of the pages at v0.1. */
    private static final double TARGET = 0.85;

    private static final List<String> SCORED_FIELDS =
            List.of("legalName", "street", "postalCode", "city", "registerCourt", "registerNumber", "vatId");

    private static final List<String> SCORED_LISTS = List.of("managingDirectors", "phones", "emails");

    /** The fields docs/13 puts the 85 % target on. */
    private static final List<String> TARGET_FIELDS =
            List.of("legalName", "street", "postalCode", "city", "registerCourt", "registerNumber");

    @DynamicPropertySource
    static void realModel(DynamicPropertyRegistry registry) {
        // The eval exists to measure the model, so the fake profile of the test config is switched off here.
        registry.add("leadlens.llm.profile", () -> "small");
        registry.add("spring.ai.ollama.chat.model", () -> "qwen3.5:2b-q4_K_M");
        registry.add("spring.ai.ollama.embedding.model", () -> "nomic-embed-text");
    }

    private final ImpressumExtractor extractor;

    ExtractionEvalIT(ImpressumExtractor extractor) {
        this.extractor = extractor;
    }

    @Test
    void extract_goldenSet_meetsTheAccuracyTarget() {
        JsonNode expected = new ObjectMapper().readTree(read(GOLDEN.resolve("expected.json")));
        Map<String, int[]> hitsAndTotals = new LinkedHashMap<>();
        List<String> misses = new ArrayList<>();

        expected.propertyNames().forEach(file -> {
            String html = read(GOLDEN.resolve(file));
            String cleanText = WebPageText.of(html, "https://eval.invalid/impressum");
            Optional<ExtractionResult> result =
                    extractor.extract(UUID.randomUUID(), "https://eval.invalid/impressum", cleanText);
            OrganizationCandidate candidate =
                    result.map(ExtractionResult::candidate).orElse(null);
            JsonNode want = expected.get(file);

            for (String field : SCORED_FIELDS) {
                score(hitsAndTotals, misses, file, field, matches(want.get(field), actual(candidate, field)));
            }
            for (String field : SCORED_LISTS) {
                score(hitsAndTotals, misses, file, field, covers(want.get(field), actualList(candidate, field)));
            }
        });

        print(hitsAndTotals, misses);
        double targetAccuracy = accuracy(hitsAndTotals, TARGET_FIELDS);
        assertThat(targetAccuracy).as("accuracy on %s", TARGET_FIELDS).isGreaterThanOrEqualTo(TARGET);
    }

    // --- scoring -----------------------------------------------------------------

    private static void score(Map<String, int[]> table, List<String> misses, String file, String field, boolean hit) {
        int[] counter = table.computeIfAbsent(field, key -> new int[2]);
        counter[1]++;
        if (hit) {
            counter[0]++;
        } else {
            misses.add(file + " " + field);
        }
    }

    private static double accuracy(Map<String, int[]> table, List<String> fields) {
        int hits = 0;
        int total = 0;
        for (String field : fields) {
            int[] counter = table.getOrDefault(field, new int[2]);
            hits += counter[0];
            total += counter[1];
        }
        return total == 0 ? 0 : (double) hits / total;
    }

    /** Scalar fields: equal after lowercasing and collapsing whitespace. */
    private static boolean matches(JsonNode want, @Nullable String got) {
        if (want == null || want.isNull()) {
            return got == null;
        }
        return got != null && normalise(want.stringValue()).equals(normalise(got));
    }

    /** List fields: recall. Everything expected has to be there; extras are not counted as errors. */
    private static boolean covers(JsonNode want, List<String> got) {
        if (want == null || want.isNull()) {
            return true;
        }
        List<String> normalised = got.stream().map(ExtractionEvalIT::normalise).toList();
        for (JsonNode value : want) {
            if (!normalised.contains(normalise(value.stringValue()))) {
                return false;
            }
        }
        return true;
    }

    private static String normalise(String value) {
        return value.toLowerCase(Locale.GERMAN).replaceAll("\s+", " ").trim();
    }

    private static @Nullable String actual(@Nullable OrganizationCandidate candidate, String field) {
        if (candidate == null) {
            return null;
        }
        OrganizationCandidate.Address address = candidate.address();
        return switch (field) {
            case "legalName" -> candidate.name();
            case "legalForm" -> candidate.legalForm();
            case "street" -> address == null ? null : address.street();
            case "postalCode" -> address == null ? null : address.postalCode();
            case "city" -> address == null ? null : address.city();
            case "registerCourt" -> candidate.registerCourt();
            case "registerNumber" -> candidate.registerNumber();
            case "vatId" -> candidate.vatId();
            default -> throw new IllegalArgumentException("Unknown field " + field);
        };
    }

    private static List<String> actualList(@Nullable OrganizationCandidate candidate, String field) {
        if (candidate == null) {
            return List.of();
        }
        return switch (field) {
            case "managingDirectors" ->
                candidate.people().stream()
                        .map(OrganizationCandidate.Person::fullName)
                        .toList();
            case "phones" -> candidate.phones();
            case "emails" -> candidate.emails();
            default -> throw new IllegalArgumentException("Unknown field " + field);
        };
    }

    // --- report ------------------------------------------------------------------

    private static void print(Map<String, int[]> table, List<String> misses) {
        StringBuilder report = new StringBuilder("\n  field              hits  of   accuracy\n");
        report.append("  ---------------------------------------\n");
        table.forEach((field, counter) -> report.append(String.format(
                Locale.ROOT, "  %-18s %3d  %3d   %5.1f %%%n", field, counter[0], counter[1], percent(counter))));
        report.append(String.format(
                Locale.ROOT, "%n  target fields %s: %.1f %%%n", TARGET_FIELDS, 100 * accuracy(table, TARGET_FIELDS)));
        if (!misses.isEmpty()) {
            report.append("\n  misses:\n");
            misses.forEach(miss -> report.append("    ").append(miss).append('\n'));
        }
        System.out.println(report);
    }

    private static double percent(int[] counter) {
        return counter[1] == 0 ? 0 : 100.0 * counter[0] / counter[1];
    }

    private static String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Missing eval file " + path.toAbsolutePath(), e);
        }
    }
}
