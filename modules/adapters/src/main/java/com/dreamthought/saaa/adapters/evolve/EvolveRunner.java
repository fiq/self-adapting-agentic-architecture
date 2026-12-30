package com.dreamthought.saaa.adapters.evolve;

import com.dreamthought.saaa.adapters.checks.CommandCheckRunner;
import com.dreamthought.saaa.adapters.checks.CommandCheckRunner.CommandCheck;
import com.dreamthought.saaa.adapters.files.TextMutationRealizer;
import com.dreamthought.saaa.adapters.git.GitCandidateWorkspace;
import com.dreamthought.saaa.adapters.git.GitRealisedTreeIdentity;
import com.dreamthought.saaa.adapters.git.GitRealizationInspector;
import com.dreamthought.saaa.adapters.git.GitRepositoryRevision;
import com.dreamthought.saaa.adapters.git.JGitChangedPathInspector;
import com.dreamthought.saaa.adapters.journal.JournalDecisionSink;
import com.dreamthought.saaa.adapters.journal.JournalReporter;
import com.dreamthought.saaa.adapters.checks.ScriptSealedCheckRunner;
import com.dreamthought.saaa.deterministic.ExperimentMetadataStore;
import com.dreamthought.saaa.deterministic.SealedAgreement;
import com.dreamthought.saaa.deterministic.SealedCheckRunner;
import com.dreamthought.saaa.domain.SealedResult;
import com.dreamthought.saaa.adapters.retrieval.LocalRetrievalFactory;
import com.dreamthought.saaa.adapters.retrieval.LocalEvolutionaryMemoryFactory;
import com.dreamthought.saaa.adapters.sqlite.SqliteExperimentMetadataStore;
import com.dreamthought.saaa.deterministic.BenchmarkRunner;
import com.dreamthought.saaa.deterministic.CandidateEvaluation;
import com.dreamthought.saaa.deterministic.CandidateEvaluator;
import com.dreamthought.saaa.deterministic.CandidateNamespace;
import com.dreamthought.saaa.deterministic.EvolutionaryMemoryProjector;
import com.dreamthought.saaa.deterministic.EvolutionaryMemoryStore;
import com.dreamthought.saaa.deterministic.BoundedMutationValidator;
import com.dreamthought.saaa.deterministic.CompositeMutationValidator;
import com.dreamthought.saaa.deterministic.EvolutionReporter;
import com.dreamthought.saaa.deterministic.EvidenceRetriever;
import com.dreamthought.saaa.deterministic.GenerationEvaluationLoop;
import com.dreamthought.saaa.deterministic.MutationProposer;
import com.dreamthought.saaa.deterministic.MutationEvaluationLoop;
import com.dreamthought.saaa.deterministic.MutationScopeValidator;
import com.dreamthought.saaa.deterministic.WholeFileContentValidator;
import com.dreamthought.saaa.deterministic.DiffLineBudgetMutationValidator;
import com.dreamthought.saaa.deterministic.PhenotypeBridgeScorer;
import com.dreamthought.saaa.deterministic.ScoringConfig;
import com.dreamthought.saaa.domain.AgentUsage;
import com.dreamthought.saaa.domain.Candidate;
import com.dreamthought.saaa.domain.FitnessResult;
import com.dreamthought.saaa.domain.GenerationRecord;
import com.dreamthought.saaa.domain.MutationScope;
import com.dreamthought.saaa.domain.WorkflowGraph;
import com.dreamthought.saaa.domain.Mutation;
import com.dreamthought.saaa.domain.MutationProposalRequest;
import com.dreamthought.saaa.domain.PreparedMutationProposalRequest;
import com.dreamthought.saaa.domain.ProposerEvidence;
import com.dreamthought.saaa.domain.RetrievalBundle;
import com.dreamthought.saaa.domain.RetrievalMode;
import com.dreamthought.saaa.domain.RetrievalQuery;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.IntFunction;

public final class EvolveRunner {
    private static final Set<MutationScope> REALISABLE_SCOPES = Set.of(MutationScope.WORKFLOW_DEFINITION);
    private final ProposerProfileRegistry profileRegistry;
    private final Clock clock;
    private final BiFunction<RetrievalMode, Path, EvidenceRetriever> retrievalResolver;
    private final BiFunction<RetrievalMode, Path, EvolutionaryMemoryStore> memoryResolver;
    private final BenchmarkRunner benchmarkRunner;

