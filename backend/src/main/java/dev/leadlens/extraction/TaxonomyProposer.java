package dev.leadlens.extraction;

import dev.leadlens.extraction.llm.LlmCall;
import dev.leadlens.extraction.llm.LlmGateway;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Proposes the categories of a campaign (docs/09 §4, prompt {@code propose-taxonomy@v1}). The operator edits and saves
 * them; nothing here is stored. Stateless like the rest of {@code extraction} (ADR-0012).
 */
@Component
public class TaxonomyProposer {

    static final String PROMPT_VERSION = "propose-taxonomy@v1";
    static final int MAX_CATEGORIES = 10;

    /** Reserved for companies that fit no category (docs/09 §4); the model may not claim it for a real one. */
    public static final String UNCLASSIFIED = "UNCLASSIFIED";

    private final LlmGateway llm;
    private final PromptLibrary prompts;

    public TaxonomyProposer(LlmGateway llm, PromptLibrary prompts) {
        this.llm = llm;
        this.prompts = prompts;
    }

    /**
     * @param campaign the campaign's name and description, as the operator wrote them
     * @throws dev.leadlens.extraction.llm.LlmException when the model is unreachable
     */
    public List<ProposedCategory> propose(String campaign, List<String> seeds) {
        String prompt =
                prompts.render(PROMPT_VERSION, Map.of("campaign", campaign.trim(), "seeds", String.join("\n", seeds)));
        LlmCall call = LlmCall.of("propose-taxonomy", PROMPT_VERSION, prompt);
        ProposedTaxonomy answer = llm.structured(call, ProposedTaxonomy.class);

        List<String> errors = new ArrayList<>();
        List<ProposedCategory> categories = new ArrayList<>();
        Set<String> codes = new LinkedHashSet<>();
        for (ProposedCategory proposed :
                answer.categories() == null ? List.<ProposedCategory>of() : answer.categories()) {
            if (proposed == null || blank(proposed.label()) || blank(proposed.description())) {
                errors.add("categories: an entry without a label or a description");
                continue;
            }
            String code = code(blank(proposed.code()) ? proposed.label() : proposed.code());
            if (code.isEmpty() || code.equals(UNCLASSIFIED) || !codes.add(code)) {
                errors.add("categories: code " + proposed.code() + " is empty, reserved or repeated");
                continue;
            }
            categories.add(
                    new ProposedCategory(code, shorten(proposed.label(), 80), shorten(proposed.description(), 500)));
            if (categories.size() == MAX_CATEGORIES) {
                break;
            }
        }
        llm.recordValidationErrors(call, errors);
        return List.copyOf(categories);
    }

    /** UPPER_SNAKE_CASE, ASCII, at most 40 characters: "Kühl-Lager" becomes KUHL_LAGER. */
    public static String code(String raw) {
        String ascii = Normalizer.normalize(raw, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        String code =
                ascii.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_").replaceAll("^_+|_+$", "");
        return code.length() <= 40 ? code : code.substring(0, 40).replaceAll("_+$", "");
    }

    private static String shorten(String text, int max) {
        String trimmed = text.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max).trim();
    }

    private static boolean blank(@Nullable String value) {
        return value == null || value.isBlank();
    }

    /** The shape the model answers in. */
    public record ProposedTaxonomy(@Nullable List<ProposedCategory> categories) {}

    /** One category: a code, a German label and the description the classifier later reads. */
    public record ProposedCategory(@Nullable String code, String label, String description) {}
}
