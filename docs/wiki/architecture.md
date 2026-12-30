# Architecture

self-adapting-agentic-architecture (SAAA) is a local Java CLI built with Clean
Architecture module boundaries.

All Java lives under `modules/`, and layers are named for what they may know:

```text
cli -> deterministic -> domain
 |           ^
 |           |
 +--> adapters and benchmarks implement ports
```

- `cli` is the composition root (the single place where the layers are wired
  together). It is the only layer that depends on both `adapters` and
  `benchmarks` at once, so it is the one place that can wire a chosen
  `BenchmarkRunner` implementation — the constant empty one, or
  `JmhBenchmarkRunner` from `:benchmarks` when `--benchmark` is given — into
  `EvolveRunner`.
- `adapters` and `benchmarks` never depend on each other.
- `domain` declares no dependencies at all, so the inward rule is a compile
  error when broken.
- `deterministic` holds validation, scoring, promotion and ports; nothing
  provider-aware or nondeterministic belongs there.

| Path | Purpose |
|---|---|
| `modules/domain/` | plain Java records and value types; no dependencies at all |
| `modules/deterministic/` | validation, scoring, promotion and ports |
| `modules/adapters/` | model access, Git worktrees, SQLite, Neo4j, command execution, MCP, journal |
| `modules/benchmarks/` | JMH benchmarks and the benchmark evidence adapter |
| `modules/cli/` | picocli entrypoint |

## Loop wiring

The evaluation loop runs one mutation through deterministic policy. It talks to
the outside world only through ports, and the arrows below show what fills each
one. Most are filled by an adapter, but not all: scoring stays inside
`deterministic` deliberately, because a model provider must never be able to
grade its own candidate.

```text
CLI (picocli) / MCP stdio server
  |
  v
GenerationEvaluationLoop  (deterministic, only when --candidates > 1)
  |
  |  runs the loop below once per candidate, in sequence, then ranks
  v
MutationEvaluationLoop  (deterministic)
  |
  +--> domain records and deterministic policies
  |
  +--> ports
        |-- MutationProposer          -> adapters/fixture, adapters/langchain4j, adapters/acp
        |-- AgentHarness             -> adapters/acp, adapters/CLI, adapters/providers
        |-- EvidenceRetriever         -> adapters/retrieval, adapters/neo4j
        |-- CandidateWorkspace        -> adapters/git
        |-- CheckRunner               -> adapters/checks
        |-- BenchmarkRunner           -> benchmarks/JMH, wired by EvolveCommand when --benchmark is given
        |-- FitnessScorer             -> deterministic/PhenotypeBridgeScorer
        |-- ExperimentMetadataStore   -> adapters/sqlite
        |-- CandidateDecisionSink     -> adapters/journal
        |-- SourceStructureInspector  -> adapters/parser (no frontend written yet)
```

## A generation

With `--candidates N` above one, `GenerationEvaluationLoop` sits above the
evaluation loop and composes it N times. It adds no evaluation of its own; what
it adds is a comparison.

- **It runs one candidate at a time.** Running candidates in parallel would save
  elapsed time but break the property the ranking depends on, and ordering that
  depends on scheduling has produced two defects in this repository already.
- **Each candidate gets its own namespace.** `CandidateNamespace` supplies a run
  id and a position, which `GitCandidateWorkspace` folds into the candidate id,
  the branch and the worktree path. That is what lets N candidates hold N
  worktrees at once, and it is what closed `RISK-003`.
- **Each candidate gets its own variant.** The adapter binds the candidate's
  position to the proposer, so the loop goes on proposing once and does not learn
  that a population exists.
- **A candidate that fails does not abort the generation.** It is recorded with
  its reason and the rest continue, and the record says how many of N produced
  evidence, so a generation that ranked two of three cannot hide a systematic
  failure behind a plausible-looking winner.