    public EvolveRunner() {
        this(new ProposerProfileRegistry(), Clock.systemUTC(), LocalRetrievalFactory::forMode,
                LocalEvolutionaryMemoryFactory::forMode, candidate -> List.of());
    }

    /**
     * Composes the default proposer, clock and retrieval wiring with an injected
     * {@link BenchmarkRunner}, so a caller can supply a real evidence source, such as
     * {@code JmhBenchmarkRunner} from {@code :benchmarks}, without also having to know or
     * reconstruct the other defaults. See C3 / README "cost_latency_budget cannot be measured".
     */
    public EvolveRunner(BenchmarkRunner benchmarkRunner) {
        this(new ProposerProfileRegistry(), Clock.systemUTC(), LocalRetrievalFactory::forMode,
                LocalEvolutionaryMemoryFactory::forMode, benchmarkRunner);
    }

    public EvolveRunner(ProposerProfileRegistry profileRegistry, Clock clock) {
        this(profileRegistry, clock, LocalRetrievalFactory::forMode, LocalEvolutionaryMemoryFactory::forMode,
                candidate -> List.of());
    }

    public EvolveRunner(
            ProposerProfileRegistry profileRegistry,
            Clock clock,
            BiFunction<RetrievalMode, Path, EvidenceRetriever> retrievalResolver
    ) {
        this(profileRegistry, clock, retrievalResolver, LocalEvolutionaryMemoryFactory::forMode,
                candidate -> List.of());
    }

    public EvolveRunner(
            ProposerProfileRegistry profileRegistry,
            Clock clock,
            BiFunction<RetrievalMode, Path, EvidenceRetriever> retrievalResolver,
            BiFunction<RetrievalMode, Path, EvolutionaryMemoryStore> memoryResolver
    ) {
        this(profileRegistry, clock, retrievalResolver, memoryResolver, candidate -> List.of());
    }

    public EvolveRunner(
            ProposerProfileRegistry profileRegistry,
            Clock clock,
            BiFunction<RetrievalMode, Path, EvidenceRetriever> retrievalResolver,
            BiFunction<RetrievalMode, Path, EvolutionaryMemoryStore> memoryResolver,
            BenchmarkRunner benchmarkRunner
    ) {
        this.profileRegistry = Objects.requireNonNull(profileRegistry, "profileRegistry");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.retrievalResolver = Objects.requireNonNull(retrievalResolver, "retrievalResolver");
        this.memoryResolver = Objects.requireNonNull(memoryResolver, "memoryResolver");
        this.benchmarkRunner = Objects.requireNonNull(benchmarkRunner, "benchmarkRunner");
    }

    public EvolveRunResult run(EvolveRunRequest request, EvolutionReporter reporter) {
        if (request.sealedDir().isPresent()) {
            // Sealed checks compare a ranking, which only a generation records. Ignoring the folder
            // here would report a run with no sealed section and no sign the checks never ran.
            throw new IllegalArgumentException("sealed checks need a generation; use runGeneration");
        }
        var prepared = prepare(request, reporter);
        // A single-candidate run carries only the scored result forward.
        final com.dreamthought.saaa.domain.FitnessResult result;
        try {
            result = prepared.evaluator.evaluate(prepared.proposal).fitnessResult();
        } catch (com.dreamthought.saaa.deterministic.AttemptFailedAfterProposalException failure) {
            // Only a generation has an unevaluated record to carry usage into; a single run
            // surfaces the original failure.
            throw failure.getCause();
        }
        return new EvolveRunResult(result, prepared.journalPath, prepared.retrievalCapture.required(),
                prepared.proposer.proposerEvidence(), prepared.wallMillis(),
                prepared.timedRetriever.elapsedMillis());
    }

