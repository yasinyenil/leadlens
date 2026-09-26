package dev.leadlens.scoring.internal;

import dev.leadlens.campaign.CampaignScoring.RegionMatch;
import dev.leadlens.organization.OrganizationFacts.Facts;
import dev.leadlens.scoring.Score;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The scoring model of docs/09 §7: {@code fit (0–60) + intent (0–40)}. A pure function of the facts, so every rule is
 * a unit test and the same facts always give the same score.
 *
 * <p>Each rule yields a share of its component, and the share is multiplied by the component's maximum. The maximum is
 * the campaign's weight when it has one, so a campaign that cares more about hiring than about size shifts points
 * without changing any rule.
 */
final class ScoreModel {

    static final Duration JOB_POSTING_WINDOW = Duration.ofDays(30);
    static final Duration EXPANSION_WINDOW = Duration.ofDays(90);
    /** docs/09 §7: "within +25 km buffer". */
    static final double REGION_BUFFER_METERS = 25_000;

    /** The defaults of docs/09 §7, in display order. */
    static final Map<String, Integer> DEFAULT_WEIGHTS = orderedDefaults();

    private ScoreModel() {}

    static Score score(Facts facts, RegionMatch region, Map<String, Integer> campaignWeights, Instant now) {
        List<Score.Component> components = new ArrayList<>();
        components.add(component("categoryFit", "Category fit", categoryFit(facts), campaignWeights));
        components.add(component("region", "Region", region(region), campaignWeights));
        components.add(component("size", "Size", size(facts.employeeRange()), campaignWeights));
        components.add(component("jobPostings", "Job postings", jobPostings(facts, now), campaignWeights));
        components.add(component("expansion", "New location", expansion(facts, now), campaignWeights));
        components.add(component("reachability", "Reachability", reachability(facts), campaignWeights));
        int total = components.stream().mapToInt(Score.Component::points).sum();
        return new Score(Math.min(100, total), components);
    }

    /** A share of a component (0–1) and the reason for it. */
    record Share(double share, String reason) {}

    private static Score.Component component(String code, String label, Share share, Map<String, Integer> weights) {
        int max = Math.max(0, weights.getOrDefault(code, DEFAULT_WEIGHTS.get(code)));
        return new Score.Component(code, label, (int) Math.round(share.share() * max), max, share.reason());
    }

    static Share categoryFit(Facts facts) {
        if (facts.classification() == null) {
            return new Share(0, "Not categorized yet");
        }
        if (facts.topCategory() == null || "UNCLASSIFIED".equals(facts.classification())) {
            return new Share(0, "Fits none of the campaign's categories");
        }
        double confidence = Math.clamp(facts.topCategory().confidence(), 0, 1);
        return new Share(confidence, facts.topCategory().label() + " (" + Math.round(confidence * 100) + " %)");
    }

    static Share region(RegionMatch match) {
        return switch (match) {
            case INSIDE -> new Share(1, "Inside the campaign region");
            case NEAR -> new Share(7 / 15d, "Within 25 km of the campaign region");
            case OUTSIDE -> new Share(0, "Outside the campaign region");
            case UNKNOWN -> new Share(0, "No known location");
        };
    }

    /** docs/09 §7 defaults: 10–249 employees 15, 250+ 10, 1–9 and unknown 5 (of 15). */
    static Share size(String employeeRange) {
        if (employeeRange == null) {
            return new Share(5 / 15d, "Size unknown");
        }
        return switch (employeeRange) {
            case "10-49", "50-249" -> new Share(1, employeeRange + " employees");
            case "250-999", "1000+" -> new Share(10 / 15d, employeeRange + " employees");
            default -> new Share(5 / 15d, employeeRange + " employees");
        };
    }

    /** docs/09 §7: one relevant posting in 30 days 15, three or more 25 (of 25); staffing agencies get none. */
    static Share jobPostings(Facts facts, Instant now) {
        if (facts.staffingAgency()) {
            return new Share(0, "Staffing agency: its postings are for its clients");
        }
        long recent = facts.jobPostings().stream()
                .filter(at -> at.isAfter(now.minus(JOB_POSTING_WINDOW)))
                .count();
        if (recent == 0) {
            return new Share(0, "No job posting in the last 30 days");
        }
        String reason = recent + (recent == 1 ? " job posting" : " job postings") + " in the last 30 days";
        return new Share(recent >= 3 ? 1 : 15 / 25d, reason);
    }

    static Share expansion(Facts facts, Instant now) {
        boolean recent = facts.newLocations().stream().anyMatch(at -> at.isAfter(now.minus(EXPANSION_WINDOW)));
        return recent
                ? new Share(1, "New location in the last 90 days")
                : new Share(0, "No new location in the last 90 days");
    }

    static Share reachability(Facts facts) {
        return facts.reachable()
                ? new Share(1, "Phone or contact form known")
                : new Share(0, "No phone or contact form known");
    }

    private static Map<String, Integer> orderedDefaults() {
        Map<String, Integer> defaults = new java.util.LinkedHashMap<>();
        defaults.put("categoryFit", 30);
        defaults.put("region", 15);
        defaults.put("size", 15);
        defaults.put("jobPostings", 25);
        defaults.put("expansion", 10);
        defaults.put("reachability", 5);
        return java.util.Collections.unmodifiableMap(defaults);
    }
}
