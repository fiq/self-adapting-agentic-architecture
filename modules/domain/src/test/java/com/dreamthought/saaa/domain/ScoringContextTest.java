package com.dreamthought.saaa.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * CHG-024. The fingerprint has to be sensitive to everything that changes what a magnitude means.
 *
 * <p>A single assertion that the field is present would pass against a constant, and a fingerprint
 * over objective ids alone would pass a naive test while still treating two incomparable
 * configurations as comparable. Each component therefore gets its own assertion, and the held-out
 * one matters most because it is the field CHG-024 adds.
 */
final class ScoringContextTest {
    private static final List<FitnessObjective> OBJECTIVES = List.of(
            new FitnessObjective("subject.objective.task_success", 0.40),
            new FitnessObjective("subject.objective.parsimony", 0.60));

    private static ScoringContext context() {
        return new ScoringContext(OBJECTIVES, Set.of("held_out"), Set.of("probe", "held_out"), 0.80, Set.of("case_a"), 80, Map.<String, Double>of());
    }

    @Test
    void promotionRuleDiffersFromThePreviousFingerprint() {
        assertThat(context().fingerprint()).isNotEqualTo("0501d615c24ecb29");
    }

    @Test
    void anIdenticalConfigurationFingerprintsIdentically() {
        assertThat(context().fingerprint()).isEqualTo(context().fingerprint());
    }

    @Test
    void changingTheHeldOutSetChangesTheFingerprint() {
        var other = new ScoringContext(
                OBJECTIVES, Set.of("held_out", "second"), Set.of("probe", "held_out", "second"), 0.80, Set.of("case_a"), 80, Map.<String, Double>of());
        assertThat(other.fingerprint()).isNotEqualTo(context().fingerprint());
    }

    @Test
    void changingAWeightChangesTheFingerprint() {
        var reweighted = new ScoringContext(
                List.of(new FitnessObjective("subject.objective.task_success", 0.50),
                        new FitnessObjective("subject.objective.parsimony", 0.50)),
                Set.of("held_out"), Set.of("probe", "held_out"), 0.80, Set.of("case_a"), 80, Map.<String, Double>of());
        assertThat(reweighted.fingerprint()).isNotEqualTo(context().fingerprint());
    }

    @Test
    void changingTheProbeSetChangesTheFingerprint() {
        var other = new ScoringContext(
                OBJECTIVES, Set.of("held_out"), Set.of("other_probe", "held_out"), 0.80, Set.of("case_a"), 80, Map.<String, Double>of());
        assertThat(other.fingerprint()).isNotEqualTo(context().fingerprint());
    }

    /**
     * Raising the reliability run count adds repeat-run names to the withheld set, so a run scored
     * over more repeats cannot fingerprint the same as one scored over fewer. The run count is
     * captured through the names it produces rather than stored separately, because the withheld set
     * is what the scorer actually sees.
     */
    @Test
    void scoringOverMoreReliabilityRepeatsChangesTheFingerprint() {
        var other = new ScoringContext(
                OBJECTIVES, Set.of("held_out"),
                Set.of("probe", "held_out", "gating.run2", "gating.run3"), 0.80, Set.of("case_a"), 80, Map.<String, Double>of());
        assertThat(other.fingerprint()).isNotEqualTo(context().fingerprint());
    }

    @Test
    void changingThePromotionThresholdChangesTheFingerprint() {
        var other = new ScoringContext(OBJECTIVES, Set.of("held_out"), Set.of("probe", "held_out"), 0.75, Set.of("case_a"), 80, Map.<String, Double>of());
        assertThat(other.fingerprint()).isNotEqualTo(context().fingerprint());
    }

    /**
     * Objective ids and case names are only required to be non-blank, so a delimiter can appear
     * inside a value. Joining with separators made one objective named {@code a=0.1,b} encode
     * exactly like two objectives {@code a} and {@code b} — a deterministic collision between the
     * very configurations this type exists to tell apart. Length-prefixing each field removes it.
     */
    @Test
    void anObjectiveIdContainingDelimitersDoesNotCollideWithTwoObjectives() {
        var one = new ScoringContext(
                List.of(new FitnessObjective("a=0.1,b", 0.2)), Set.of(), Set.of(), 0.80, Set.of("case_a"), 80, Map.<String, Double>of());
        var two = new ScoringContext(
                List.of(new FitnessObjective("a", 0.1), new FitnessObjective("b", 0.2)),
                Set.of(), Set.of(), 0.80, Set.of("case_a"), 80, Map.<String, Double>of());

        assertThat(one.fingerprint()).isNotEqualTo(two.fingerprint());
    }

    @Test
    void aCaseNameContainingADelimiterDoesNotCollideWithTwoNames() {
        var one = new ScoringContext(OBJECTIVES, Set.of("a,b"), Set.of(), 0.80, Set.of("case_a"), 80, Map.<String, Double>of());
        var two = new ScoringContext(OBJECTIVES, Set.of("a", "b"), Set.of(), 0.80, Set.of("case_a"), 80, Map.<String, Double>of());

        assertThat(one.fingerprint()).isNotEqualTo(two.fingerprint());
    }

    /**
     * Declaration order of a name set is not a measurement, so it must not split the fingerprint.
     * Without this the same configuration would look incomparable with itself between JVM runs.
     */
    @Test
    void theOrderNamesWereDeclaredInDoesNotChangeTheFingerprint() {
        var one = new ScoringContext(
                OBJECTIVES, new java.util.LinkedHashSet<>(List.of("a", "b")), Set.of("probe"), 0.80, Set.of("case_a"), 80, Map.<String, Double>of());
        var other = new ScoringContext(
                OBJECTIVES, new java.util.LinkedHashSet<>(List.of("b", "a")), Set.of("probe"), 0.80, Set.of("case_a"), 80, Map.<String, Double>of());
        assertThat(one.fingerprint()).isEqualTo(other.fingerprint());
    }

    /**
     * Found by an independent review. The fingerprint omitted three live request inputs that each
     * change what a magnitude means, so two runs configured differently could share a fingerprint
     * and be ranked against each other — the exact mixing this type exists to prevent.
     *
     * <p>Each is asserted separately: a single combined assertion would pass if any one of them were
     * wired and the others forgotten.
     */
    @Test
    void changingTheGatingCaseSetChangesTheFingerprint() {
        assertThat(contextWith(Set.of("case_a", "case_b"), 80, Map.of()).fingerprint())
                .as("gating cases are task_success's denominator")
                .isNotEqualTo(contextWith(Set.of("case_a"), 80, Map.of()).fingerprint());
    }

    @Test
    void changingTheLineBudgetChangesTheFingerprint() {
        assertThat(contextWith(Set.of("case_a"), 800, Map.of()).fingerprint())
                .as("maxLinesChanged is parsimony's denominator")
                .isNotEqualTo(contextWith(Set.of("case_a"), 80, Map.of()).fingerprint());
    }

    @Test
    void changingABenchmarkBudgetChangesTheFingerprint() {
        assertThat(contextWith(Set.of("case_a"), 80, Map.of("bench", 10.0)).fingerprint())
                .as("budgets are what cost_latency_budget is measured against")
                .isNotEqualTo(contextWith(Set.of("case_a"), 80, Map.of("bench", 20.0)).fingerprint());
    }

    private static ScoringContext contextWith(
            Set<String> gatingCaseNames, int maxLinesChanged, Map<String, Double> budgets) {
        return new ScoringContext(OBJECTIVES, Set.of("held_out"), Set.of("probe", "held_out"), 0.80,
                gatingCaseNames, maxLinesChanged, budgets);
    }
}