    /**
     * Evaluates a generation of {@code candidates} candidates against one baseline, ranks them and
     * records the result.
     *
     * <p>The record is written here rather than left to the caller. A generation that reported a
     * winner to a terminal and left nothing behind would make the selection unreproducible, which is
     * the thing ranking exists to avoid: the point of a total order is that a later reader can check
     * it rather than trust it.
     */
    public EvolveGenerationResult runGeneration(
            EvolveRunRequest request, EvolutionReporter reporter, int candidates) {
        var prepared = prepare(request, reporter);
        final com.dreamthought.saaa.domain.RankedGeneration generation;
        try {
            generation = new GenerationEvaluationLoop(
                    prepared.evaluator, new com.dreamthought.saaa.adapters.git.GitRealisedTreeIdentity())
                    .evaluate(prepared.proposal, candidates, prepared.reporters);
        } catch (RuntimeException failure) {
            throw new EvolveGenerationAbortedException(prepared.journalPath, failure);
        }
        prepared.metadataStore.recordGeneration(
                new GenerationRecord(prepared.runId, generation, Instant.now(clock)));
        prepared.reporters.generationRanked(generation);
        var report = prepared.sealed.map(checks -> {
            var results = new java.util.ArrayList<SealedResult>();
            for (var ranked : generation.ranked()) {
                var candidate = ranked.candidate();
                results.add(new SealedResult(candidate.id(), results.size() + 1,
                        checks.check(candidate.worktreePath().resolve(prepared.relativeWorkflow))));
            }
            var agreement = SealedAgreement.compare(checks.setId(), results, generation.requestedCount());
            prepared.metadataStore.recordSealed(prepared.runId, agreement);
            new JournalReporter(prepared.journalPath, clock).sealed(agreement);
            return agreement;
        });
        return new EvolveGenerationResult(generation, prepared.journalPath, prepared.wallMillis(), report);
    }

    private PreparedRun prepare(EvolveRunRequest request, EvolutionReporter reporter) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(reporter, "reporter");
        long runStarted = System.nanoTime();

