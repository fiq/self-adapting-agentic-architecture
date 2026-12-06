package com.dreamthought.saaa.deterministic;

import static com.dreamthought.saaa.domain.CheckEvidence.failed;
import static com.dreamthought.saaa.domain.CheckEvidence.passed;
import static com.dreamthought.saaa.domain.CheckEvidence.timedOut;
import static com.dreamthought.saaa.domain.FitnessDecision.DISCARD;
import static com.dreamthought.saaa.domain.FitnessDecision.PROMOTE;
import static org.assertj.core.api.Assertions.assertThat;

import com.dreamthought.saaa.domain.BenchmarkEvidence;
import com.dreamthought.saaa.domain.Candidate;
import com.dreamthought.saaa.domain.EvaluationEvidence;
import com.dreamthought.saaa.domain.FitnessSignalId;
import com.dreamthought.saaa.domain.RealizationSummary;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class PhenotypeBridgeScorerTest {
    private static final Candidate CANDIDATE =
            new Candidate("cand-1", "MUT-1", "candidate/toy-MUT-1", Path.of("/tmp/wt"), "abc1234");

    @Test
    void derivesPhenotypeEvidenceAndHardGatesBeforeWeighting() {
        var scorer = scorer(new RealizationSummary(1, 8), 80);

        var result = scorer.score(CANDIDATE, new EvaluationEvidence(
                List.of(passed("build", "ok"), failed("publish-guard", "regressed")),
                List.of(),
                Instant.parse("2026-07-28T00:00:00Z")));

        // The magnitude now survives a gate failure by design (CHG-021, CON-002): the decision
        // stays binary and the score records how close the candidate got.
        assertThat(result.decision()).isEqualTo(DISCARD);
        assertThat(result.fitnessScore().rawMagnitude().doubleValue())
                .as("a failed gate discards without erasing how close the candidate got")
                .isGreaterThan(0.0);
        assertThat(result.objectives())
                .containsEntry(PhenotypeFitnessScorer.REQUIRED_BEHAVIOR_CASES_GATE.canonical(), 0.0);
    }

    @Test
    void promotesWhenBehaviourCasesPassAndTheChangeIsSmall() {
        var scorer = scorer(new RealizationSummary(1, 8), 80);

        var result = scorer.score(CANDIDATE, new EvaluationEvidence(
                List.of(passed("build", "ok"), passed("publish-guard", "ok")),
                List.of(),
                Instant.parse("2026-07-28T00:00:00Z")));

        assertThat(result.decision()).isEqualTo(PROMOTE);
        assertThat(result.objectives()).containsEntry("subject.objective.task_success", 1.0);
    }

    /**
     * The bridge filters evidence down to the declared behaviour case names, so a declared case
     * that produced no evidence at all would simply vanish and the gate would pass on the remaining
     * cases. The gate must fail closed instead: a required behaviour with no evidence has not been
     * shown to hold, whatever the caller wired up.
     */
    @Test
    void failsTheGateWhenADeclaredBehaviourCaseProducedNoEvidence() {
        var scorer = new PhenotypeBridgeScorer(
                candidate -> new RealizationSummary(1, 8),
                new ScoringConfig(Set.of("publish-guard", "never-ran"), 80, Map.of()));

        var result = scorer.score(CANDIDATE, new EvaluationEvidence(
                List.of(passed("build", "ok"), passed("publish-guard", "ok")),
                List.of(),
                Instant.parse("2026-07-28T00:00:00Z")));

        assertThat(result.decision()).isEqualTo(DISCARD);
        assertThat(result.objectives())
                .containsEntry(PhenotypeFitnessScorer.REQUIRED_BEHAVIOR_CASES_GATE.canonical(), 0.0);
    }

    /**
     * Two check entries can share a name. Keeping the last one seen would let a passing entry
     * overwrite a failing one, recording the behaviour gate as satisfied for a case that failed.
     * A failure for a name must win regardless of the order the evidence arrives in.
     */
    @Test
    void failsTheGateWhenADeclaredBehaviourCaseFailedInAnyOfItsCheckEntries() {
        var scorer = new PhenotypeBridgeScorer(
                candidate -> new RealizationSummary(1, 8),
                new ScoringConfig(Set.of("publish-guard"), 80, Map.of()));

        var result = scorer.score(CANDIDATE, new EvaluationEvidence(
                List.of(failed("publish-guard", "regressed"), passed("publish-guard", "ok")),
                List.of(),
                Instant.parse("2026-07-28T00:00:00Z")));

        assertThat(result.objectives())
                .containsEntry(PhenotypeFitnessScorer.REQUIRED_BEHAVIOR_CASES_GATE.canonical(), 0.0);
        assertThat(result.decision()).isEqualTo(DISCARD);
    }

    /**
     * Parsimony rewards a smaller diff, so a realization that changed nothing scores 1.0 on that
     * objective and every other objective is blind to it. The candidate must be gated out instead:
     * its passing checks are evidence about the baseline, not about a mutation.
     */
    @Test
    void discardsACandidateWhoseRealizationChangedNothing() {
        var scorer = scorer(new RealizationSummary(0, 0), 80);

        var result = scorer.score(CANDIDATE, new EvaluationEvidence(
                List.of(passed("build", "ok"), passed("publish-guard", "ok")),
                List.of(),
                Instant.parse("2026-07-28T00:00:00Z")));

        assertThat(result.objectives())
                .containsEntry(PhenotypeFitnessScorer.NON_EMPTY_REALIZATION_GATE.canonical(), 0.0);
        assertThat(result.decision()).isEqualTo(DISCARD);
    }

    @Test
    void scoresParsimonyFromRealizedDiffSizeAgainstBounds() {
        var tight = scorer(new RealizationSummary(1, 8), 80);
        var sprawling = scorer(new RealizationSummary(1, 72), 80);

        var evidence = new EvaluationEvidence(
                List.of(passed("build", "ok"), passed("publish-guard", "ok")),
                List.of(),
                Instant.parse("2026-07-28T00:00:00Z"));

        assertThat(tight.score(CANDIDATE, evidence).objectives())
                .containsEntry("subject.objective.parsimony", 0.9);
        // 1.0 - 72.0/80.0 is not exactly 0.1 in double arithmetic; 72.0/80.0 rounds to the nearest
        // double for 0.9, and 1.0 minus that is 0.09999999999999998, not 0.1.
        assertThat(sprawling.score(CANDIDATE, evidence).objectives())
                .containsEntry("subject.objective.parsimony", 0.09999999999999998);
        assertThat(tight.score(CANDIDATE, evidence).fitnessScore().rawMagnitude())
                .isGreaterThan(sprawling.score(CANDIDATE, evidence).fitnessScore().rawMagnitude());
    }

    @Test
    void scoresCostLatencyFromTheWorstBenchmarkAgainstItsBudget() {
        var scorer = new PhenotypeBridgeScorer(
                candidate -> new RealizationSummary(1, 8),
                new ScoringConfig(Set.of("publish-guard"), 80, Map.of("publish-latency", 50.0)));

        var result = scorer.score(CANDIDATE, new EvaluationEvidence(
                List.of(passed("build", "ok"), passed("publish-guard", "ok")),
                List.of(BenchmarkEvidence.measurement("publish-latency", 100.0, "ms")),
                Instant.parse("2026-07-28T00:00:00Z")));

        assertThat(result.objectives()).containsEntry("subject.objective.cost_latency_budget", 0.5);
    }

    @Test
    void doesNotTreatCandidateOutputContainingTimeoutWordsAsAnUnreliableCheck() {
        var scorer = scorer(new RealizationSummary(1, 8), 80);

        var result = scorer.score(CANDIDATE, new EvaluationEvidence(
                List.of(passed("publish-guard", "exit=0 output=timed out is mentioned here")),
                List.of(),
                Instant.parse("2026-07-28T00:00:00Z")));

        assertThat(result.objectives())
                .containsEntry("subject.objective.reliability", 1.0);
    }

    @Test
    void scoresStructuredTimeoutAsUnreliableAndDiscardsTheCandidate() {
        var scorer = scorer(new RealizationSummary(1, 8), 80);

        var result = scorer.score(CANDIDATE, new EvaluationEvidence(
                List.of(timedOut("publish-guard", "timed out after PT50MS")),
                List.of(),
                Instant.parse("2026-07-28T00:00:00Z")));

        assertThat(result.objectives()).containsEntry("subject.objective.reliability", 0.0);
        assertThat(result.decision()).isEqualTo(DISCARD);
    }

    @Test
    void heldOutResultsRankButDoNotDecide() {
        var scorer = heldOutScorer(new RealizationSummary(1, 8));
        var failed = scorer.score(CANDIDATE, evidence(passed("publish-guard", "ok"), failed("hold", "fail")));
        var passed = scorer.score(CANDIDATE, evidence(passed("publish-guard", "ok"), passed("hold", "ok")));
        assertThat(failed.decision()).isEqualTo(PROMOTE);
        assertThat(passed.decision()).isEqualTo(PROMOTE);
        assertThat(failed.fitnessScore().rawMagnitude()).isLessThan(failed.promotionScore());
        assertThat(passed.fitnessScore().rawMagnitude()).isGreaterThan(failed.fitnessScore().rawMagnitude());
    }

    @Test
    void heldOutTimeoutDoesNotAffectPromotionButRequiredTimeoutDoes() {
        var scorer = heldOutScorer(new RealizationSummary(1, 8));
        var held = scorer.score(CANDIDATE, evidence(passed("publish-guard", "ok"), timedOut("hold", "timeout")));
        var required = scorer.score(CANDIDATE, evidence(timedOut("publish-guard", "timeout"), passed("hold", "ok")));
        assertThat(held.decision()).isEqualTo(PROMOTE);
        assertThat(required.decision()).isEqualTo(DISCARD);
    }

    @Test
    void noHeldOutKeepsTheSamePromotionAndFitnessScore() {
        var result = scorer(new RealizationSummary(1, 8), 80).score(CANDIDATE,
                evidence(passed("publish-guard", "ok")));
        assertThat(result.promotionScore()).isEqualByComparingTo(result.fitnessScore().rawMagnitude());
    }

    @Test
    void heldOutPassCannotOvercomeGatesOrLowPromotionScore() {
        var checks = evidence(failed("build", "fail"), passed("publish-guard", "ok"), passed("hold", "ok"));
        assertThat(heldOutScorer(new RealizationSummary(1, 8)).score(CANDIDATE, checks).decision()).isEqualTo(DISCARD);
        var lowScorer = new PhenotypeBridgeScorer(candidate -> new RealizationSummary(1, 80),
                new ScoringConfig(Set.of("publish-guard"), 80, Map.of("latency", 50.0), Set.of(), 1, Set.of("hold")));
        var low = lowScorer.score(CANDIDATE, new EvaluationEvidence(
                List.of(passed("publish-guard", "ok"), passed("hold", "ok")),
                List.of(BenchmarkEvidence.measurement("latency", 100.0, "ms")), Instant.EPOCH));
        assertThat(low.promotionScore()).isLessThan(java.math.BigDecimal.valueOf(0.80));
        assertThat(low.decision()).isEqualTo(DISCARD);
    }

    private static PhenotypeBridgeScorer heldOutScorer(RealizationSummary summary) {
        return new PhenotypeBridgeScorer(candidate -> summary,
                new ScoringConfig(Set.of("publish-guard"), 80, Map.of(), Set.of(), 1, Set.of("hold")));
    }

    private static EvaluationEvidence evidence(com.dreamthought.saaa.domain.CheckEvidence... checks) {
        return new EvaluationEvidence(List.of(checks), List.of(), Instant.EPOCH);
    }

    private static PhenotypeBridgeScorer scorer(RealizationSummary summary, int maxLinesChanged) {
        return new PhenotypeBridgeScorer(
                candidate -> summary,
                new ScoringConfig(Set.of("publish-guard"), maxLinesChanged, Map.of()));
    }
    /**
     * CHG-019 replaces CHG-014's S9. That test asserted the gap RISK-002 described: the wired port
     * could not carry a contract, so a declared gate could never be enforced on a live run. This
     * change removes the gap, so the assertion is inverted rather than deleted — deleting it would
     * quietly remove the only thing that made the property visible, at the moment it changed shape.
     *
     * <p>What is pinned now is the opposite property: the port carries the contract, and a contract
     * supplied through it reaches scoring rather than being dropped.
     */
    @Test
    void theWiredPortCarriesTheContractToScoring() {
        var abstractMethods = java.util.Arrays.stream(FitnessScorer.class.getMethods())
                .filter(method -> java.lang.reflect.Modifier.isAbstract(method.getModifiers()))
                .toList();

        assertThat(abstractMethods).hasSize(1);
        assertThat(abstractMethods.get(0).getParameterTypes())
                .as("a contract can now reach the scorer through the wired port")
                .containsExactly(Candidate.class, EvaluationEvidence.class, java.util.Optional.class);

        var contract = ContractFixture.declaring("publish_guard");
        var scored = scorer(new RealizationSummary(1, 8), 80).score(CANDIDATE, new EvaluationEvidence(
                List.of(passed("build", "ok"), passed("publish-guard", "ok"), passed("publish_guard", "ok")),
                List.of(),
                Instant.parse("2026-07-28T00:00:00Z")), java.util.Optional.of(contract));

        // containsKey is not enough: the scorer writes a key for every declared id whatever the
        // outcome, so a bridge that dropped the resolved evidence would still produce the key, with
        // a failing value. The value is what proves the evidence was actually resolved.
        assertThat(scored.objectives())
                .as("the declared evidence resolved to the passing check of that name")
                .containsEntry(FitnessSignalId.invariant("publish_guard").canonical(), 1.0);
        assertThat(scored.decision())
                .as("a candidate whose declared evidence passed is not discarded by that gate")
                .isEqualTo(com.dreamthought.saaa.domain.FitnessDecision.PROMOTE);
    }

    /**
     * CHG-016. A multi-result benchmark definition renames its evidence, so an exact-name budget
     * lookup would skip every result and leave cost_latency_budget at 1.0 for a run the caller
     * believed it had budgeted.
     */
    @Test
    void appliesADefinitionsBudgetToEveryResultDerivedFromIt() {
        var scorer = new PhenotypeBridgeScorer(
                candidate -> new RealizationSummary(1, 8),
                new ScoringConfig(Set.of("publish-guard"), 80, Map.of("publish", 10.0)));

        var result = scorer.score(CANDIDATE, new EvaluationEvidence(
                List.of(passed("build", "ok"), passed("publish-guard", "ok")),
                List.of(
                        // Gating result first: a last-wins bug would then return 1.0 and fail.
                        BenchmarkEvidence.measurement("publish:com.example.SlowBenchmark", 40.0, "ms"),
                        BenchmarkEvidence.measurement("publish:com.example.FastBenchmark", 5.0, "ms")),
                Instant.parse("2026-07-28T00:00:00Z")));

        assertThat(result.objectives())
                .as("the worst matched result gates whatever the order: 10/40 = 0.25, not 1.0")
                .containsEntry("subject.objective.cost_latency_budget", 0.25);
    }

}
