package dev.leadlens.collection.internal.web;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.Elements;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;

/**
 * Turns a page into the text a human would read (docs/08 §2, docs/09): scripts, navigation, cookie banners and
 * footers out, line structure in.
 *
 * <p>Line structure matters more than it looks: the rule extractors of S1-07 recognise an address by a street line
 * followed by a "PLZ Stadt" line, and {@code Element.text()} would run both into one line.
 */
public final class CleanText {

    /** Never carry page furniture into the extraction input. */
    private static final String DROPPED_TAGS = "script, style, noscript, template, svg, iframe, canvas, form, button";

    /** Landmarks that are navigation by definition. */
    private static final String DROPPED_LANDMARKS = "nav, header, footer, aside, [role=navigation], [role=banner]";

    /** Cookie and consent widgets, matched on id/class because they have no standard markup. */
    private static final Pattern BOILERPLATE_ATTRIBUTE = Pattern.compile(
            "cookie|consent|gdpr|dsgvo-banner|newsletter|breadcrumb|social-(media|share)|skip-link|to-top",
            Pattern.CASE_INSENSITIVE);

    /**
     * The legally required information often sits in the footer, and removing the footer would throw it away. A
     * candidate for removal that contains one of these words is kept (docs/08 §2: "except Impressum content").
     */
    private static final List<String> LEGAL_MARKERS = List.of(
            "impressum",
            "imprint",
            "geschäftsführer",
            "geschaeftsführer",
            "handelsregister",
            "registergericht",
            "umsatzsteuer",
            "ust-idnr",
            "ust-id",
            "vertreten durch",
            "amtsgericht");

    /** Tags that end a line of text. */
    private static final Set<String> BLOCK_TAGS = Set.of(
            "p",
            "div",
            "section",
            "article",
            "main",
            "br",
            "li",
            "tr",
            "td",
            "th",
            "h1",
            "h2",
            "h3",
            "h4",
            "h5",
            "h6",
            "address",
            "blockquote",
            "dd",
            "dt",
            "pre",
            "figcaption",
            "label",
            "option",
            "hr");

    private CleanText() {}

    public static String from(String html, String baseUri) {
        Document document = Jsoup.parse(html, baseUri);
        document.select(DROPPED_TAGS).remove();
        removeUnlessLegal(document.select(DROPPED_LANDMARKS));
        removeUnlessLegal(document.select("[id], [class]").stream()
                .filter(CleanText::looksLikeBoilerplate)
                .collect(Elements::new, Elements::add, Elements::addAll));

        Element root = mainContent(document);
        return normalise(render(root));
    }

    /** The narrowest element that plausibly holds the content, so sidebars do not leak in. */
    private static Element mainContent(Document document) {
        for (String selector : List.of("main", "[role=main]", "article", "#content", "#main", ".content", ".main")) {
            Element candidate = document.selectFirst(selector);
            if (candidate != null && candidate.text().length() >= 200) {
                return candidate;
            }
        }
        return document.body() == null ? document : document.body();
    }

    private static boolean looksLikeBoilerplate(Element element) {
        String marker = element.id() + " " + element.className();
        return BOILERPLATE_ATTRIBUTE.matcher(marker).find();
    }

    private static void removeUnlessLegal(Elements elements) {
        for (Element element : elements) {
            if (!containsLegalInformation(element.text())) {
                element.remove();
            }
        }
    }

    private static boolean containsLegalInformation(String text) {
        String lower = text.toLowerCase(Locale.GERMAN);
        return LEGAL_MARKERS.stream().anyMatch(lower::contains);
    }

    /** Walks the tree and inserts a newline wherever a block element ends. */
    private static String render(Element root) {
        StringBuilder out = new StringBuilder();
        NodeTraversor.traverse(
                new NodeVisitor() {
                    @Override
                    public void head(Node node, int depth) {
                        if (node instanceof TextNode text) {
                            out.append(text.text());
                        } else if (node instanceof Element element && BLOCK_TAGS.contains(element.tagName())) {
                            out.append('\n');
                        }
                    }

                    @Override
                    public void tail(Node node, int depth) {
                        if (node instanceof Element element && BLOCK_TAGS.contains(element.tagName())) {
                            out.append('\n');
                        }
                    }
                },
                root);
        return out.toString();
    }

    /** Collapses runs of spaces inside a line, drops empty lines and limits blank runs to one. */
    private static String normalise(String text) {
        StringBuilder out = new StringBuilder();
        for (String line : text.split("\n")) {
            String trimmed =
                    line.replace('\u00a0', ' ').replaceAll("[ \t\u200b]+", " ").trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            out.append(trimmed).append('\n');
        }
        return out.toString().trim();
    }
}
