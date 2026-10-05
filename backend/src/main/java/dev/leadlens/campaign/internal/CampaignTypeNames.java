package dev.leadlens.campaign.internal;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** What a list of campaign types looks like before it is stored (S3-24). */
final class CampaignTypeNames {

    static final int MAX_LENGTH = 40;
    static final int MAX_PER_CAMPAIGN = 10;

    private CampaignTypeNames() {}

    /**
     * Trims, collapses inner whitespace, drops blanks and keeps the first spelling of a name that is given twice
     * ("Solar", "solar").
     *
     * @throws IllegalArgumentException for a name that is too long or a list with too many names
     */
    static List<String> normalise(List<String> names) {
        List<String> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String name : names) {
            String cleaned = name == null ? "" : name.strip().replaceAll("\\s+", " ");
            if (cleaned.isEmpty() || !seen.add(cleaned.toLowerCase(Locale.ROOT))) {
                continue;
            }
            if (cleaned.length() > MAX_LENGTH) {
                throw new IllegalArgumentException(
                        "A campaign type is at most " + MAX_LENGTH + " characters long: '" + cleaned + "'");
            }
            result.add(cleaned);
        }
        if (result.size() > MAX_PER_CAMPAIGN) {
            throw new IllegalArgumentException("A campaign has at most " + MAX_PER_CAMPAIGN + " types");
        }
        return result;
    }
}
