package com.dreamthought.saaa.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.dreamthought.saaa.domain.Candidate;
import com.dreamthought.saaa.domain.EvaluationEvidence;
import com.dreamthought.saaa.domain.FitnessDecision;
import com.dreamthought.saaa.domain.FitnessResult;
import com.dreamthought.saaa.domain.FitnessScore;
import com.dreamthought.saaa.domain.RankedGeneration;
import com.dreamthought.saaa.domain.UnevaluatedCandidate;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class ConsoleReporterTest {
    /** Any scoring context; this test asserts rendering, not comparability. */
    private static final com.dreamthought.saaa.domain.ScoringContext TEST_SCORING_CONTEXT =
            new com.dreamthought.saaa.domain.ScoringContext(
                    java.util.List.of(new com.dreamthought.saaa.domain.FitnessObjective("o", 1.0)),
                    java.util.Set.of(), java.util.Set.of(), 0.80,
                    java.util.Set.of("case"), 80, java.util.Map.of());

    @Test
    void roundsRawMagnitudeOnlyWhenRenderingTheConsoleReport() {
        var output = new StringWriter();
        var reporter = new ConsoleReporter(new PrintWriter(output));
        var result = new FitnessResult(
                new Candidate("candidate-1", "mutation-1", "candidate/1", Path.of("/tmp/candidate"), "abc123"),
                new EvaluationEvidence(List.of(), List.of(), Instant.EPOCH), Map.of(),
                new FitnessScore(new BigDecimal("0.5949"), FitnessDecision.DISCARD),
                TEST_SCORING_CONTEXT);

        reporter.scored(result);

        assertThat(output.toString()).isEqualTo("  score      0.59\n  DISCARD\n");
        assertThat(result.fitnessScore().rawMagnitude()).isEqualByComparingTo("0.5949");
    }
    @Test
    void showsThePromotionScoreWhenItDiffers() {
        var output = new StringWriter();
        var reporter = new ConsoleReporter(new PrintWriter(output));
        var result = new FitnessResult(
                new Candidate("candidate-1", "mutation-1", "candidate/1", Path.of("/tmp/candidate"), "abc123"),
                new EvaluationEvidence(List.of(), List.of(), Instant.EPOCH), Map.of(),
                new FitnessScore(new BigDecimal("0.71"), FitnessDecision.PROMOTE),
                TEST_SCORING_CONTEXT, new BigDecimal("0.99"));
        reporter.scored(result);
        assertThat(output.toString()).isEqualTo("  score      0.71  ranks; promotion 0.99 >= 0.80 decides\n  PROMOTE\n");
    }

    @Test
    void explainsGateFailureAndRoundsDownBelowTheThreshold() {
        var output = new StringWriter();
        var reporter = new ConsoleReporter(new PrintWriter(output));
        var candidate = new Candidate("candidate-1", "mutation-1", "candidate/1", Path.of("/tmp/candidate"), "abc123");
        var evidence = new EvaluationEvidence(List.of(), List.of(), Instant.EPOCH);
        reporter.scored(new FitnessResult(candidate, evidence, Map.of(),
                new FitnessScore(new BigDecimal("0.71"), FitnessDecision.DISCARD), TEST_SCORING_CONTEXT,
                new BigDecimal("0.99")));
        reporter.scored(new FitnessResult(candidate, evidence, Map.of(),
                new FitnessScore(new BigDecimal("0.71"), FitnessDecision.DISCARD), TEST_SCORING_CONTEXT,
                new BigDecimal("0.7975")));
        assertThat(output.toString()).isEqualTo("  score      0.71  ranks; promotion 0.99 >= 0.80 decides, but a gate failed\n"
                + "  DISCARD\n  score      0.71  ranks; promotion 0.79 < 0.80 decides\n  DISCARD\n");
    }

    /**
     * S7. The generation summary is what a person running {@code --candidates} actually sees, and it
     * has to carry the four things the ranking is for: the order, the winner, how many of N produced
     * evidence, and the spread. The spread is there because ADR-0002 names "population ships but
     * ranking is not measurably useful" as a revisit trigger, and a run whose candidates all land on
     * the same score is that trigger firing rather than a detail worth omitting.
     *
     * <p>The discarded candidate has the higher magnitude on purpose: it must appear below the
     * promoted one and it must not be named as the winner.
     */
    @Test
    void reportsTheGenerationOrderWinnerEvidenceCountAndSpread() {
        var output = new StringWriter();
        var reporter = new ConsoleReporter(new PrintWriter(output));
        var promoted = result("candidate-20261011T103000.123-utc-run-identifier-c1", "0.81",
                FitnessDecision.PROMOTE);
        var discarded = result("candidate-run-c2", "0.95", FitnessDecision.DISCARD);
        var generation = new RankedGeneration(
                List.of(promoted, discarded),
                List.of(new UnevaluatedCandidate("attempt-3-of-3", "IllegalStateException: no worktree")));

        reporter.generationRanked(generation);

        var lines = output.toString().lines().toList();
        assertThat(lines).containsExactly(
                "  generation 2 of 3 candidates produced evidence",
                "  rank 1     candidate-20261011T103000.123-utc-run-identifier-c1 0.81  PROMOTE",
                "  rank 2     candidate-run-c2                                    0.95  DISCARD",
                "  no evidence attempt-3-of-3  IllegalStateException: no worktree",
                "  spread     0.14",
                "  winner     candidate-20261011T103000.123-utc-run-identifier-c1");
        assertThat(lines.get(1).indexOf("0.81"))
                .isEqualTo(lines.get(2).indexOf("0.95"));
    }

    @Test
    void distinguishesRankedCandidatesFromDuplicatesAndAlignsTheirLabels() {
        var output = new StringWriter();
        var reporter = new ConsoleReporter(new PrintWriter(output));
        reporter.generationRanked(new RankedGeneration(
                List.of(result("first", "0.9", FitnessDecision.PROMOTE)),
                List.of(new UnevaluatedCandidate("failed", "no worktree")),
                List.of(new com.dreamthought.saaa.domain.DuplicateCandidate("second", "first", com.dreamthought.saaa.domain.DuplicateCandidate.MatchKind.EXACT))));

        assertThat(output.toString().lines()).contains(
                "  generation 3 candidates: 1 ranked, 1 duplicates, 1 without evidence",
                "  duplicate   second  realised the same files as first (exact); not ranked",
                "  no evidence failed  no worktree");
    }

    /** CHG-031. The no-evidence line names what a rejected attempt cost, and only when known. */
    @Test
    void theNoEvidenceLineShowsWhatARejectedAttemptCostWhenKnown() {
        var output = new StringWriter();
        var reporter = new ConsoleReporter(new PrintWriter(output));
        var spent = new com.dreamthought.saaa.domain.AgentUsage(
                java.util.OptionalLong.of(202), java.util.OptionalLong.of(22),
                java.util.Optional.empty(), java.util.OptionalLong.empty(), java.util.OptionalInt.empty(),
                java.util.Optional.of(new com.dreamthought.saaa.domain.PriceIdentity("prov", "mod")));

        reporter.generationRanked(new RankedGeneration(
                List.of(),
                List.of(new UnevaluatedCandidate("attempt-1-of-2", "rejected", java.util.Optional.of(spent)),
                        new UnevaluatedCandidate("attempt-2-of-2", "transport"))));

        assertThat(output.toString().lines().toList())
                .contains("  no evidence attempt-1-of-2  rejected (usage prov / mod; input tokens 202; "
                        + "output tokens 22)")
                .contains("  no evidence attempt-2-of-2  transport");
    }

    /**
     * S4. Ranking selects among the candidates the gates promoted; it is not a second opinion on the
     * gates. A generation where nothing promoted must say so rather than name its best discard,
     * because printing a winner there would move the deciding step out of fixed code and into
     * whoever reads the transcript.
     */
    @Test
    void namesNoWinnerWhenNothingInTheGenerationPromoted() {
        var output = new StringWriter();
        var reporter = new ConsoleReporter(new PrintWriter(output));
        var generation = new RankedGeneration(
                List.of(result("candidate-run-c1", "0.79", FitnessDecision.DISCARD)), List.of());

        reporter.generationRanked(generation);

        assertThat(output.toString()).contains("  winner     none promoted");
    }

    private static FitnessResult result(String candidateId, String magnitude, FitnessDecision decision) {
        return new FitnessResult(
                new Candidate(candidateId, "mutation-1", "candidate/1", Path.of("/tmp/" + candidateId), "abc123"),
                new EvaluationEvidence(List.of(), List.of(), Instant.EPOCH), Map.of(),
                new FitnessScore(new BigDecimal(magnitude), decision),
                TEST_SCORING_CONTEXT);
    }
}