- **A repeated answer ranks once.** Two candidates whose commits hold the same
  files (each candidate's own audit envelope under `.saaa/candidates/` aside)
  are the same candidate, whatever ids the proposer gave them. The first ranks;
  each later one is recorded as a duplicate of it and kept out of the ranking,
  the winner and the spread, so one answer cannot pose as a population. See
  `Q-013`, answered by `CHG-032`.
- **Every candidate's usage is recorded.** The proposer reports the usage it
  observed while proposing, and the loop writes it beside the fitness row in the
  `candidate_usage` ledger table and the journal. A field nobody observed is
  NULL, read as unavailable, never zero; the price identity is the model the
  provider's response declared, never the one requested.
- **It retrieves once, for the whole generation.** This one is not an
  optimisation, and it is the defect independent review found. Retrieval is not read-only: when a candidate finishes evaluation, it writes its outcome into evolutionary memory (the stored history of outcomes), and under `VECTOR`, `GRAPH` or `HYBRID` the next
  retrieval reads that memory back — `HybridEvidenceRetriever` gives documents
  with historical outcomes a ranking bonus. Retrieving per candidate therefore let
  candidate one change the evidence candidate two was proposed from, which breaks
  the isolation the generation claims and makes the ranking partly a measurement
  of evaluation order. `RunScopedRetriever` answers each distinct query once and
  hands every candidate the same bundle.

```text
  before                                  after
  c1 retrieve ─┐                          c1 ─┐
     project ──┼─> memory                 c2 ─┼─> one retrieval, one bundle
  c2 retrieve ─┘  (sees c1's outcome)     c3 ─┘  (projection still happens,
                                                  nothing reads it back mid-run)
```

`PopulationRankingPolicy` orders what produced evidence, using the total order on
`RankedGeneration`: promotions ahead of discards, then larger magnitudes, then
candidate id. The id tie-break is what makes the order reproducible from the
record rather than dependent on the order the candidates happened to run in.

Ranking selects among the candidates the gates promoted. It is not a second
opinion on them, so a generation where nothing promoted records no winner.

Notes on the ports above:

- `SourceStructureInspector` is the newest port and the only one nothing fills
  yet. It reads a source file into `SourceStructure`, the one layered model
  every structural capability consumes. A frontend fills the layers it can:
  `SYNTAX` needs only a grammar, `SYMBOL` needs a language tool, and which of
  them a frontend filled is data on the result rather than a different type, so
  a capability asks "was the symbol layer filled" instead of "which parser
  answered". A capability needing a layer nobody filled is unsupported for that
  language rather than quietly given less than it asked for.

  What makes it unusual is that the contract is executable. A frontend is
  supported exactly when it passes `SourceStructureConformance`, the shared
  suite in the deterministic module's test fixtures, against fixtures in its own
  language. That is deliberate: reviewing an adapter for a language you do not
  read is not a control, so the suite is what a contributed frontend is judged
  by. A contributor supplies six strings and inherits every assertion. See
  `ADR-0005` and `CHG-025`.

- `PhenotypeFitnessScorer` also exposes a contract-aware entry point that takes
  a `MutationContract` and a typed required-evidence channel. Since `CHG-019`
  the `FitnessScorer` port carries an optional contract, and the bridge routes a
  present contract to that entry point. A run that declares no contract still
  takes the contractless path. See `RISK-002` and `CHG-014`.
- `:cli` has a Gradle dependency on `:benchmarks`. `EvolveRunner` takes an
  injected `BenchmarkRunner` rather than constructing one, so `EvolveCommand`
  composes the concrete choice:
    - the constant empty list by default; or
    - a real `JmhBenchmarkRunner` when `--benchmark name=jmh-include-regex` is
      given, with budgets threaded through `--benchmark-budget name=value` into
      `ScoringConfig`.
- `JmhBenchmarkRunner` is integration-tested and now reachable from a CLI run.
  It still does not inspect the candidate: `modules/benchmarks` compiles one
  fixed JMH benchmark class, `WorkflowGraphBenchmark`, ahead of any candidate,
  so what gets measured is a fixed microbenchmark of SAAA's own domain code,
  not whatever the candidate's mutated file contains. See `CHG-016`.
- Check execution records timeouts as the structured `CheckStatus.TIMED_OUT`
  value. Reliability therefore ignores candidate-controlled check summaries and
  cannot be spoofed by a passing script that prints the words "timed out".

Extension points that do not touch the loop:

- Register a proposer in `ProposerProfileRegistry` for a new `--profile`.
- Write a `<name>.sh` for a new behaviour case.
- Add a JMH benchmark class to `modules/benchmarks` and name it with
  `--benchmark`/`--benchmark-budget` for `cost_latency_budget` to compare
  against.
- `CandidateDecisionSink` exposes no merge operation, so promotion cannot
  become an automatic merge through adapter configuration.

The key architecture rule is `ARCH-001`: LangChain4j is an adapter detail, and
validation, fitness scoring, promotion and rollback remain deterministic Java
decisions. `RISK-001` tracks the model self-approval failure mode.

## Harness-agnostic southbound execution

`AgentHarness` is the neutral port for invoking an external agent or model. SAAA
calls the model through this port.

- Its request carries the selected route, isolated workspace, capability
  allowlist, expected output schema and remaining resource budget.
- Its result carries only provider-neutral status and usage evidence; a
  completed result is still merely an agent proposal.

```text
SAAA route + budget + worktree
             |
        AgentHarness port
        /       |       \
     ACP     OpenCode   process/API
     Goose   Codex      local model
              |
deterministic validation -> fitness -> promote/discard
```

- The live `acp` profile is composed into `MutationProposer` at the adapter
  edge. It receives the prepared retrieval bundle as advisory context, invokes
  the agent in a disposable proposal workspace, requires a completed
  provider-neutral result, and fails before candidate creation when the agent
  fails, times out or exhausts its invocation budget.
- This is the first end-to-end harness path; it intentionally does not add
  provider selection or automatic merge authority.
- The ACP adapter can reject a request whose configured token, credit or
  wall-clock allowance is already exhausted.
- ACP 0.14.0 does not expose provider billing or token usage through this
  adapter, so the ACP harness reports only the wall clock it measured and records
  every other usage field as unavailable (`CHG-029`), rather than the zeros it
  used to report. Token, credit and retry values remain request policy and audit
  inputs until a richer usage contract is added.
- Goose, OpenCode, Codex, Claude and direct model APIs are intentionally
  adapters, not architectural authorities. This keeps the harness swappable and
  lets experiments compare agent engines under the same candidate, resource and
  fitness policy.
- `CHG-006` defines the boundary and `CHG-009` provides the first
  ACP-over-stdio adapter.
- Real OpenCode, Goose, Codex or Claude command coverage remains opt-in because
  it requires locally installed agents and credentials.

## Interactive harness control plane

`saaa sa` is the SAAA-owned interactive client for an operator at a terminal.

- Its deterministic session state records an explicit target kind
  (`HARNESS_WORKFLOW` or `CODE`) and an explicit registered proposer route.
- The client can inspect capabilities and skills without invoking an agent; only
  `evolve` dispatches through the existing `EvolveRunner` path.

```text
operator -> sa session state -> target + route -> EvolveRunner
                                                    |
                                              AgentHarness / proposer
                                                    |
                          deterministic validation -> fitness -> promote/discard
```

- Both target kinds currently use bounded whole-file realization plus declared
  behaviour checks. This is intentionally not AST-aware code evolution.
- The session exposes route choices but does not implement automatic resource or
  ethical routing; `Q-010` and `Q-011` remain open.
- MCP remains the agent-host integration surface rather than a competing session
  transport.

## Agent-session and multi-model efficiency

This section describes how the agentic team operating on this repository works.
It is not implemented SAAA runtime behaviour.

Why this is not runtime behaviour: `AcpAgentHarness.run` constructs a new
transport, client and session for every invocation and closes the client before
returning, so nothing in the harness retains a provider session across runs.
Runtime session retention is unimplemented and is not required by any current
change.

As an operating practice:

- A provider session is disposable execution state, not repository memory.
- One bounded objective with the same role and permission scope may retain a
  session so stable context can be cached.
- Start a new session when the objective or privacy changes, a transport failure
  occurs, the response reserve is exhausted, or independent review is required.
- Durable context is a source-referenced packet plus the handoff, never an
  opaque transcript.

Roles are explicit:

- A strong lead resolves ambiguity and synthesises.
- A midrange model handles bounded implementation or documentation.
- A lesser/local model handles mechanical work.
- An independent reviewer gets a clean session and focused diff.
- Route/model identity, budget and observed usage are audit evidence when
  exposed, not fitness or promotion inputs.

The operational rules live in the [model-routing and session-efficiency
policy](../../.agents/coordination/MODEL_ROUTING_POLICY.md); automatic routing
remains deferred by `Q-010` and preference constraints by `Q-011`.

Evolutionary operator policy is captured in
[`docs/architecture/evolutionary-operators.md`](../architecture/evolutionary-operators.md):

- A mutation is a focused change in behaviour, not a patch; the candidate Git
  diff is its concrete form (the realization).
- Crossover starts as combining traits from evaluated parent candidates, not as
  merging raw diffs.
- `CON-001` defines the initial mutation operator enum, including `hill-climb`
  and `exploratory-leap` search posture operators.
- `Q-002`, `Q-004`, `Q-005` and `Q-006` track the open contract, fitness,
  crossover and search posture details.

Run `.agentic-template/bin/project lint` to enforce the first boundary fitness
function.
