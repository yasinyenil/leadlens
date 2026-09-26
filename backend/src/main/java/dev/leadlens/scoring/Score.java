package dev.leadlens.scoring;

import java.util.List;

/**
 * A lead's score and how it came about (docs/09 §7). The UI explains every score, so the components travel with it.
 *
 * @param total 0–100, the sum of the components
 */
public record Score(int total, List<Component> components) {

    public Score {
        components = List.copyOf(components);
    }

    /**
     * @param code categoryFit, region, size, jobPostings, expansion or reachability; the keys of
     *     {@code campaign.scoring_weights}
     * @param max the most this component can give in this campaign
     * @param reason one line for the tooltip, e.g. "2 job postings in the last 30 days"
     */
    public record Component(String code, String label, int points, int max, String reason) {}
}