        Path folder = request.targetFolder().toAbsolutePath().normalize();
        Path gitRoot = findGitRoot(folder);
        Optional<SealedCheckRunner> sealed = request.sealedDir()
                .map(dir -> new ScriptSealedCheckRunner(dir, Optional.of(gitRoot)));
        Path workflowPath = folder.resolve(request.workflowFile()).normalize();
        if (!workflowPath.startsWith(folder)) {
            throw new IllegalArgumentException("workflowFile must stay inside targetFolder");
        }
        if (gitRoot.relativize(workflowPath).startsWith(
                Path.of(GitRealisedTreeIdentity.AUDIT_ENVELOPE_DIRECTORY))) {
            throw new IllegalArgumentException("workflowFile must not be inside "
                    + GitRealisedTreeIdentity.AUDIT_ENVELOPE_DIRECTORY
                    + "; that folder holds candidate audit records");
        }
        requireNoSymlinkSegments(folder, workflowPath);
        if (!Files.isRegularFile(workflowPath, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("workflow file not found: " + workflowPath);
        }
        // Probes are executed alongside behaviour cases so the objective has evidence to score. They
        // are separated again at the scorer, which withholds them from the deterministic-checks gate;
        // without running them here every probe would count as absent and the objective would always
        // read 0.0 for a caller who declared any.
        var caseAndProbeNames = new ArrayList<>(request.behaviourCases());
        request.safetyProbes().stream()
                .filter(name -> !caseAndProbeNames.contains(name))
                .forEach(caseAndProbeNames::add);
        // Held-out cases must execute for the same reason probes must: the scorer records a declared
        // case that produced no evidence as failed, so a held-out case that never ran would lower
        // `task_success` from absence rather than from measurement, and the run would look like it
        // had measured something it never executed. Adding them here also brings them under
        // `requireRunnableCheckScripts` and `requireWorkflowIsNotCheckScript` below.
        request.heldOutCases().stream()
                .filter(name -> !caseAndProbeNames.contains(name))
                .forEach(caseAndProbeNames::add);
        // Repeats are added after the scripts are resolved, so a repeat cannot introduce a new script
        // path: it re-runs one that already had to exist and be executable.
        var checks = BehaviourCaseChecks.withRepeatedRuns(
                BehaviourCaseChecks.forCases(caseAndProbeNames, gitRoot.relativize(folder)),
                request.behaviourCases(), request.reliabilityRuns());
        requireWorkflowIsNotCheckScript(gitRoot, workflowPath, checks);
        requireRunnableCheckScripts(gitRoot, checks, request.safetyProbes(), request.heldOutCases());

        String relativeWorkflow = gitRoot.relativize(workflowPath).toString();
        String repositoryRevision = GitRepositoryRevision.workingTree(gitRoot);
        var evolutionContext = LocalEvolutionContext.resolve(gitRoot, repositoryRevision);
        var baseline = new WorkflowGraph(folder.getFileName().toString(), repositoryRevision, readString(workflowPath));
        // Every run gets a namespace, whether or not the caller named one. Without it, candidate
        // names come from the workflow and mutation id alone, so a second run of a deterministic
        // proposer lands on the first run's worktree and fails outright. That is RISK-003, and it
        // is the reason `saaa evolve` could not be run twice on one folder.
        var namespace = request.runId()
                .map(CandidateNamespace::forRunId)
                .orElseGet(() -> CandidateNamespace.forRun(Instant.now(clock)));
        MutationProposer proposer = profileRegistry.resolve(request.profile(), folder)
                .withAllowedScopes(REALISABLE_SCOPES);
        // Hoisted out of the per-candidate loop deliberately, because both accumulate across the
        // whole run: the retriever totals the time every candidate spent retrieving, and the capture
        // holds the bundle the run is reported with. Rebuilding either per candidate would report
        // the last candidate's figures as the run's.
        var timedRetriever = new TimedRetriever(retrievalResolver.apply(request.retrievalMode(), gitRoot));
        // Retrieve once for the whole run, then hand every candidate the same bundle. Without this a
        // generation cannot keep the promise it is built on. Each candidate projects its outcome into
        // durable evolutionary memory at the end of its evaluation, and under GRAPH, VECTOR or HYBRID
        // the next candidate's retrieval reads that memory back and ranks documents carrying
        // historical outcomes higher. Candidate two would then be proposed from evidence candidate one
        // changed, so the two would not be comparable and the ranking would be measuring the
        // evaluation order. Found in independent review; no test caught it because every generation
        // test runs with retrieval NONE, where the retriever is inert.
        var runRetriever = new RunScopedRetriever(timedRetriever);
        var retrievalCapture = new RetrievalCapture();
        Path journalPath = folder.resolve("journal.md");
        // The ledger and the reporters are run-scoped for the same reason the retriever is. The
        // generation's own record is written once, after every candidate has been evaluated, so both
        // have to outlive the per-candidate loop.
        var metadataStore = new SqliteExperimentMetadataStore(gitRoot.resolve(".saaa/experiments.sqlite"));
        var reporters = new CompositeReporter(
                List.of(reporter, new JournalReporter(journalPath, clock), retrievalCapture));
        // Everything else is built per candidate, exactly as a single-candidate run built it, so the
        // one-candidate path is unchanged and no state can leak from one candidate into the next.
        IntFunction<MutationEvaluationLoop> loopForCandidate = position -> new MutationEvaluationLoop(
                new VariantProposer(proposer, position),
                new CompositeMutationValidator(List.of(
                        new BoundedMutationValidator(),
                        new MutationScopeValidator(REALISABLE_SCOPES),
                        new WholeFileContentValidator(),
                        new DiffLineBudgetMutationValidator(request.maxLines()))),
                new GitCandidateWorkspace(
                        gitRoot,
                        gitRoot.resolve(".worktrees"),
                        new TextMutationRealizer(relativeWorkflow),
                        proposer::proposerEvidence,
                        Optional.of(namespace.forCandidate(position))),
                new CommandCheckRunner(checks),
                benchmarkRunner,
                new PhenotypeBridgeScorer(
                        new GitRealizationInspector(),
                        new ScoringConfig(
                                Set.copyOf(request.behaviourCases()), request.maxLines(),
                                request.benchmarkBudgets(), Set.copyOf(request.safetyProbes()),
                                request.reliabilityRuns(), Set.copyOf(request.heldOutCases()))),
                metadataStore,
                new JournalDecisionSink(),
                reporters,
                clock,
                runRetriever,
                new EvolutionaryMemoryProjector(
                        memoryResolver.apply(request.retrievalMode(), gitRoot),
                        LocalEvolutionaryMemoryFactory.policy().id(),
                        evolutionContext,
                        new JGitChangedPathInspector()),
                request.contract());
        var query = new RetrievalQuery(
                request.retrievalMode(),
                request.task(),
                baseline,
                repositoryRevision,
                List.of(relativeWorkflow, baseline.id()),
                Optional.empty());
        return new PreparedRun(
                new MutationProposalRequest(baseline, query),
                new PerCandidateEvaluator(loopForCandidate),
                journalPath, proposer, retrievalCapture, timedRetriever, runStarted,
                namespace.runId(), metadataStore, reporters, sealed, relativeWorkflow);
    }

