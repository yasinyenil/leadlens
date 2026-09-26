package dev.leadlens.extraction;

import dev.leadlens.extraction.llm.LlmCall;
import dev.leadlens.extraction.llm.LlmGateway;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Sorts one organization into the categories of a campaign and a WZ 2008 division (docs/09 §4, prompt
 * {@code classify@v1}).
 *
 * <p>The categories are passed in, never read: {@code extraction} does not know campaigns (ADR-0012). The answer is
 * checked like every model answer: a code outside the list or an unknown division is dropped and recorded, and a
 * category below {@link #MIN_CONFIDENCE} is not a category at all. An organization left with none is UNCLASSIFIED and
 * goes to the review queue.
 */
@Component
public class OrganizationClassifier {

    static final String PROMPT_VERSION = "classify@v1";
    public static final double MIN_CONFIDENCE = 0.5;
    static final int MAX_CATEGORIES = 2;

    private final LlmGateway llm;
    private final PromptLibrary prompts;
    private final WzDivisions wz;

    public OrganizationClassifier(LlmGateway llm, PromptLibrary prompts, WzDivisions wz) {
        this.llm = llm;
        this.prompts = prompts;
        this.wz = wz;
    }

    /**
     * @param options the campaign's categories; may be empty, in which case only the WZ division is asked for
     * @throws dev.leadlens.extraction.llm.LlmException when the model is unreachable
     */
    public Classification classify(Company company, List<CategoryOption> options) {
        LlmCall call = LlmCall.of("classify", PROMPT_VERSION, prompt(company, options));
        Answer answer = llm.structured(call, Answer.class);

        List<String> errors = new ArrayList<>();
        Map<String, CategoryOption> byCode = options.stream()
                .collect(Collectors.toMap(CategoryOption::code, o -> o, (a, b) -> a, LinkedHashMap::new));
        Map<String, Double> scores = new LinkedHashMap<>();
        for (Answer.Score score : answer.categories() == null ? List.<Answer.Score>of() : answer.categories()) {
            if (score == null
                    || score.code() == null
                    || !byCode.containsKey(score.code().trim())) {
                errors.add("categories: " + (score == null ? null : score.code()) + " is not one of the categories");
                continue;
            }
            double confidence = Math.max(0, Math.min(1, score.confidence()));
            scores.merge(score.code().trim(), confidence, Math::max);
        }
        List<CategoryScore> accepted = scores.entrySet().stream()
                .filter(entry -> entry.getValue() >= MIN_CONFIDENCE)
                .sorted(Map.Entry.<String, Double>comparingByValue(Comparator.reverseOrder()))
                .limit(MAX_CATEGORIES)
                .map(entry -> new CategoryScore(entry.getKey(), entry.getValue()))
                .toList();

        String wzCode = null;
        if (answer.wzCode() != null && !answer.wzCode().isBlank()) {
            wzCode = wz.find(answer.wzCode()).map(WzDivisions.Division::code).orElse(null);
            if (wzCode == null) {
                errors.add("wzCode: " + answer.wzCode() + " is not a WZ 2008 division");
            }
        }
        llm.recordValidationErrors(call, errors);
        return new Classification(accepted, wzCode);
    }

    private String prompt(Company company, List<CategoryOption> options) {
        StringBuilder about = new StringBuilder("Name: ").append(company.name());
        if (company.description() != null) {
            about.append("\nDescription: ").append(company.description());
        }
        if (!company.activities().isEmpty()) {
            about.append("\nSeen as: ").append(String.join("; ", company.activities()));
        }
        String categories = options.isEmpty()
                ? "(none: return an empty list)"
                : options.stream()
                        .map(option -> option.code() + ": " + option.label() + " - " + option.description())
                        .collect(Collectors.joining("\n"));
        String divisions = wz.all().stream()
                .map(division -> division.code() + " " + division.german())
                .collect(Collectors.joining("\n"));
        return prompts.render(
                PROMPT_VERSION, Map.of("company", about.toString(), "categories", categories, "wz", divisions));
    }

    /**
     * What the classifier gets to see.
     *
     * @param activities short facts about what the company does, e.g. OSM tags or the titles of its job postings
     */
    public record Company(String name, @Nullable String description, List<String> activities) {

        public Company {
            activities = List.copyOf(activities);
        }
    }

    /** One of the campaign's categories, as the model sees it. */
    public record CategoryOption(String code, String label, String description) {}

    /** A category the company belongs to, with the model's confidence (≥ {@link #MIN_CONFIDENCE}). */
    public record CategoryScore(String code, double confidence) {}

    /**
     * The checked result.
     *
     * @param categories at most two, best first; empty means UNCLASSIFIED
     * @param wzCode a known WZ 2008 division, or null
     */
    public record Classification(
            List<CategoryScore> categories, @Nullable String wzCode) {

        public boolean isUnclassified() {
            return categories.isEmpty();
        }
    }

    /** The shape the model answers in. */
    public record Answer(
            @Nullable List<Score> categories, @Nullable String wzCode) {

        public record Score(@Nullable String code, double confidence) {}
    }
}
