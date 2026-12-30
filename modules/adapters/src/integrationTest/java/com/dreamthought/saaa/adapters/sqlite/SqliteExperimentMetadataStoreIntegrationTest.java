package com.dreamthought.saaa.adapters.sqlite;

import static com.dreamthought.saaa.domain.FitnessDecision.DISCARD;
import static org.assertj.core.api.Assertions.assertThat;

import com.dreamthought.saaa.domain.AgentUsage;
import com.dreamthought.saaa.domain.BenchmarkEvidence;
import com.dreamthought.saaa.domain.Candidate;
import com.dreamthought.saaa.domain.CheckEvidence;
import com.dreamthought.saaa.domain.EvaluationEvidence;
import com.dreamthought.saaa.domain.FitnessResult;
import com.dreamthought.saaa.domain.FitnessScore;
import com.dreamthought.saaa.domain.PriceIdentity;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class SqliteExperimentMetadataStoreIntegrationTest {
    @TempDir
    private Path tempDir;

    @Test
    void migrationEightLeavesOldScoresNullAndMarksOldDuplicatesExact() throws SQLException {
        Path database = tempDir.resolve("old.sqlite");
        var store = new SqliteExperimentMetadataStore(database);
        var old = scored("old", 0.81, com.dreamthought.saaa.domain.FitnessDecision.PROMOTE);
        store.recordFitness(old);
        store.recordFitness(scored("old-repeat", 0.81, com.dreamthought.saaa.domain.FitnessDecision.PROMOTE));
        store.recordGeneration(new com.dreamthought.saaa.domain.GenerationRecord("old-run",
                new com.dreamthought.saaa.domain.RankedGeneration(List.of(old), List.of(), List.of(
                        new com.dreamthought.saaa.domain.DuplicateCandidate("old-repeat", "old",
                                com.dreamthought.saaa.domain.DuplicateCandidate.MatchKind.TIDIED))),
                Instant.EPOCH));
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database);
             var statement = connection.createStatement()) {
            statement.execute("alter table fitness_results drop column promotion_score");
            statement.execute("alter table generation_duplicates drop column match_kind");
            statement.execute("delete from schema_migrations where version = 8");
        }
        new SqliteExperimentMetadataStore(database);
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database)) {
            assertThat(singleText(connection,
                    "select decision from fitness_results where candidate_id = ? and promotion_score is null", "old"))
                    .isEqualTo("PROMOTE");
            assertThat(singleDouble(connection, "select raw_magnitude from fitness_results where candidate_id = ?", "old"))
                    .isEqualTo(0.81);
            // Recorded as tidied above, then the column was dropped: the backfill, not the old value, says exact.
            assertThat(singleText(connection,
                    "select match_kind from generation_duplicates where candidate_id = ?", "old-repeat"))
                    .isEqualTo("exact");
        }
    }

    /** CHG-032 S3: migrate existing ledgers and record duplicate links without recounting usage. */
    @Test
    void recordsEachDuplicateAndTheCandidateItRepeats() throws Exception {
        Path database = tempDir.resolve("duplicates.sqlite");
        var store = new SqliteExperimentMetadataStore(database);
        var first = scored("candidate-first", 0.81, com.dreamthought.saaa.domain.FitnessDecision.PROMOTE);
        var second = scored("candidate-z-second", 0.99, com.dreamthought.saaa.domain.FitnessDecision.PROMOTE);
        var third = scored("candidate-a-third", 0.95, com.dreamthought.saaa.domain.FitnessDecision.PROMOTE);
        for (var result : List.of(first, second, third)) {
            store.recordFitness(result);
            store.recordUsage(result.candidate(), new AgentUsage(
                    OptionalLong.of(10), OptionalLong.of(2), Optional.empty(),
                    OptionalLong.empty(), OptionalInt.empty(), Optional.empty()));
        }
        // Reproduce an existing version-five ledger, including candidate fitness and usage.
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath());
             var statement = connection.createStatement()) {
            statement.execute("drop table generation_duplicates");
            statement.execute("alter table fitness_results drop column promotion_score");
            statement.execute("delete from schema_migrations where version in (6, 8)");
        }
        store = new SqliteExperimentMetadataStore(database);
        var generation = new com.dreamthought.saaa.domain.RankedGeneration(
                List.of(first), List.of(), List.of(
                        new com.dreamthought.saaa.domain.DuplicateCandidate("candidate-z-second", "candidate-first",
                                com.dreamthought.saaa.domain.DuplicateCandidate.MatchKind.TIDIED),
                        new com.dreamthought.saaa.domain.DuplicateCandidate("candidate-a-third", "candidate-first", com.dreamthought.saaa.domain.DuplicateCandidate.MatchKind.EXACT)));
        var record = new com.dreamthought.saaa.domain.GenerationRecord("duplicate-run", generation, Instant.EPOCH);
        store.recordGeneration(record);
        // Reopening and recording again exercises migration idempotence and child-row replacement.
        store = new SqliteExperimentMetadataStore(database);
        store.recordGeneration(record);
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath())) {
            assertThat(count(connection, "generation_duplicates")).isEqualTo(2);
            assertThat(singleText(connection,
                    "select match_kind from generation_duplicates where candidate_id = ?", "candidate-z-second"))
                    .isEqualTo("tidied");
            assertThat(singleText(connection,
                    "select match_kind from generation_duplicates where candidate_id = ?", "candidate-a-third"))
                    .isEqualTo("exact");
            Path journal = tempDir.resolve("journal.md");
            new com.dreamthought.saaa.adapters.journal.JournalReporter(journal, java.time.Clock.systemUTC())
                    .generationRanked(generation);
            assertThat(java.nio.file.Files.readString(journal))
                    .contains("candidate-z-second  realised the same files as candidate-first (tidied); not ranked",
                            "candidate-a-third  realised the same files as candidate-first (exact); not ranked");
            assertThat(singleText(connection, """
                    select group_concat(position || ':' || candidate_id, ',') from (
                      select position, candidate_id from generation_duplicates
                        where run_id = 'duplicate-run' order by position)
                    """))
                    .isEqualTo("1:candidate-z-second,2:candidate-a-third");
            for (String id : List.of("candidate-z-second", "candidate-a-third")) {
                assertThat(singleText(connection,
                        "select run_id || ':' || same_as_candidate_id from generation_duplicates where candidate_id = ?",
                        id)).isEqualTo("duplicate-run:candidate-first");
            }
            assertThat(count(connection, "generation_rankings")).isEqualTo(1);
            assertThat(singleText(connection,
                    "select candidate_id from generation_rankings where run_id = ?", "duplicate-run"))
                    .isEqualTo("candidate-first");
            assertThat(singleText(connection,
                    "select sum(input_tokens) || ':' || sum(output_tokens) from candidate_usage"))
                    .isEqualTo("30:6");
        }
        store.recordGeneration(new com.dreamthought.saaa.domain.GenerationRecord(
                "duplicate-run", new com.dreamthought.saaa.domain.RankedGeneration(List.of(first), List.of()),
                Instant.EPOCH));
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath())) {
            assertThat(count(connection, "generation_duplicates")).isZero();
        }
    }

    /**
     * S5. Usage is a per-candidate audit row: observed fields retain their values while unavailable
     * fields remain SQL NULL. A zero would be a measurement claim, and an unobserved price identity
     * must not turn into a placeholder provider or model.
     */
    @Test
    void aCandidatesUsageIsRecordedWithPriceIdentityAndUnobservedFieldsNull() throws SQLException {
        Path database = tempDir.resolve("experiments.sqlite");
        var store = new SqliteExperimentMetadataStore(database);
        var observed = candidate("candidate-usage-observed");
        var unavailable = candidate("candidate-usage-unavailable");
        store.recordCandidate(observed);
        store.recordCandidate(unavailable);

        store.recordUsage(observed, new AgentUsage(
                OptionalLong.of(101),
                OptionalLong.of(202),
                Optional.empty(),
                OptionalLong.of(303),
                OptionalInt.of(4),
                Optional.of(new PriceIdentity("observed-provider", "observed-model"))));
        store.recordUsage(unavailable, AgentUsage.none());

        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath())) {
            assertThat(count(connection, "schema_migrations")).isEqualTo(8);
            assertThat(singleText(connection,
                    "select provider || ':' || model || ':' || input_tokens || ':' || output_tokens"
                            + " || ':' || coalesce(credits_consumed, 'null') || ':' || wall_clock_millis || ':' || retries"
                            + " from candidate_usage where candidate_id = ?",
                    observed.id()))
                    .isEqualTo("observed-provider:observed-model:101:202:null:303:4");
            assertThat(singleText(connection,
                    "select coalesce(provider, 'null') || ':' || coalesce(model, 'null') || ':'"
                            + " || coalesce(cast(input_tokens as text), 'null') || ':'"
                            + " || coalesce(cast(output_tokens as text), 'null') || ':'"
                            + " || coalesce(credits_consumed, 'null') || ':'"
                            + " || coalesce(cast(wall_clock_millis as text), 'null') || ':'"
                            + " || coalesce(cast(retries as text), 'null') from candidate_usage where candidate_id = ?",
                    unavailable.id()))
                    .isEqualTo("null:null:null:null:null:null:null");
        }
    }

    /** RISK-007: credits are money, so their exact decimal representation is the record. */
    @Test
    void aCandidatesCreditsRoundTripAsExactDecimalText() throws SQLException {
        Path database = tempDir.resolve("experiments.sqlite");
        var store = new SqliteExperimentMetadataStore(database);
        var candidate = candidate("candidate-usage-credits");
        store.recordCandidate(candidate);

        store.recordUsage(candidate, new AgentUsage(
                OptionalLong.empty(),
                OptionalLong.empty(),
                Optional.of(new BigDecimal("0.10000000000000000001")),
                OptionalLong.empty(),
                OptionalInt.empty(),
                Optional.empty()));

        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath())) {
            assertThat(singleText(connection,
                    "select credits_consumed from candidate_usage where candidate_id = ?", candidate.id()))
                    .isEqualTo("0.10000000000000000001");
            assertThat(singleText(connection,
                    "select typeof(credits_consumed) from candidate_usage where candidate_id = ?", candidate.id()))
                    .isEqualTo("text");
        }
    }

    @Test
    void recordsCandidateFitnessAndEvaluationEvidence() throws SQLException {
        Path database = tempDir.resolve("experiments.sqlite");
        var store = new SqliteExperimentMetadataStore(database);
        var candidate = new Candidate(
                "candidate-mut-001",
                "mut-001",
                "candidate/baseline-mut-001",
                Path.of(".worktrees/candidate-baseline-mut-001"),
                "0123456789abcdef0123456789abcdef01234567"
        );
        var evidence = new EvaluationEvidence(
                List.of(
                        CheckEvidence.passed("unit-tests", "all tests passed"),
                        CheckEvidence.failed("architecture-boundary", "provider leak detected")
                ),
                List.of(BenchmarkEvidence.measurement("sample-throughput", 42.0, "ops/s")),
                Instant.parse("2026-07-27T00:00:00Z")
        );
        var result = new FitnessResult(
                candidate,
                evidence,
                Map.of("correctness", 0.0, "throughput", 0.4),
                FitnessScore.of(0.2, DISCARD),
                new com.dreamthought.saaa.domain.ScoringContext(
                        List.of(new com.dreamthought.saaa.domain.FitnessObjective("o", 1.0)),
                        java.util.Set.of(), java.util.Set.of(), 0.80,
                        java.util.Set.of("case"), 80, java.util.Map.of())
        );

        store.recordCandidate(candidate);
        store.recordFitness(result);
        store.recordCandidate(candidate);

        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath())) {
            assertThat(count(connection, "schema_migrations")).isEqualTo(8);
            assertThat(singleText(connection, "select branch_name from candidates where id = ?", candidate.id()))
                    .isEqualTo(candidate.branchName());
            assertThat(singleText(connection, "select decision from fitness_results where candidate_id = ?", candidate.id()))
                    .isEqualTo("DISCARD");
            assertThat(singleDouble(connection, "select raw_magnitude from fitness_results where candidate_id = ?", candidate.id()))
                    .isEqualTo(0.2);
            assertThat(singleText(
                    connection,
                    "select value from fitness_objectives where candidate_id = ? and name = ?",
                    candidate.id(),
                    "throughput"
            )).isEqualTo("0.4");
            assertThat(singleText(
                    connection,
                    "select status from evaluation_checks where candidate_id = ? and position = ?",
                    candidate.id(),
                    "1"
            )).isEqualTo("FAILED");
            assertThat(singleText(
                    connection,
                    "select unit from evaluation_benchmarks where candidate_id = ? and position = ?",
                    candidate.id(),
                    "0"
            )).isEqualTo("ops/s");
        }
    }

    /**
     * fitness_results is the third durable surface: leaving the fingerprint out of it would
     * persist magnitudes with no record of what they were measured against. Independent review
     * caught this surface keeping the old four-column shape while the other two carried it.
     */
    @Test
    void theScoringFingerprintIsPersistedBesideTheRawMagnitude() throws SQLException {
        Path database = tempDir.resolve("experiments.sqlite");
        var store = new SqliteExperimentMetadataStore(database);
        var candidate = new Candidate(
                "candidate-1", "mut-1", "candidate/mut-1",
                Path.of(".worktrees/candidate-1"), "abc1234");
        var evidence = new EvaluationEvidence(List.of(), List.of(), Instant.parse("2026-08-24T00:00:00Z"));
        var result = new FitnessResult(candidate, evidence, Map.of(),
                FitnessScore.of(0.5, DISCARD),
                new com.dreamthought.saaa.domain.ScoringContext(
                        List.of(new com.dreamthought.saaa.domain.FitnessObjective("o", 1.0)),
                        java.util.Set.of("held_out_x"), java.util.Set.of(), 0.80,
                        java.util.Set.of("case"), 80, java.util.Map.of()), java.math.BigDecimal.valueOf(0.5));

        store.recordFitness(result);

        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath())) {
            assertThat(singleText(connection,
                    "select scoring_fingerprint from fitness_results where candidate_id = ?",
                    candidate.id()))
                    .isEqualTo(result.scoringFingerprint());
        }
    }

    /**
     * S7. A generation has to leave a record, or the selection it made is unreproducible: the point
     * of a total order is that a later reader can check it rather than trust it.
     *
     * <p>Five things are asserted because each answers a question the row otherwise leaves open — the
     * order, the winner, the shared fingerprint, how many of N produced evidence, and the spread. The
     * spread is the one that looks like an extra and is not: ADR-0002 names "population ships but
     * ranking is not measurably useful" as a revisit trigger, and without the spread in the record
     * that question can only be answered by impression.
     */
    @Test
    void recordsAGenerationsRankingWinnerFingerprintEvidenceCountAndSpread() throws SQLException {
        Path database = tempDir.resolve("experiments.sqlite");
        var store = new SqliteExperimentMetadataStore(database);
        var promoted = scored("candidate-run-c1", 0.90, com.dreamthought.saaa.domain.FitnessDecision.PROMOTE);
        var discarded = scored("candidate-run-c2", 0.95, DISCARD);
        store.recordFitness(promoted);
        store.recordFitness(discarded);
        var generation = new com.dreamthought.saaa.domain.RankedGeneration(
                List.of(promoted, discarded),
                List.of(new com.dreamthought.saaa.domain.UnevaluatedCandidate(
                        "attempt-3-of-3", "IllegalStateException: worktree already exists")));

        store.recordGeneration(new com.dreamthought.saaa.domain.GenerationRecord(
                "run-1", generation, Instant.parse("2026-09-06T00:00:00Z")));

        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath())) {
            assertThat(singleText(connection,
                    "select winner_candidate_id from generations where run_id = ?", "run-1"))
                    .as("the winner is the promoted candidate, not the higher magnitude")
                    .isEqualTo("candidate-run-c1");
            assertThat(singleText(connection,
                    "select evaluated_count || ' of ' || requested_count from generations where run_id = ?",
                    "run-1"))
                    .as("a generation that ranked two of three must say three")
                    .isEqualTo("2 of 3");
            assertThat(singleText(connection,
                    "select scoring_fingerprint from generations where run_id = ?", "run-1"))
                    .isEqualTo(promoted.scoringFingerprint());
            assertThat(singleDouble(connection,
                    "select spread from generations where run_id = ?", "run-1"))
                    .isEqualTo(0.05, org.assertj.core.data.Offset.offset(1e-9));
            assertThat(singleText(connection,
                    "select group_concat(candidate_id, ',') from ("
                            + "select candidate_id from generation_rankings where run_id = ? order by position)",
                    "run-1"))
                    .as("the recorded order is the ranking, best first")
                    .isEqualTo("candidate-run-c1,candidate-run-c2");
            assertThat(singleText(connection,
                    "select reason from generation_unevaluated where run_id = ? and position = 1", "run-1"))
                    .as("absent evidence is recorded, never a candidate quietly dropped")
                    .contains("worktree already exists");
        }
    }

    /**
     * CHG-031 S2. An attempt that failed before the model answered has no usage, and its row says
     * so with NULL in every usage column. An attempt that did answer keeps its figures. Both are in
     * one generation so a write that zeroed the first or copied the second into it would fail.
     */
    @Test
    void anAttemptThatFailedBeforeTheModelAnsweredRecordsNoUsage() throws SQLException {
        Path database = tempDir.resolve("experiments.sqlite");
        var store = new SqliteExperimentMetadataStore(database);
        var spent = new AgentUsage(
                OptionalLong.of(202), OptionalLong.of(22), Optional.of(new java.math.BigDecimal("0.000123")),
                OptionalLong.of(7), OptionalInt.of(2), Optional.of(new PriceIdentity("openai-compatible", "m-2")));
        var generation = new com.dreamthought.saaa.domain.RankedGeneration(
                List.of(),
                List.of(
                        new com.dreamthought.saaa.domain.UnevaluatedCandidate(
                                "attempt-1-of-2", "IllegalStateException: transport error"),
                        new com.dreamthought.saaa.domain.UnevaluatedCandidate(
                                "attempt-2-of-2", "IllegalStateException: scope rejected",
                                Optional.of(spent))));

        store.recordGeneration(new com.dreamthought.saaa.domain.GenerationRecord(
                "run-usage", generation, Instant.parse("2026-11-07T00:00:00Z")));

        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath())) {
            assertThat(singleText(connection, """
                    select coalesce(provider, 'null') || ',' || coalesce(model, 'null') || ','
                      || coalesce(cast(input_tokens as text), 'null') || ','
                      || coalesce(cast(output_tokens as text), 'null') || ','
                      || coalesce(credits_consumed, 'null') || ','
                      || coalesce(cast(wall_clock_millis as text), 'null') || ','
                      || coalesce(cast(retries as text), 'null')
                    from generation_unevaluated where run_id = ? and position = 1
                    """, "run-usage"))
                    .as("absence is NULL, never zero")
                    .isEqualTo("null,null,null,null,null,null,null");
            assertThat(singleText(connection, """
                    select provider || ',' || model || ',' || input_tokens || ',' || output_tokens || ','
                      || credits_consumed || ',' || wall_clock_millis || ',' || retries
                    from generation_unevaluated where run_id = ? and position = 2
                    """, "run-usage"))
                    .as("credits as exact text, retries and wall clock in their own columns")
                    .isEqualTo("openai-compatible,m-2,202,22,0.000123,7,2");
        }
    }

    /** A database made before CHG-031 gains the usage columns on open and keeps its rows. */
    @Test
    void aDatabaseFromBeforeTheUsageColumnsKeepsItsUnevaluatedRowsAndGainsThem() throws SQLException {
        Path database = tempDir.resolve("experiments.sqlite");
        new SqliteExperimentMetadataStore(database);
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath());
             var statement = connection.createStatement()) {
            statement.execute("alter table generation_unevaluated rename to generation_unevaluated_new");
            statement.execute("""
                    create table generation_unevaluated (
                      run_id text not null, position integer not null,
                      candidate_reference text not null, reason text not null,
                      primary key (run_id, position))
                    """);
            statement.execute("drop table generation_unevaluated_new");
            statement.execute("insert into generation_unevaluated values ('old-run', 1, 'attempt-1-of-1', 'old')");
            statement.execute("delete from schema_migrations where version = 5");
        }

        new SqliteExperimentMetadataStore(database);

        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath())) {
            assertThat(singleText(connection,
                    "select reason || ',' || coalesce(model, 'null') from generation_unevaluated "
                            + "where run_id = ?", "old-run"))
                    .isEqualTo("old,null");
        }
    }

    /**
     * A generation where nothing produced evidence has no fingerprint and no spread, and the record
     * says so rather than writing a zero. A zero spread means "every candidate scored the same",
     * which is a finding; an absent one means there was nothing to measure.
     */
    @Test
    void aGenerationThatProducedNoEvidenceRecordsNoFingerprintAndNoSpread() throws SQLException {
        Path database = tempDir.resolve("experiments.sqlite");
        var store = new SqliteExperimentMetadataStore(database);
        var generation = new com.dreamthought.saaa.domain.RankedGeneration(
                List.of(),
                List.of(new com.dreamthought.saaa.domain.UnevaluatedCandidate("attempt-1-of-1", "no worktree")));

        store.recordGeneration(new com.dreamthought.saaa.domain.GenerationRecord(
                "run-empty", generation, Instant.parse("2026-09-06T00:00:00Z")));

        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath())) {
            assertThat(singleText(connection,
                    "select coalesce(scoring_fingerprint, 'null') from generations where run_id = ?",
                    "run-empty")).isEqualTo("null");
            assertThat(singleText(connection,
                    "select coalesce(cast(spread as text), 'null') from generations where run_id = ?",
                    "run-empty")).isEqualTo("null");
            assertThat(singleText(connection,
                    "select coalesce(winner_candidate_id, 'null') from generations where run_id = ?",
                    "run-empty")).isEqualTo("null");
        }
    }

    /**
     * S4 at the durable surface, and the case that separates "the winner" from "the top of the
     * ranking". They are the same candidate whenever anything promoted, because FitnessScore orders
     * decision-first, so a generation with a promotion cannot tell the two apart. Only a generation
     * where every candidate was discarded can, and without it the ledger could record its best
     * discard as a winner and every other test would still pass.
     *
     * <p>This was found by mutation, not by reading: recording {@code ranked().get(0)} instead of
     * {@code winner()} broke nothing until this test existed.
     */
    @Test
    void aGenerationWhereEveryCandidateWasDiscardedRecordsNoWinner() throws SQLException {
        Path database = tempDir.resolve("experiments.sqlite");
        var store = new SqliteExperimentMetadataStore(database);
        var better = scored("candidate-run-c1", 0.79, DISCARD);
        var worse = scored("candidate-run-c2", 0.40, DISCARD);
        store.recordFitness(better);
        store.recordFitness(worse);

        store.recordGeneration(new com.dreamthought.saaa.domain.GenerationRecord(
                "run-discarded",
                new com.dreamthought.saaa.domain.RankedGeneration(List.of(better, worse), List.of()),
                Instant.parse("2026-09-06T00:00:00Z")));

        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath())) {
            assertThat(singleText(connection,
                    "select coalesce(winner_candidate_id, 'none') from generations where run_id = ?",
                    "run-discarded"))
                    .as("ranking selects among promotions; it is not a second opinion on the gates")
                    .isEqualTo("none");
            assertThat(singleText(connection,
                    "select candidate_id from generation_rankings where run_id = ? and position = 1",
                    "run-discarded"))
                    .as("the order is still recorded, so a near miss stays distinguishable from a total miss")
                    .isEqualTo("candidate-run-c1");
        }
    }

    private static FitnessResult scored(
            String candidateId, double magnitude, com.dreamthought.saaa.domain.FitnessDecision decision) {
        return new FitnessResult(
                new Candidate(candidateId, "mut-" + candidateId, "candidate/" + candidateId,
                        Path.of(".worktrees", candidateId), "abc1234"),
                new EvaluationEvidence(List.of(), List.of(), Instant.parse("2026-09-06T00:00:00Z")),
                Map.of(),
                FitnessScore.of(magnitude, decision),
                new com.dreamthought.saaa.domain.ScoringContext(
                        List.of(new com.dreamthought.saaa.domain.FitnessObjective("o", 1.0)),
                        java.util.Set.of(), java.util.Set.of(), 0.80,
                        java.util.Set.of("case"), 80, java.util.Map.of()));
    }

    private static Candidate candidate(String candidateId) {
        return new Candidate(
                candidateId,
                "mutation-" + candidateId,
                "candidate/" + candidateId,
                Path.of(".worktrees", candidateId),
                "abc1234");
    }

    private static int count(java.sql.Connection connection, String table) throws SQLException {
        try (var statement = connection.createStatement();
             var resultSet = statement.executeQuery("select count(*) from " + table)) {
            return resultSet.getInt(1);
        }
    }

    private static String singleText(java.sql.Connection connection, String sql, String... values) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                statement.setString(index + 1, values[index]);
            }
            try (var resultSet = statement.executeQuery()) {
                assertThat(resultSet.next()).as(sql).isTrue();
                return resultSet.getString(1);
            }
        }
    }

    private static double singleDouble(java.sql.Connection connection, String sql, String... values) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                statement.setString(index + 1, values[index]);
            }
            try (var resultSet = statement.executeQuery()) {
                assertThat(resultSet.next()).as(sql).isTrue();
                return resultSet.getDouble(1);
            }
        }
    }
}
