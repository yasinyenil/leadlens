package dev.leadlens.organization.internal;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/**
 * Normalisation for matching (docs/09 §5): lowercase, strip accents, drop the legal form and punctuation,
 * {@code &} becomes "und", whitespace collapses.
 *
 * <p>"Muster Logistik GmbH & Co. KG" and "muster-logistik" both become "muster logistik".
 */
final class NameNormalizer {

    /** Longest first, so "GmbH & Co. KG" is removed before "GmbH". */
    private static final List<String> LEGAL_FORMS = List.of(
            "gmbh und co kg",
            "gmbh und co ohg",
            "gmbh und co",
            "ug haftungsbeschraenkt",
            "ug haftungsbeschrankt",
            "gmbh",
            "mbh",
            "ohg",
            "kgaa",
            "kg",
            "ag",
            "se",
            "gbr",
            "eg",
            "ev",
            "e k",
            "e v",
            "ek",
            "ug",
            "partg",
            "inh",
            "co");

    private NameNormalizer() {}

    static String normalize(String name) {
        String value = Normalizer.normalize(name.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "") // strip accents: Köln -> koln
                .replace("ß", "ss")
                .replace("&", " und ")
                .replaceAll("[^a-z0-9]+", " ")
                .trim();

        for (String form : LEGAL_FORMS) {
            value = value.replaceAll("(^|\\s)" + form + "(\\s|$)", " ");
        }
        return value.replaceAll("\\s+", " ").trim();
    }
}
