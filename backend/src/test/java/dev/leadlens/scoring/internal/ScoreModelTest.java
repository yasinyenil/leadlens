package dev.leadlens.scoring.internal;

import static org.assertj.core.api.Assertions.assertThat;

import dev.leadlens.campaign.CampaignScoring.RegionMatch;
import dev.leadlens.organization.OrganizationFacts.Category;
import dev.leadlens.organization.OrganizationFacts.Facts;
import dev.leadlens.scoring.Score;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ScoreModelTest {

    private static final Instant NOW = Instant.parse("2026-09-26T12:00:00Z");
    private static final Category LOGISTICS = new Category(UUID.randomUUID(), "Kontraktlogistik", 0.8);

    @Test
    void score_idealLead_scoresOneHundred() {
        Facts facts = facts(
                "CLASSIFIED",
                new Category(UUID.randomUUID(), "Kontraktlogistik", 1.0),
                "50-249",
                false,
                List.of(daysAgo(1), daysAgo(5), daysAgo(20)),
                List.of(daysAgo(30)),
                true);

        Score score = ScoreModel.score(facts, RegionMatch.INSIDE, Map.of(), NOW);

        assertThat(score.total()).isEqualTo(100);
        assertThat(score.components())
                .extracting(Score.Component::code)
                .containsExactly("categoryFit", "region", "size", "jobPostings", "expansion", "reachability");
    }

    @Test
    void score_nothingKnown_scoresOnlyTheUnknownSize() {
        Facts facts = facts(null, null, null, false, List.of(), List.of(), false);

        Score score = ScoreModel.score(facts, RegionMatch.UNKNOWN, Map.of(), NOW);

        assertThat(score.total()).isEqualTo(5);
        assertThat(score.components().getFirst().reason()).isEqualTo("Not categorized yet");
    }

    @Test
    void score_typicalLead_addsTheComponentsOfDocs09() {
        Facts facts = facts("CLASSIFIED", LOGISTICS, "250-999", false, List.of(daysAgo(3)), List.of(), true);

        Score score = ScoreModel.score(facts, RegionMatch.NEAR, Map.of(), NOW);

        // 0.8 × 30 + 7 + 10 + 15 + 0 + 5
        assertThat(score.total()).isEqualTo(61);
        assertThat(score.components()).extracting(Score.Component::points).containsExactly(24, 7, 10, 15, 0, 5);
        assertThat(score.components().getFirst().reason()).isEqualTo("Kontraktlogistik (80 %)");
    }

    @Test
    void categoryFit_unclassified_isZero() {
        Facts facts = facts("UNCLASSIFIED", null, null, false, List.of(), List.of(), false);

        assertThat(ScoreModel.categoryFit(facts).share()).isZero();
        assertThat(ScoreModel.categoryFit(facts).reason()).isEqualTo("Fits none of the campaign's categories");
    }

    @ParameterizedTest
    @CsvSource({"INSIDE, 15", "NEAR, 7", "OUTSIDE, 0", "UNKNOWN, 0"})
    void region_match_givesThePointsOfDocs09(RegionMatch match, int points) {
        Facts facts = facts(null, null, null, false, List.of(), List.of(), false);

        Score score = ScoreModel.score(facts, match, Map.of(), NOW);

        assertThat(score.components().get(1).points()).isEqualTo(points);
    }

    @ParameterizedTest
    @CsvSource({"1-9, 5", "10-49, 15", "50-249, 15", "250-999, 10", "1000+, 10"})
    void size_employeeRange_givesThePointsOfDocs09(String range, int points) {
        Facts facts = facts(null, null, range, false, List.of(), List.of(), false);

        Score score = ScoreModel.score(facts, RegionMatch.UNKNOWN, Map.of(), NOW);

        assertThat(score.components().get(2).points()).isEqualTo(points);
    }

    @ParameterizedTest
    @CsvSource({"0, 0", "1, 15", "2, 15", "3, 25", "7, 25"})
    void jobPostings_recentCount_givesThePointsOfDocs09(int postings, int points) {
        List<Instant> dates = java.util.stream.IntStream.range(0, postings)
                .mapToObj(i -> daysAgo(i + 1))
                .toList();
        Facts facts = facts(null, null, null, false, dates, List.of(), false);

        Score score = ScoreModel.score(facts, RegionMatch.UNKNOWN, Map.of(), NOW);

        assertThat(score.components().get(3).points()).isEqualTo(points);
    }

    @Test
    void jobPostings_olderThan30Days_doNotCount() {
        Facts facts = facts(null, null, null, false, List.of(daysAgo(31), daysAgo(60)), List.of(), false);

        assertThat(ScoreModel.jobPostings(facts, NOW).share()).isZero();
    }

    @Test
    void jobPostings_staffingAgency_isZero() {
        Facts facts = facts(null, null, null, true, List.of(daysAgo(1), daysAgo(2), daysAgo(3)), List.of(), false);

        assertThat(ScoreModel.jobPostings(facts, NOW).share()).isZero();
        assertThat(ScoreModel.jobPostings(facts, NOW).reason()).startsWith("Staffing agency");
    }

    @Test
    void expansion_newLocationOlderThan90Days_isZero() {
        Facts recent = facts(null, null, null, false, List.of(), List.of(daysAgo(89)), false);
        Facts old = facts(null, null, null, false, List.of(), List.of(daysAgo(91)), false);

        assertThat(ScoreModel.expansion(recent, NOW).share()).isEqualTo(1);
        assertThat(ScoreModel.expansion(old, NOW).share()).isZero();
    }

    @Test
    void score_campaignWeights_changeTheMaximaAndKeepTheRules() {
        Facts facts = facts("CLASSIFIED", LOGISTICS, "250-999", false, List.of(daysAgo(3)), List.of(), true);

        Score score = ScoreModel.score(facts, RegionMatch.INSIDE, Map.of("jobPostings", 50, "size", 0), NOW);

        Score.Component jobs = score.components().get(3);
        assertThat(jobs.max()).isEqualTo(50);
        assertThat(jobs.points()).isEqualTo(30); // 15 of 25 is 60 %, of 50 is 30
        assertThat(score.components().get(2).points()).isZero();
        assertThat(score.components().getFirst().max()).isEqualTo(30); // not in the weights: default
    }

    @Test
    void score_weightsAddingUpToMoreThan100_areCappedAt100() {
        Facts facts = facts(
                "MANUAL",
                new Category(UUID.randomUUID(), "Spedition", 1.0),
                "10-49",
                false,
                List.of(daysAgo(1), daysAgo(2), daysAgo(3)),
                List.of(daysAgo(1)),
                true);

        Score score = ScoreModel.score(facts, RegionMatch.INSIDE, Map.of("categoryFit", 90), NOW);

        assertThat(score.total()).isEqualTo(100);
    }

    private static Instant daysAgo(int days) {
        return NOW.minus(Duration.ofDays(days));
    }

    private static Facts facts(
            String classification,
            Category category,
            String employeeRange,
            boolean staffingAgency,
            List<Instant> jobPostings,
            List<Instant> newLocations,
            boolean reachable) {
        return new Facts(
                UUID.randomUUID(),
                classification,
                category,
                employeeRange,
                staffingAgency,
                List.of(),
                jobPostings,
                newLocations,
                reachable);
    }
}
