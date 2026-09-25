package dev.leadlens.extraction;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Loads the versioned prompts of {@code src/main/resources/prompts} (CLAUDE.md, docs/09 §2).
 *
 * <p>Substitution is a plain {@code {name}} replacement rather than a template engine: a prompt is data, the values
 * are user text that must never be interpreted as template syntax, and the version that ends up in
 * {@code llm_call.prompt_version} has to be exactly the file that was used.
 */
@Component
public class PromptLibrary {

    private final Map<String, String> cache = new ConcurrentHashMap<>();

    /**
     * @param version the prompt id including its version, e.g. {@code extract-org@v1}
     * @param values placeholder name to value
     */
    public String render(String version, Map<String, String> values) {
        String template = cache.computeIfAbsent(version, PromptLibrary::load);
        String rendered = template;
        for (Map.Entry<String, String> value : values.entrySet()) {
            rendered = rendered.replace("{" + value.getKey() + "}", value.getValue());
        }
        return rendered;
    }

    private static String load(String version) {
        String path = "/prompts/" + version + ".st";
        try (InputStream in = PromptLibrary.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalArgumentException("No prompt " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + path, e);
        }
    }
}