    /**
     * Names the option the caller actually passed, so a bad script sends the reader to the right
     * flag. Probes and held-out cases both travel with the behaviour cases so they get executed, and
     * calling either one a behaviour case points at `--behaviour-case` for a script the caller
     * declared with a different option.
     */
    private static String kindOf(
            String checkName, Collection<String> probeNames, Collection<String> heldOutNames) {
        if (probeNames.contains(checkName)) {
            return "safety probe";
        }
        return heldOutNames.contains(checkName) ? "held-out case" : "behaviour case";
    }

    private static void requireRunnableCheckScripts(
            Path gitRoot, List<CommandCheck> checks, Collection<String> probeNames,
            Collection<String> heldOutNames) {
        for (CommandCheck check : checks) {
            // Name the option the caller actually passed. Probes travel with the behaviour cases so
            // they get executed, and calling a bad probe a behaviour case sends the reader to the
            // wrong flag.
            String kind = kindOf(check.name(), probeNames, heldOutNames);
            Path script = gitRoot.resolve(check.command().get(0)).normalize();
            if (!Files.isRegularFile(script, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalArgumentException(
                        kind + " " + check.name() + " needs a regular script file, which "
                                + script + " is not; a symlinked check script is refused because it can "
                                + "point outside the candidate");
            }
            if (!Files.isExecutable(script)) {
                throw new IllegalArgumentException(
                        kind + " " + check.name() + " has a script that is not executable: " + script);
            }
        }
    }

    private static void requireWorkflowIsNotCheckScript(
            Path gitRoot, Path workflowPath, List<CommandCheck> checks) {
        Path normalizedWorkflow = workflowPath.normalize();
        for (CommandCheck check : checks) {
            Path script = gitRoot.resolve(check.command().get(0)).normalize();
            if (normalizedWorkflow.equals(script)) {
                throw new IllegalArgumentException(
                        "workflowFile must not target the behaviour-case check script "
                                + script + "; a candidate cannot rewrite the file that grades it");
            }
        }
    }

    private static void requireNoSymlinkSegments(Path folder, Path workflowPath) {
        Path current = folder;
        for (Path segment : folder.relativize(workflowPath)) {
            current = current.resolve(segment);
            if (Files.isSymbolicLink(current)) {
                throw new IllegalArgumentException("workflowFile must not contain symlink path segments");
            }
        }
    }

    private static Path findGitRoot(Path folder) {
        for (Path current = folder; current != null; current = current.getParent()) {
            if (Files.exists(current.resolve(".git"))) {
                return current;
            }
        }
        throw new IllegalArgumentException("target folder is not inside a Git repository: " + folder);
    }

    private static String readString(Path path) {
        try {
            return Files.readString(path);
        } catch (IOException exception) {
            throw new UncheckedIOException("failed to read " + path, exception);
        }
    }

    /**
     * Retrieves once per run and gives every candidate the same evidence.
     *
     * <p>This is what makes "ranked on identical evidence" true rather than intended. Retrieval is
     * not a pure read: each candidate's outcome is projected into durable evolutionary memory when
     * its evaluation finishes, and for every retrieval mode except {@code NONE} the next retrieval
     * reads that memory back — {@code HybridEvidenceRetriever} gives documents with historical
     * outcomes a ranking bonus. Retrieving per candidate therefore lets candidate one change what
     * candidate two is proposed from, which breaks the isolation S1 promises and makes the ranking
     * partly a measurement of evaluation order.
     *
     * <p>Keyed on the query rather than unconditional, so a caller that legitimately asks a different
     * question still gets a fresh answer. A generation asks the same question N times, which is
     * exactly the case being collapsed.
     *
     * <p>The single-candidate path is unaffected: one call, one retrieval, one bundle.
     */
    private static final class RunScopedRetriever implements EvidenceRetriever {
        private final EvidenceRetriever delegate;
        private final Map<RetrievalQuery, RetrievalBundle> answered = new java.util.HashMap<>();

        private RunScopedRetriever(EvidenceRetriever delegate) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
        }

        @Override
        public RetrievalBundle retrieve(RetrievalQuery query) {
            return answered.computeIfAbsent(query, delegate::retrieve);
        }
    }

    /**
     * Asks the proposer for one particular variant of a generation, so the loop can go on proposing
     * once without knowing that a population exists.
     *
     * <p>This is the whole of the wiring that turns N evaluations into N different candidates. A
     * proposer that ignores the variant still returns the same mutation every time, and
     * {@code GenerationEvaluationLoop} records repeated realised trees as duplicates.
     */
    static final class VariantProposer implements MutationProposer {
        private final MutationProposer delegate;
        private final int variant;

