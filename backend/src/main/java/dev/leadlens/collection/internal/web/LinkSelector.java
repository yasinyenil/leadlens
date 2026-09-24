package dev.leadlens.collection.internal.web;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * Picks the few pages worth fetching from a company site (docs/08 §2). Same domain only, and only the four page
 * kinds that carry business facts — a full crawl of a company site would be both impolite and useless.
 *
 * <p>Pure: it takes a parsed document and returns URLs, so the priority rules can be tested without a server.
 */
final class LinkSelector {

    /** Order is priority: the Impressum first, because it is the one page German law guarantees exists. */
    private static final Map<PageKind, Pattern> PATTERNS = new LinkedHashMap<>();

    static {
        PATTERNS.put(PageKind.IMPRESSUM, Pattern.compile("impressum|imprint|legal-?notice", Pattern.CASE_INSENSITIVE));
        PATTERNS.put(PageKind.KONTAKT, Pattern.compile("kontakt|contact", Pattern.CASE_INSENSITIVE));
        PATTERNS.put(
                PageKind.ABOUT,
                Pattern.compile("(ü|ue|u)ber-?uns|about|unternehmen|company", Pattern.CASE_INSENSITIVE));
        PATTERNS.put(PageKind.KARRIERE, Pattern.compile("karriere|jobs|career|stellen", Pattern.CASE_INSENSITIVE));
    }

    /** Links to a file are never a page we want. */
    private static final java.util.Set<String> SKIPPED_EXTENSIONS =
            java.util.Set.of("pdf", "jpg", "jpeg", "png", "gif", "svg", "zip", "doc", "docx", "xls", "xlsx");

    private LinkSelector() {}

    /**
     * @param limit how many links to follow at most (docs/08 §2: 4, so a run stays within 5 pages per domain)
     * @return one URL per page kind at most, highest priority first
     */
    static List<Candidate> select(Document document, URI seed, int limit) {
        Map<PageKind, Candidate> best = new LinkedHashMap<>();
        for (Element link : document.select("a[href]")) {
            String href = link.attr("abs:href");
            if (href.isBlank()) {
                continue;
            }
            Optional<URI> target = normalise(href, seed);
            if (target.isEmpty()) {
                continue;
            }
            // The link text matters as much as the href: many sites link the Impressum as "/site/12".
            String haystack = link.text() + " " + target.get().getPath();
            classify(haystack).ifPresent(kind -> best.putIfAbsent(kind, new Candidate(target.get(), kind)));
        }
        List<Candidate> ordered = new ArrayList<>(best.values());
        ordered.sort(Comparator.comparing(candidate -> candidate.kind().ordinal()));
        return ordered.size() > limit ? List.copyOf(ordered.subList(0, limit)) : List.copyOf(ordered);
    }

    private static Optional<PageKind> classify(String text) {
        return PATTERNS.entrySet().stream()
                .filter(entry -> entry.getValue().matcher(text).find())
                .map(Map.Entry::getKey)
                .findFirst();
    }

    /** Drops the fragment and anything off-site, non-HTTP, a file, or the seed page itself. */
    private static Optional<URI> normalise(String href, URI seed) {
        URI uri;
        try {
            uri = new URI(href).normalize();
        } catch (URISyntaxException notAUrl) {
            return Optional.empty();
        }
        if (uri.getHost() == null || !isHttp(uri) || !sameSite(uri, seed)) {
            return Optional.empty();
        }
        String path = path(uri);
        if (SKIPPED_EXTENSIONS.contains(extensionOf(path))) {
            return Optional.empty();
        }
        if (path.equalsIgnoreCase(path(seed)) && uri.getQuery() == null) {
            return Optional.empty(); // an anchor back to the seed page, which we have already fetched
        }
        try {
            return Optional.of(new URI(uri.getScheme(), uri.getAuthority(), path, uri.getQuery(), null));
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
    }

    private static String path(URI uri) {
        String path = uri.getPath();
        return path == null || path.isEmpty() ? "/" : path;
    }

    private static String extensionOf(String path) {
        int dot = path.lastIndexOf('.');
        int slash = path.lastIndexOf('/');
        return dot < 0 || dot < slash ? "" : path.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean isHttp(URI uri) {
        String scheme = uri.getScheme();
        return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
    }

    /** {@code www.example.de} and {@code example.de} are the same site; {@code shop.partner.de} is not. */
    private static boolean sameSite(URI candidate, URI seed) {
        return withoutWww(candidate.getHost()).equalsIgnoreCase(withoutWww(seed.getHost()));
    }

    private static String withoutWww(String host) {
        if (host == null) {
            return "";
        }
        String lower = host.toLowerCase(Locale.ROOT);
        return lower.startsWith("www.") ? lower.substring(4) : lower;
    }

    record Candidate(URI url, PageKind kind) {}
}
