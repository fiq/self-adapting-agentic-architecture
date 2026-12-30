# Glossary

Use this page for stable project terms that appear across specs, knowledge
entries, ADRs and handoffs. Prefer adding or clarifying a term here before
inventing a near-synonym in another Markdown file.

## Agentic Control Plane

The product role where SAAA coordinates model calls, context, validation,
scoring and audit rather than acting as another model. `ADR-0003` uses this
term with "smart bridge".

## Agentic Loop

The workflow that proposes, realizes, checks, scores and records candidate
changes. Models may propose or repair, but deterministic code validates and
scores.

## Agent Harness

The provider- and product-neutral execution boundary through which SAAA invokes
an external agent or model. A harness returns a proposal and structured usage
evidence; it never owns SAAA validation, fitness or promotion authority.

## Architecture Fitness Function

An automated check that a structural characteristic of SAAA itself still holds,
in the sense used by *Building Evolutionary Architectures*.
`.agentic-template/bin/check-architecture-boundaries`, run by
`project lint`, is the first such check: model-provider imports may not appear in `modules/domain` or `modules/deterministic`. It fails if a layer directory it scans is missing, so renaming a directory cannot make it pass by scanning nothing.

It grades the repository, never a candidate. Distinct from a Candidate Fitness
Function, which grades a candidate and shares nothing with this beyond the name.

## Benchmark

A measurement instrument. In SAAA a benchmark is a JMH microbenchmark producing
`BenchmarkEvidence(name, value, unit)`, the intended input to the
`subject.objective.cost_latency_budget` objective. Opt-in: the CLI wires `JmhBenchmarkRunner`
only when `--benchmark` is given, and runs none by default. The shipped benchmark measures a
fixed SAAA class, not the candidate's file (`CHG-016`). A benchmark never decides anything.

The genetic-programming literature often uses "benchmark" for a fixed evaluation
suite. SAAA calls those Corpora and reserves "benchmark" for the instrument.

## Candidate Fitness Function

`PhenotypeFitnessScorer`: the hard gates, weighted objectives and promotion
threshold that turn evidence about one candidate into `PROMOTE` or `DISCARD`.

It grades a candidate, never the repository. Distinct from an Architecture
Fitness Function.

Its identifiers follow the naming scheme in `CON-002`.

## Capability

A living behavior contract under `specs/capabilities/`, keyed as `CAP-*`.
Capability pages say what the system promises after accepted changes land.

## Change

An in-flight or historical proposal under `specs/changes/<id>/`, keyed as
`CHG-*`. Changes map scenarios to tests and tasks.

## Corpus

A fixed evaluation suite. `GoldenCorpus.java` is a regression corpus for the
Candidate Fitness Function; the `saaa-ablate retrieval` TSV is a corpus of task
rows. The genetic-programming literature would call these benchmarks; see
Benchmark for why SAAA does not.

## Duplicate Candidate

A candidate in a generation whose realised tree matches an earlier candidate's.
It is still evaluated, recorded and shown, but it is kept out of the ranking, so
one answer produced three times counts once (`CHG-032`). A repeated
`(id, patch)` is also recorded as a duplicate rather than aborting the run.

Text files are compared after tidying: line endings, trailing spaces and
trailing blank lines are ignored; comments, inner blank lines, case and order
are not, because the proposer reads them (`CHG-037`). Each duplicate is marked
`exact` (byte for byte) or `tidied`. `saaa-bench-identity` measures the rule
against a target's own checks.


## Generation

A set of candidates proposed from one baseline, evaluated one at a time against
identical evidence, and ranked. *Identical evidence* means every candidate is
proposed from the same retrieved context, fetched once per run; each candidate
still produces its own check results. Asked for with `--candidates N`. A generation
adds no evaluation of its own; what it adds is a comparison, which is why every
candidate in one must share a scoring fingerprint.

## Sealed Check

A check the score never sees, run only after a generation is ranked, to ask
whether the rank order agrees with it (`CHG-036`). Its scripts live outside the
target's Git repository (`--sealed-dir`), and its results feed nothing: not the
decision, rank, fitness, memory or retrieval. The report counts pairs of ranked
candidates that agree (concordant), disagree (discordant) or tie.

The three tiers, in the mission's words: required behaviour cases are the
*development* tier (they gate), held-out cases the *validation* tier (they
rank), sealed checks the *test* tier (they only report).

## Held-Out Case

Two scores matter here. The **promotion score** is the number compared with
`0.80` once the gates pass; it leaves held-out cases out. The **fitness** is the
weighted score that ranks candidates within a decision; it counts them.

A behaviour case, given with `--held-out-case`, that runs and is scored but
decides no gate. A failing one lowers `task_success` without discarding the
candidate, so two candidates that pass every required case can still score
differently (`CHG-024`). One that did not run counts as failed. Since `CHG-034`, promotion is decided on a score that leaves held-out cases out, so a held-out case ranks candidates and never decides promotion (`RISK-010`, closed). A check also named by `--required-evidence` gates through that contract whatever else it is.


## Invariant