        VariantProposer(MutationProposer delegate, int variant) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
            this.variant = variant;
        }

        @Override
        public Mutation proposeFor(WorkflowGraph baseline) {
            return delegate.proposeFor(baseline);
        }

        @Override
        public Mutation proposeFor(PreparedMutationProposalRequest request) {
            return delegate.proposeFor(request, variant);
        }

        @Override
        public Optional<ProposerEvidence> proposerEvidence() {
            return delegate.proposerEvidence();
        }

        @Override
        public AgentUsage usage() {
            return delegate.usage();
        }
    }

    /**
     * Everything one run needs that does not depend on which candidate is being evaluated.
     *
     * <p>Exists so a single-candidate run and a generation share one preparation rather than two
     * that can drift apart. The retriever and the capture are held here rather than rebuilt per
     * candidate because both accumulate over the whole run.
     */
    private static final class PreparedRun {
        private final MutationProposalRequest proposal;
        private final PerCandidateEvaluator evaluator;
        private final Path journalPath;
        private final MutationProposer proposer;
        private final RetrievalCapture retrievalCapture;
        private final TimedRetriever timedRetriever;
        private final long startedNanos;
        private final String runId;
        private final ExperimentMetadataStore metadataStore;
        private final Optional<SealedCheckRunner> sealed;
        private final String relativeWorkflow;
        private final CompositeReporter reporters;

        private PreparedRun(
                MutationProposalRequest proposal,
                PerCandidateEvaluator evaluator,
                Path journalPath,
                MutationProposer proposer,
                RetrievalCapture retrievalCapture,
                TimedRetriever timedRetriever,
                long startedNanos,
                String runId,
                ExperimentMetadataStore metadataStore,
                CompositeReporter reporters,
                Optional<SealedCheckRunner> sealed,
                String relativeWorkflow) {
            this.sealed = sealed;
            this.relativeWorkflow = relativeWorkflow;
            this.proposal = proposal;
            this.evaluator = evaluator;
            this.journalPath = journalPath;
            this.proposer = proposer;
            this.retrievalCapture = retrievalCapture;
            this.timedRetriever = timedRetriever;
            this.startedNanos = startedNanos;
            this.runId = runId;
            this.metadataStore = metadataStore;
            this.reporters = reporters;
        }

        private long wallMillis() {
            return java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
        }
    }

    /**
     * Builds one evaluation loop per candidate, each in its own namespace, which is what lets N
     * candidates of a generation hold N worktrees at once instead of colliding on one.
     *
     * <p>The position advances before the evaluation runs, not after it. A candidate that throws has
     * often already created its worktree, so handing the same position to the next candidate would
     * send it at a directory that already exists and the generation would lose a second candidate to
     * the first one's failure.
     */
    private static final class PerCandidateEvaluator implements CandidateEvaluator {
        private final IntFunction<MutationEvaluationLoop> loopForCandidate;
        private int position;

        private PerCandidateEvaluator(IntFunction<MutationEvaluationLoop> loopForCandidate) {
            this.loopForCandidate = Objects.requireNonNull(loopForCandidate, "loopForCandidate");
        }

        @Override
        public CandidateEvaluation evaluate(MutationProposalRequest request) {
            return loopForCandidate.apply(++position).evaluateCandidate(request);
        }
    }

    private static final class RetrievalCapture implements EvolutionReporter {
        private RetrievalBundle retrieval;

        @Override
        public void retrievalPrepared(RetrievalBundle retrieval) {
            this.retrieval = retrieval;
        }

        private RetrievalBundle required() {
            return Objects.requireNonNull(retrieval, "retrieval was not prepared");
        }
    }

    private static final class TimedRetriever implements EvidenceRetriever {
        private final EvidenceRetriever delegate;
        private long elapsedNanos;

        private TimedRetriever(EvidenceRetriever delegate) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
        }

        @Override
        public RetrievalBundle retrieve(RetrievalQuery query) {
            long started = System.nanoTime();
            try {
                return delegate.retrieve(query);
            } finally {
                elapsedNanos += System.nanoTime() - started;
            }
        }

        private long elapsedMillis() {
            return java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(elapsedNanos);
        }
    }
}
