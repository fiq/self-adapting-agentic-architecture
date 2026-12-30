package com.dreamthought.saaa.adapters.evolve;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dreamthought.saaa.deterministic.EvolutionReporter;
import com.dreamthought.saaa.deterministic.AgentHarness;
import com.dreamthought.saaa.deterministic.MutationProposer;
import com.dreamthought.saaa.domain.AgentRunResult;
import com.dreamthought.saaa.domain.AgentRunStatus;
import com.dreamthought.saaa.domain.AgentUsage;
import com.dreamthought.saaa.domain.BenchmarkEvidence;
import com.dreamthought.saaa.domain.Mutation;
import com.dreamthought.saaa.domain.MutationScope;
import com.dreamthought.saaa.domain.PriceIdentity;
import com.dreamthought.saaa.domain.RetrievalMode;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class EvolveRunnerTest {
    @Test
    void refusesASealedFolderInsideTheTargetRepository(@TempDir Path root) throws Exception {
        Path repo = Files.createDirectory(root.resolve("repo"));
        git(repo, "init");
        Path checks = Files.createDirectory(repo.resolve("checks"));
        Files.createFile(checks.resolve("check.sh"));
        refuse(repo, checks, "outside the target repository");
        refuse(repo, Files.createSymbolicLink(root.resolve("link"), checks), "outside the target repository");
        refuse(repo, root.resolve("absent"), "sealed folder is missing");
        Path empty = Files.createDirectory(root.resolve("empty"));
        Files.createFile(empty.resolve("_helper.sh"));
        refuse(repo, empty, "no check");
    }

    /**
     * CHG-036 S6 through a real generation: one candidate fails to propose, one realises the same
     * file as another. Only the two ranked candidates are sealed-checked, and the other two are
     * counted as left out. The check logs every workflow it is given, so a duplicate or unevaluated
     * candidate that was checked anyway shows up as an extra line.
     */
    @Test
    void sealedChecksRunOnlyOnRankedCandidatesAndCountTheRestAsLeftOut(@TempDir Path dir)
            throws Exception {
        Path repo = dir.resolve("repo");
        Path target = repo.resolve("toy");
        Files.createDirectories(target.resolve(".saaa"));
        Files.writeString(target.resolve("workflow.txt"), "draft-check: skip\n");
        Files.writeString(target.resolve("workflow-check.sh"),
                "#!/usr/bin/env bash\ngrep -q 'enforce' \"$(dirname \"$0\")/workflow.txt\"\n");
        target.resolve("workflow-check.sh").toFile().setExecutable(true);
        git(repo, "init", "-b", "main");
        git(repo, "add", ".");
        git(repo, "-c", "user.name=test", "-c", "user.email=test@example.invalid", "commit", "-m", "fixture");
        Path log = dir.resolve("sealed.log");
        Path sealed = Files.createDirectory(dir.resolve("sealed"));
        Path script = Files.writeString(sealed.resolve("logs.sh"),
                "#!/bin/sh\necho \"$1\" >> '" + log + "'\n");
        script.toFile().setExecutable(true);

        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var registry = new ProposerProfileRegistry(ignored -> baseline -> {
            int call = calls.incrementAndGet();
            if (call == 1) {
                throw new IllegalStateException("the first candidate could not be proposed");
            }
            // Calls 3 and 4 realise the same file, so the fourth is a duplicate of the third.
            String marker = call == 2 ? "# two\n" : "# same\n";
            return new Mutation("enforce-check-" + call, "enforce the draft check",
                    MutationScope.WORKFLOW_DEFINITION, "draft-check: enforce\n" + marker);
        });
        var request = new EvolveRunRequest(target, "openai-compatible", "workflow.txt",
                List.of("workflow-check"), 20, RetrievalMode.NONE, "vary the check",
                Optional.of("sealed-s6"), Map.of(), Optional.empty(), List.of(), 1, List.of(),
                Optional.of(sealed));

        var result = new EvolveRunner(
                registry,
                java.time.Clock.systemUTC(),
                (mode, root) -> com.dreamthought.saaa.deterministic.EvidenceRetriever.none("test-retrieval"),
                (mode, root) -> com.dreamthought.saaa.deterministic.EvolutionaryMemoryStore.disabled())
                .runGeneration(request, EvolutionReporter.NO_OP, 4);

        assertThat(result.generation().duplicates()).hasSize(1);
        assertThat(result.generation().unevaluated()).hasSize(1);
        var report = result.sealedReport().orElseThrow();
        assertThat(report.results().stream().map(row -> row.candidateId()).toList())
                .containsExactlyElementsOf(result.generation().ranked().stream()
                        .map(ranked -> ranked.candidate().id()).toList());
        assertThat(report.leftOut()).isEqualTo(2);
        assertThat(Files.readAllLines(log)).as("one sealed run per ranked candidate").hasSize(2);
    }

    private static void refuse(Path repo, Path directory, String reason) {
        var request = new EvolveRunRequest(repo, "fixture", "workflow.txt", List.of("test"), 80,
                RetrievalMode.NONE, "test", Optional.empty(), Map.of(), Optional.empty(), List.of(),
                1, List.of(), Optional.of(directory));
        assertThatThrownBy(() -> new EvolveRunner().runGeneration(request, EvolutionReporter.NO_OP, 2))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(reason);
    }

    @Test
    void aSingleCandidateRunRefusesSealedChecksRatherThanIgnoringThem(@TempDir Path root) throws Exception {
        Path checks = Files.createDirectory(root.resolve("checks"));
        Files.createFile(checks.resolve("check.sh"));
        var request = new EvolveRunRequest(root, "fixture", "workflow.txt", List.of("test"), 80,
                RetrievalMode.NONE, "test", Optional.empty(), Map.of(), Optional.empty(), List.of(),
                1, List.of(), Optional.of(checks));
        assertThatThrownBy(() -> new EvolveRunner().run(request, EvolutionReporter.NO_OP))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("need a generation");
    }

    @Test
    void passesRealisableScopesThroughTheProposerPort(@TempDir Path repo) throws Exception {
        Path target = Files.createDirectories(repo.resolve("toy"));
        Files.writeString(target.resolve("workflow.txt"), "draft-check: skip\n");
        Path check = Files.writeString(target.resolve("workflow-check.sh"), "#!/usr/bin/env bash\nexit 0\n");
        check.toFile().setExecutable(true);
        git(repo, "init", "-b", "main");
        git(repo, "add", ".");
        git(repo, "-c", "user.name=test", "-c", "user.email=test@example.invalid", "commit", "-m", "fixture");
        var offeredScopes = new AtomicReference<Set<MutationScope>>();
        MutationProposer proposer = new MutationProposer() {
            @Override
            public MutationProposer withAllowedScopes(Set<MutationScope> scopes) {
                offeredScopes.set(Set.copyOf(scopes));
                return baseline -> {
                    throw new IllegalStateException("configured proposer reached");
                };
            }

            @Override
            public Mutation proposeFor(com.dreamthought.saaa.domain.WorkflowGraph baseline) {
                throw new IllegalStateException("unconfigured proposer reached");
            }
        };
        var runner = new EvolveRunner(new ProposerProfileRegistry(ignored -> proposer),
                java.time.Clock.systemUTC(),
                (mode, root) -> com.dreamthought.saaa.deterministic.EvidenceRetriever.none("test-retrieval"),
                (mode, root) -> com.dreamthought.saaa.deterministic.EvolutionaryMemoryStore.disabled());

        assertThatThrownBy(() -> runner.run(
                new EvolveRunRequest(target, "openai-compatible", "workflow.txt", List.of("workflow-check"), 20),
                EvolutionReporter.NO_OP)).hasMessage("configured proposer reached");
        assertThat(offeredScopes.get()).containsExactly(MutationScope.WORKFLOW_DEFINITION);
    }

    @Test
    void refusesWorkflowInsideTheRepositoryCandidateAuditDirectory(@TempDir Path repo) throws Exception {
        Files.createDirectory(repo.resolve(".git"));
        Path target = Files.createDirectories(repo.resolve(".saaa/candidates/nested"));
        Files.writeString(target.resolve("workflow.txt"), "draft-check: skip\n");
        var request = new EvolveRunRequest(target, "fixture", "workflow.txt", List.of("workflow-check"), 80);

        assertThatThrownBy(() -> new EvolveRunner().run(request, EvolutionReporter.NO_OP))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(".saaa/candidates/")
                .hasMessageContaining("that folder holds candidate audit records");
    }

    @Test
    void refusesWorkflowFileSymlinkBeforeReadingBaseline(@TempDir Path dir) throws Exception {
        Files.createDirectory(dir.resolve(".git"));
        Path target = Files.createDirectory(dir.resolve("toy"));
        Path outside = Files.writeString(dir.resolve("secrets.env"), "SAAA_MODEL_API_KEY=sk-super-secret");
        Files.createSymbolicLink(target.resolve("workflow.txt"), outside);

        var request = new EvolveRunRequest(target, "fixture", "workflow.txt", List.of("workflow-check"), 80);

        assertThatThrownBy(() -> new EvolveRunner().run(request, EvolutionReporter.NO_OP))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("workflowFile")
                .hasMessageContaining("symlink");
    }

    @Test
    void routesPreparedRetrievalThroughAnAgentHarnessBeforeDeterministicEvaluation(@TempDir Path dir)
            throws Exception {
        Path repo = dir.resolve("repo");
        Path target = repo.resolve("toy");
        Files.createDirectories(target.resolve(".saaa"));
        Files.writeString(target.resolve("workflow.txt"), "draft-check: skip\n");
        Files.writeString(target.resolve("workflow-check.sh"), "#!/usr/bin/env bash\ngrep -q 'enforce' \"$(dirname \"$0\")/workflow.txt\"\n");
        target.resolve("workflow-check.sh").toFile().setExecutable(true);
        git(repo, "init", "-b", "main");
        git(repo, "add", ".");
        git(repo, "-c", "user.name=test", "-c", "user.email=test@example.invalid", "commit", "-m", "fixture");

        var observedRequest = new AtomicReference<com.dreamthought.saaa.domain.AgentRequest>();
        AgentHarness harness = request -> {
            observedRequest.set(request);
            return new AgentRunResult(
                    AgentRunStatus.COMPLETED,
                    request.route(),
                    Optional.of(new Mutation("harness-change", "enforce the check", MutationScope.WORKFLOW_DEFINITION,
                            "draft-check: enforce\n")),
                    Optional.of("session-1"), Optional.empty(), AgentUsage.none(), Optional.empty());
        };
        var registry = new ProposerProfileRegistry(
                ignored -> ignoredBaselineProposer(),
                ignored -> harness);

        var result = new EvolveRunner(
                registry,
                java.time.Clock.systemUTC(),
                (mode, root) -> com.dreamthought.saaa.deterministic.EvidenceRetriever.none("test-retrieval"),
                (mode, root) -> com.dreamthought.saaa.deterministic.EvolutionaryMemoryStore.disabled())
                .run(new EvolveRunRequest(target, "acp", "workflow.txt", List.of("workflow-check"), 20),
                        EvolutionReporter.NO_OP);

        assertThat(result.fitnessResult().decision()).isEqualTo(com.dreamthought.saaa.domain.FitnessDecision.PROMOTE);
        assertThat(observedRequest.get()).isNotNull();
        assertThat(observedRequest.get().retrieval()).isPresent();
        assertThat(observedRequest.get().retrieval().orElseThrow().configurationId()).isEqualTo("test-retrieval");
    }

    /**
     * C3: {@code cost_latency_budget} was always {@code 1.0} because {@code EvolveRunner} wired a
     * constant empty benchmark list and an empty budget map, so the objective could never see a
     * benchmark that exceeded its budget. An injected {@link com.dreamthought.saaa.deterministic.BenchmarkRunner}
     * plus a configured budget on the request must reach {@code PhenotypeBridgeScorer} through the
     * real loop, discriminating an over-budget run from an in-budget one exactly the way
     * {@code PhenotypeBridgeScorerTest.scoresCostLatencyFromTheWorstBenchmarkAgainstItsBudget}
     * proves the scorer already can, once it receives evidence.
     */
    @Test
    void discriminatesCandidatesByAConfiguredBenchmarkBudget(@TempDir Path dir) throws Exception {
        Path repo = dir.resolve("repo");
        Path target = repo.resolve("toy");
        Files.createDirectories(target.resolve(".saaa"));
        Files.writeString(target.resolve("workflow.txt"), "publish-policy: allow\ndraft-check: skip\n");
        Files.writeString(target.resolve("workflow-check.sh"),
                "#!/usr/bin/env bash\nset -euo pipefail\n"
                        + "workflow=\"$(dirname \"$0\")/workflow.txt\"\n"
                        + "if grep -q '^draft-check: skip$' \"$workflow\"; then exit 1; fi\n"
                        + "exit 0\n");
        target.resolve("workflow-check.sh").toFile().setExecutable(true);
        Files.writeString(target.resolve(".saaa/fixture-mutation.txt"),
                "enforce the draft check before publishing\npublish-policy: allow\ndraft-check: enforce\n");
        git(repo, "init", "-b", "main");
        git(repo, "add", ".");
        git(repo, "-c", "user.name=test", "-c", "user.email=test@example.invalid", "commit", "-m", "fixture");

        Map<String, Double> budgets = Map.of("publish-latency", 50.0);
        String objectiveKey = "subject.objective.cost_latency_budget";

        var withinBudget = new EvolveRunner(
                candidate -> List.of(BenchmarkEvidence.measurement("publish-latency", 40.0, "ms")))
                .run(new EvolveRunRequest(target, "fixture", "workflow.txt", List.of("workflow-check"), 80,
                                RetrievalMode.NONE, "task", Optional.of("within-budget-run"), budgets),
                        EvolutionReporter.NO_OP);

        var overBudget = new EvolveRunner(
                candidate -> List.of(BenchmarkEvidence.measurement("publish-latency", 100.0, "ms")))
                .run(new EvolveRunRequest(target, "fixture", "workflow.txt", List.of("workflow-check"), 80,
                                RetrievalMode.NONE, "task", Optional.of("over-budget-run"), budgets),
                        EvolutionReporter.NO_OP);

        assertThat(withinBudget.fitnessResult().objectives()).containsEntry(objectiveKey, 1.0);
        assertThat(overBudget.fitnessResult().objectives()).containsEntry(objectiveKey, 0.5);
        assertThat(overBudget.fitnessResult().fitnessScore().rawMagnitude())
                .isLessThan(withinBudget.fitnessResult().fitnessScore().rawMagnitude());
    }

    /**
     * S1 and S6 together, at the seam that produces both. A generation gives each candidate its own
     * namespace by position, and the position has to advance past a candidate that failed: the
     * failing candidate has usually already created its worktree, so handing its position to the
     * next one would send that one at a directory that exists and lose a second candidate to the
     * first one's failure.
     *
     * <p>The first candidate is made to fail at the proposer, which is the cheapest failure that is
     * still real, and the assertion is on the surviving candidates' names rather than on a count,
     * because a count cannot tell the difference between "positions advanced" and "the same position
     * happened to work twice".
     */
    @Test
    void aFailedCandidateStillConsumesItsPositionSoTheNextOneGetsAFreshNamespace(@TempDir Path dir)
            throws Exception {
        Path repo = dir.resolve("repo");
        Path target = repo.resolve("toy");
        Files.createDirectories(target.resolve(".saaa"));
        Files.writeString(target.resolve("workflow.txt"), "draft-check: skip\n");
        Files.writeString(target.resolve("workflow-check.sh"),
                "#!/usr/bin/env bash\ngrep -q 'enforce' \"$(dirname \"$0\")/workflow.txt\"\n");
        target.resolve("workflow-check.sh").toFile().setExecutable(true);
        git(repo, "init", "-b", "main");
        git(repo, "add", ".");
        git(repo, "-c", "user.name=test", "-c", "user.email=test@example.invalid", "commit", "-m", "fixture");

        // Varies per call, because a generation refuses to rank one mutation against itself. The
        // variance is incidental here; what this test is about is which namespace each surviving
        // candidate got.
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var registry = new ProposerProfileRegistry(ignored -> baseline -> {
            int call = calls.incrementAndGet();
            if (call == 1) {
                throw new IllegalStateException("the first candidate could not be proposed");
            }
            return new Mutation("enforce-check-" + call, "enforce the draft check",
                    MutationScope.WORKFLOW_DEFINITION, "draft-check: enforce\n" + "# call " + call + "\n");
        });

        var generation = new EvolveRunner(
                registry,
                java.time.Clock.systemUTC(),
                (mode, root) -> com.dreamthought.saaa.deterministic.EvidenceRetriever.none("test-retrieval"),
                (mode, root) -> com.dreamthought.saaa.deterministic.EvolutionaryMemoryStore.disabled())
                .runGeneration(
                        new EvolveRunRequest(target, "openai-compatible", "workflow.txt",
                                List.of("workflow-check"), 20, RetrievalMode.NONE, "vary the check",
                                Optional.of("fixed-run")),
                        EvolutionReporter.NO_OP, 3)
                .generation();

        assertThat(generation.requestedCount()).isEqualTo(3);
        assertThat(generation.evaluatedCount())
                .as("the generation lost only the candidate that failed")
                .isEqualTo(2);
        assertThat(generation.unevaluated())
                .singleElement()
                .satisfies(candidate -> {
                    assertThat(candidate.reference()).isEqualTo("attempt-1-of-3");
                    assertThat(candidate.reason()).contains("the first candidate could not be proposed");
                });
        assertThat(generation.ranked().stream().map(result -> result.candidate().id()).toList())
                .as("positions two and three were used, and the failed candidate's was not reused")
                .allSatisfy(id -> assertThat(id).doesNotContain("fixed-run-c1"))
                .anySatisfy(id -> assertThat(id).contains("fixed-run-c2"))
                .anySatisfy(id -> assertThat(id).contains("fixed-run-c3"));
    }

    @Test
    void aGenerationThatAbortsRecordsItsEvaluatedCountAndReasonBeforePropagating(@TempDir Path dir)
            throws Exception {
        Path repo = dir.resolve("repo");
        Path target = repo.resolve("toy");
        Files.createDirectories(target.resolve(".saaa"));
        Files.writeString(target.resolve("workflow.txt"), "draft-check: skip\n");
        Files.writeString(target.resolve("workflow-check.sh"),
                "#!/usr/bin/env bash\ngrep -q 'enforce' \"$(dirname \"$0\")/workflow.txt\"\n");
        target.resolve("workflow-check.sh").toFile().setExecutable(true);
        git(repo, "init", "-b", "main");
        git(repo, "add", ".");
        git(repo, "-c", "user.name=test", "-c", "user.email=test@example.invalid", "commit", "-m", "fixture");

        var registry = new ProposerProfileRegistry(ignored -> baseline -> new Mutation(
                "MUT-repeated", "enforce the draft check", MutationScope.WORKFLOW_DEFINITION,
                "draft-check: enforce\n"));

        // Memory append is the last step of evaluation. Make the repository unavailable there,
        // after scoring and diff inspection, so the following tree lookup is the operation that fails.
        var appended = new java.util.concurrent.atomic.AtomicInteger();
        com.dreamthought.saaa.deterministic.EvolutionaryMemoryStore breakSecondRepositoryHandle = record -> {
            if (appended.incrementAndGet() != 2) return;
            try {
                Files.move(repo.resolve(".git"), repo.resolve("unreadable-git-metadata"));
            } catch (java.io.IOException failure) {
                throw new AssertionError("could not break the test's repository handle", failure);
            }
        };
        assertThatThrownBy(() -> new EvolveRunner(
                registry,
                java.time.Clock.systemUTC(),
                (mode, root) -> com.dreamthought.saaa.deterministic.EvidenceRetriever.none("test-retrieval"),
                (mode, root) -> breakSecondRepositoryHandle)
                .runGeneration(
                        new EvolveRunRequest(target, "openai-compatible", "workflow.txt",
                                List.of("workflow-check"), 20, RetrievalMode.NONE, "vary the check",
                                Optional.of("aborted-run")),
                        EvolutionReporter.NO_OP, 2))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("failed to read realised tree");

        assertThat(Files.readString(target.resolve("journal.md")))
                .contains("generation aborted")
                .contains("| evidence | 1 of 2 candidates |")
                .contains("failed to read realised tree for candidate-aborted-run-c2-mut-repeated");
    }

    /**
     * The question this slice exists to answer rather than assume: does ranking discriminate at all?
     * ADR-0002 names "population ships but ranking is not measurably useful" as a revisit trigger,
     * and a generation whose candidates all land on the same score is that trigger firing.
     *
     * <p>Run end to end through the real fixture proposer, the real Git workspace and the real
     * scorer, three candidates of one generation produce three distinct mutations and a spread above
     * zero. The spread comes from parsimony, which reads the size of the realised diff, so it is a
     * real objective discriminating on real evidence rather than a number the test arranged.
     *
     * <p>What it does not show: that a live model's candidates differ in ways the scorer can see. A
     * fixture proposer produces the variety it was written to produce, which is why the live
     * proposer is deliberately a separate change.
     */
    @Test
    void aGenerationFromTheFixtureProposerRanksCandidatesThatActuallyDiffer(@TempDir Path dir)
            throws Exception {
        Path repo = dir.resolve("repo");
        Path target = repo.resolve("toy");
        Files.createDirectories(target.resolve(".saaa"));
        Files.writeString(target.resolve("workflow.txt"), "draft-check: skip\n");
        Files.writeString(target.resolve(".saaa/fixture-mutation.txt"),
                "enforce the draft check\ndraft-check: enforce\n");
        Files.writeString(target.resolve("workflow-check.sh"),
                "#!/usr/bin/env bash\ngrep -q 'enforce' \"$(dirname \"$0\")/workflow.txt\"\n");
        target.resolve("workflow-check.sh").toFile().setExecutable(true);
        git(repo, "init", "-b", "main");
        git(repo, "add", ".");
        git(repo, "-c", "user.name=test", "-c", "user.email=test@example.invalid", "commit", "-m", "fixture");

        var generation = new EvolveRunner(
                new ProposerProfileRegistry(),
                java.time.Clock.systemUTC(),
                (mode, root) -> com.dreamthought.saaa.deterministic.EvidenceRetriever.none("test-retrieval"),
                (mode, root) -> com.dreamthought.saaa.deterministic.EvolutionaryMemoryStore.disabled())
                .runGeneration(
                        new EvolveRunRequest(target, "fixture", "workflow.txt", List.of("workflow-check"),
                                80, RetrievalMode.NONE, "vary the check", Optional.of("spread-run")),
                        EvolutionReporter.NO_OP, 3)
                .generation();

        assertThat(generation.evaluatedCount())
                .as("three distinct mutations, so none was refused as a repeat")
                .isEqualTo(3);
        assertThat(generation.ranked())
                .extracting(result -> result.candidate().mutationId())
                .doesNotHaveDuplicates();
        assertThat(generation.spread())
                .as("ranking discriminated; an equal-score generation is ADR-0002's revisit trigger")
                .get(org.assertj.core.api.InstanceOfAssertFactories.BIG_DECIMAL)
                .isGreaterThan(java.math.BigDecimal.ZERO);
        assertThat(generation.scoringFingerprint())
                .as("every candidate was measured under one scoring context, which is what makes "
                        + "them comparable at all")
                .isPresent();
    }

    /**
     * S1 and S5, at the seam independent review found broken. Retrieval is not a pure read: every
     * candidate projects its outcome into durable evolutionary memory when its evaluation finishes,
     * and for every retrieval mode except NONE the next retrieval reads that memory back —
     * {@code HybridEvidenceRetriever} gives documents carrying historical outcomes a ranking bonus.
     * Retrieving per candidate therefore let candidate one change the evidence candidate two was
     * proposed from, so the two were not comparable and the ranking was partly measuring the order
     * they happened to run in.
     *
     * <p>No existing test caught it, because every generation test runs with retrieval NONE, where
     * the retriever is inert and returns the same empty bundle however many times it is asked. This
     * one counts calls to a retriever that answers differently each time, which is what a live
     * GRAPH or HYBRID retriever does once memory has been written to.
     */
    @Test
    void aGenerationRetrievesOnceSoEveryCandidateIsProposedFromTheSameEvidence(@TempDir Path dir)
            throws Exception {
        Path repo = dir.resolve("repo");
        Path target = repo.resolve("toy");
        Files.createDirectories(target.resolve(".saaa"));
        Files.writeString(target.resolve("workflow.txt"), "draft-check: skip\n");
        Files.writeString(target.resolve("workflow-check.sh"),
                "#!/usr/bin/env bash\ngrep -q 'enforce' \"$(dirname \"$0\")/workflow.txt\"\n");
        target.resolve("workflow-check.sh").toFile().setExecutable(true);
        git(repo, "init", "-b", "main");
        git(repo, "add", ".");
        git(repo, "-c", "user.name=test", "-c", "user.email=test@example.invalid", "commit", "-m", "fixture");

        // Answers differently on every call, the way a retriever does once a candidate's outcome has
        // been projected into memory. If the generation retrieves per candidate, the proposers see
        // different context and the count is 3.
        var retrievals = new java.util.concurrent.atomic.AtomicInteger();
        var contextsSeen = new java.util.LinkedHashSet<String>();
        com.dreamthought.saaa.deterministic.EvidenceRetriever drifting = query ->
                new com.dreamthought.saaa.domain.RetrievalBundle(
                        com.dreamthought.saaa.domain.RetrievalMode.NONE, "drifting-retrieval",
                        query.repositoryRevision(), "none", "none", "none", "none", "none",
                        List.of(), com.dreamthought.saaa.domain.RetrievalDiagnostics.empty(),
                        "call-" + retrievals.incrementAndGet());

        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var registry = new ProposerProfileRegistry(ignored -> new com.dreamthought.saaa.deterministic.MutationProposer() {
            @Override
            public Mutation proposeFor(com.dreamthought.saaa.domain.WorkflowGraph baseline) {
                throw new AssertionError("the loop must propose from a prepared request");
            }

            @Override
            public Mutation proposeFor(
                    com.dreamthought.saaa.domain.PreparedMutationProposalRequest request) {
                contextsSeen.add(request.retrieval().flattenedContext());
                int call = calls.incrementAndGet();
                return new Mutation("enforce-" + call, "enforce the draft check",
                        MutationScope.WORKFLOW_DEFINITION,
                        "draft-check: enforce\n" + "# call " + call + "\n");
            }
        });

        var generation = new EvolveRunner(
                registry,
                java.time.Clock.systemUTC(),
                (mode, root) -> drifting,
                (mode, root) -> com.dreamthought.saaa.deterministic.EvolutionaryMemoryStore.disabled())
                .runGeneration(
                        new EvolveRunRequest(target, "openai-compatible", "workflow.txt",
                                List.of("workflow-check"), 20, RetrievalMode.NONE, "vary the check",
                                Optional.of("shared-evidence-run")),
                        EvolutionReporter.NO_OP, 3)
                .generation();

        assertThat(generation.evaluatedCount()).isEqualTo(3);
        assertThat(retrievals.get())
                .as("one retrieval for the generation, not one per candidate")
                .isEqualTo(1);
        assertThat(contextsSeen)
                .as("every candidate was proposed from the same evidence, which is what makes their "
                        + "scores comparable at all")
                .hasSize(1);
    }

    @Test
    void thePerCandidateWrapperForwardsTheProposersUsageChannel() {
        var distinctiveUsage = new AgentUsage(
                OptionalLong.of(101),
                OptionalLong.of(202),
                Optional.of(new BigDecimal("3.03")),
                OptionalLong.of(404),
                OptionalInt.of(5),
                Optional.of(new PriceIdentity("observed-provider", "observed-model")));
        var fixtureProposer = new com.dreamthought.saaa.deterministic.MutationProposer() {
            @Override
            public Mutation proposeFor(com.dreamthought.saaa.domain.WorkflowGraph baseline) {
                throw new AssertionError("usage delegation does not propose a mutation");
            }

            @Override
            public AgentUsage usage() {
                return distinctiveUsage;
            }
        };

        var wrapper = new EvolveRunner.VariantProposer(fixtureProposer, 2);

        assertThat(wrapper.usage()).isEqualTo(distinctiveUsage);
    }

    @Test
    void theVariantReachesTheProposerThroughThePerCandidateWiring() {
        var baseline = new com.dreamthought.saaa.domain.WorkflowGraph("toy", "v1", "draft-check: skip\n");
        var request = new com.dreamthought.saaa.domain.PreparedMutationProposalRequest(
                baseline,
                new com.dreamthought.saaa.domain.RetrievalQuery(RetrievalMode.NONE, "vary", baseline, "v1",
                        List.of("workflow.txt"), Optional.empty()),
                new com.dreamthought.saaa.domain.RetrievalBundle(RetrievalMode.NONE, "test-retrieval", "v1",
                        "none", "none", "none", "none", "none", List.of(),
                        com.dreamthought.saaa.domain.RetrievalDiagnostics.empty(), ""));
        var askedFor = new java.util.ArrayList<Integer>();
        var recordingProposer = new com.dreamthought.saaa.deterministic.MutationProposer() {
            @Override
            public Mutation proposeFor(com.dreamthought.saaa.domain.WorkflowGraph ignored) {
                throw new AssertionError("a generation candidate must be asked through the variant entry point");
            }

            @Override
            public Mutation proposeFor(
                    com.dreamthought.saaa.domain.PreparedMutationProposalRequest prepared, int variant) {
                askedFor.add(variant);
                return new Mutation("MUT-" + variant, "variant " + variant,
                        MutationScope.WORKFLOW_DEFINITION, prepared.baseline().definition());
            }
        };

        // Positions 2 and 3, not 1: the variant entry point's default delegates to the plain one,
        // and a wrapper that forgot its position would most plausibly fall back to the first.
        new EvolveRunner.VariantProposer(recordingProposer, 2).proposeFor(request);
        new EvolveRunner.VariantProposer(recordingProposer, 3).proposeFor(request);

        assertThat(askedFor).containsExactly(2, 3);
    }

    private static com.dreamthought.saaa.deterministic.MutationProposer ignoredBaselineProposer() {
        return baseline -> new Mutation("unused", "unused", MutationScope.WORKFLOW_DEFINITION, baseline.definition());
    }

    private static void git(Path directory, String... arguments) throws Exception {
        var command = new java.util.ArrayList<String>();
        command.add("git");
        command.addAll(List.of(arguments));
        Process process = new ProcessBuilder(command).directory(directory.toFile()).inheritIO().start();
        if (process.waitFor() != 0) {
            throw new IllegalStateException("git command failed: " + command);
        }
    }
}