A property a candidate must satisfy. Binary for the promote-or-discard decision
and not tradeable against any objective.

The target model in `CON-002` also gives an invariant a magnitude, so that among
candidates which have already failed, a near miss stays distinguishable from a
total miss. A failed gate is recorded as 0.0 and always discards, but the
candidate's weighted score is kept, so a near miss and a total miss stay
distinguishable and ranking uses that score after the decision
(`PhenotypeFitnessScorer`, `CON-002`).

Named `subject.invariant.*` or `process.invariant.*`; see `CON-002`.

The naming scheme is in force; see `CON-002`.

## Knowledge Node

A structured Markdown entry under `.agents/knowledge/`, keyed by its category
prefix such as `ARCH-*`, `CON-*`, `Q-*` or `RISK-*`. Knowledge nodes preserve
durable facts, open questions and decisions without turning the wiki into a
changelog.

## Multi-Answer Fixture

`fixtures/multi-answer-workflow` (`CHG-033`): a target folder where several
different edits pass every required case and held-out cases score them
differently. On the toy fixture, the fixture proposer's padded variants differ
in diff size rather than answer quality, so their spread shows ranking works but
not that it tells better answers apart. The toy fixture's held-out
`publish-gated` case can separate answers, but its one-line edit leaves little
room for different good ones.


## Northbound Interface

An interface SAAA offers to its callers (the northbound side). `ADR-0003` names MCP and a narrow
OpenAI-compatible API as complementary northbound interfaces.

## Objective

A graded property that adds into a candidate's score. Each measured objective is computed even when a gate fails, but counts towards the decision only once every invariant has passed.

Named `subject.objective.*`; see `CON-002`.

The naming scheme is in force; see `CON-002`. Today `PhenotypeBridgeScorer`
computes every objective before the gates are evaluated.

## Ontology

The project-owned vocabulary of concept types and relationship names used to
keep documentation traversable. The current ontology is the taxonomy in
`.agents/knowledge/TAXONOMY.md`; `Q-008` tracks whether it needs to become more
formal as Markdown volume grows.

## Population

The candidates in a generation, considered together. `ADR-0002` names a
population with ranking as the point at which SAAA starts to differ from an
agent with tests, because selection becomes a fact fixed code establishes rather
than an opinion.

## Ranking

The order of a generation's candidates, best first: promotions ahead of
discards, then larger magnitudes, then candidate id. The id tie-break is what
makes the order total, so it is reproducible from the record rather than
dependent on the order the candidates happened to run in. Ranking selects among
the candidates the gates promoted; it is never a second opinion on them.

## Realised Tree Identity

How a generation decides two candidates are the same: their commits hold the same
files, ignoring the candidate's own audit envelope under `.saaa/candidates/`
(`CHG-032`, which answers `Q-013`). What the proposer claimed, such as its
mutation id, plays no part. The first candidate with a tree ranks; later ones are
Duplicate Candidates.


## Run Id

What separates one run's candidate worktrees, branches and ids from another's.
Defaults to a timestamp and can be named with `--run-id`. Together with the
candidate's position in its generation it forms the candidate namespace, which
is what lets several candidates hold worktrees at the same time.

## Severity Class

The partition that orders invariant violations and decides who may set a
threshold: integrity, safety, correctness, shape. Integrity voids a run rather
than ranking it, because a compromised measurement is not a statement about
fitness.

Defined in `CON-002`, which also gives the comparison order and the threshold
authority for each class.

This is the target model recorded in `CON-002`. `CHG-014` treats a failed
declared-evidence gate as an integrity outcome by voiding the candidate to
`DISCARD`, which is what integrity means here. The partition itself is still not
represented in code: `FitnessResult` has no severity field, and the comparison
order and threshold authority per class are not enforced anywhere.

## Smart Bridge

The product role where clients call SAAA first, and SAAA routes to existing
models or agents while adding context packaging, validation, scoring and audit.
This is distinct from SAAA pretending to be a better model.

## Southbound Agent Adapter

An adapter SAAA uses to call an external agent rather than a raw model endpoint.
The same deterministic boundary applies: an external agent may propose or
repair, but SAAA still validates and scores.

## Southbound Adapter

An adapter SAAA uses to call an underlying model, datastore or tool.
`CHG-004`'s OpenAI-compatible LangChain4j wiring is southbound.

## Spread

The distance between the best and worst raw magnitudes in a generation,
discards included. It answers whether ranking separated candidates at all. `ADR-0002` names "population ships but ranking is not measurably useful" as a reason to revisit the decision, and a spread of zero meets that condition; it is not a detail.

## Usage Ledger

The `candidate_usage` table in `.saaa/experiments.sqlite`, which holds the agent
usage each candidate cost. A field nobody observed is stored as NULL, never as
zero (`CHG-029`). In a generation, an attempt that validation rejected records
its usage on its `generation_unevaluated` row instead (`CHG-031`). A rejected
single-candidate run records no usage today.


## Wiki Page

A short human-facing explanation under `docs/wiki/`. Wiki pages summarize and
link to canonical specs, ADRs and knowledge nodes; they should not duplicate
TOON state or handoff history.
