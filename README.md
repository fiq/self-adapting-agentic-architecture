# SAAA — self-adapting-agentic-architecture

**Measuring whether a better harness lets a smaller model do the work.**

SAAA is an experimental platform for measuring and improving the system around
an AI agent: its context, tools, retrieval, workflow, verification and model
route. That system is the agent's harness.

The central question is simple:

> Given this task, repository and budget, what is the cheapest harness that can
> reliably do the work?

That is often answered by intuition: pick a capable model, add an
`AGENTS.md`, bolt on tools and retrieval, perhaps add subagents, and keep tuning
until the result feels better. SAAA treats that agentic development process as
software that can be executed, measured, compared and evolved.

```text
          agentic harness
  model + context + tools + workflow
                 |
                 v
          isolated candidate
                 |
                 v
       real checks + benchmarks
                 |
                 v
        deterministic evidence
                 |
                 v
        promote / discard
```

The model may propose or repair. It never gets to approve its own result.
Validation, gates, scoring and promotion remain deterministic Java decisions.

## Why this matters

An agent is not just its model. The harness determines how much of the model's
capability reaches the task — and how much is wasted rediscovering context,
choosing among irrelevant tools, recovering from avoidable loops or repeating
reasoning that could have been encoded once in the system around it.

That makes harness engineering especially important for smaller, local and
lower-cost models. Instead of asking a cheaper model to imitate a frontier
model inside a harness designed for the frontier model, the harness itself can
absorb repeated task difficulty:

```text
frontier model repeatedly has to:
  inspect structure
  find the right files
  find tests
  infer conventions
  choose tools
  plan recovery

adapted harness can supply:
  bounded repo map
  relevant context
  smaller typed tool set
  explicit workflow
  deterministic verifier
  bounded retry/escalation
```

Recent results make this more than a theoretical optimisation:

- **Better Harnesses, Smaller Models** (Yang et al., 2026) reports significant
  gains from automatically adapted harnesses on 16 of 21 small-model/task
  combinations; seven closed the small-model/frontier gap, and the best adapted
  small-model agent recovered 89.7% of frontier-agent performance at 4% of the
  cost.
- **LangChain's model-router experiment** reported a 64% reduction in median
  coding-agent thread cost versus always using its performance tier, with no
  measurable quality change in the reported outcome signals. Their conclusion
  is important for SAAA: routing belongs in the harness because the harness has
  the task and domain context a generic gateway lacks.
- **LangChain's Nemotron harness study** tuned the harness, not the model
  weights, and took a cheaper model's best run on its Deep Agents suite to 0.86
  against Opus 4.8's best of 0.87, at roughly a tenth of the cost. A typical
  tuned run scored about 0.84.

Sources:

- https://arxiv.org/abs/2607.08938
- https://www.langchain.com/blog/how-to-build-a-model-router-in-the-harness
- https://www.langchain.com/blog/tuning-the-harness-not-the-model-a-nemotron-3-ultra-playbook

Those results do **not** imply that scaffolding can replace missing model
capability. They support a narrower and more useful proposition: many routine
agent failures come from model-harness-task mismatch, and the harness is an
optimisation surface worth measuring empirically.

That is SAAA's job.

## What SAAA does

SAAA takes a proposed change to one file the agent depends on, such as a
workflow definition or prompt policy, realises it in an isolated Git worktree,
runs evidence you control against the real candidate, scores what was actually
observed and records the result. Nothing merges.

```text
proposal -> isolated Git candidate -> measured evidence -> fixed decision -> promote or discard
```

Everything the loop believes should ultimately come from evidence. A fluent
model statement is not evidence. A proposed workflow is executed rather than
admired. A candidate that cannot satisfy declared checks cannot talk its way
past them.

The longer-term direction, proposed in
[ADR-0006](docs/decisions/0006-budget-aware-harness-optimisation.md) and not yet
built, is to use that same empirical loop to select and improve harness policy
itself, first over a fixed evaluation corpus:

```text
new task
   |
   v
cheapest known-good harness/profile
   |
   +-- verified success -> done
   |
   `-- failure -> spend the next unit of capability deliberately
                    |
                    v
                 retry / richer harness / stronger model
```

The useful economic measure is therefore not simply tokens per call. It is
**cost per successful task at the required quality**.

Why this exists: two failure modes follow every model around. It can state,
fluently, something that is not so — hallucination. And it learned from a
training corpus that froze, so its defaults age — yesterday's idioms proposed
with confidence into a field that has moved on. A better prompt fixes neither,
because the same model ends up judging its own work.

The answer is measurement plus fixed rules. The loop measures every claim it treats as true: it runs a proposal rather than reading it, and its score comes from check
scripts you wrote, run against an isolated worktree. Everything it decides,
fixed code decides: validation, the pass-or-fail gates, the weighted
objectives, the 0.80 promotion threshold and the promote-or-discard rule are
plain Java that the model cannot talk its way past.

The intended target is what an agent depends on rather than the agent itself:
a workflow definition, a prompt policy, a tool-selection strategy, a set of
guardrails. Anything that is a file and can be graded by a script exiting 0 or
1. The gates and the weighted sum are explained under
[Fitness and the decision](#fitness-and-the-decision); you do not need them
yet.

This is an experiment, and an early one. The loop runs end to end for one
candidate per run, or several as one generation with `--candidates`. The default proposer reads a fixed file, so a default run shows that the loop works, not that a model has good ideas, and no run measures a benchmark unless
`--benchmark` says which one to run. [Why this shape](#why-this-shape) covers
the genetic-programming lineage it is borrowing from and what the borrowing is
for.

## What is runnable today

The empirical spine is already real: SAAA can propose or receive a change,
isolate it in a Git worktree, execute declared checks, record evidence, score
and decide, and evaluate several candidates as one generation. It also has a
provider-neutral `AgentHarness` boundary, resource-budget and usage types,
retrieval treatments, an ACP (Agent Client Protocol) adapter, MCP (Model
Context Protocol) exposure and a local experiment ledger.

The project is deliberately staged. Current implementation status is
documented below so shipped capability remains distinguishable from the
direction being explored; the point of the project is not to pretend the
research programme is finished, but to make each claim earn evidence before it
becomes architecture.

```sh
git clone https://github.com/fiq/self-adapting-agentic-architecture
cd self-adapting-agentic-architecture
nix develop
.agentic-template/bin/gradle-command :cli:installDist
./modules/cli/build/install/saaa/bin/saaa saaa-evolve fixtures/toy-workflow \
    --behaviour-case workflow-check --max-lines 80
```

No model credentials required. Real output:

```text
  retrieval NONE  config=retrieval-config-v1 evidence=0 tokens~0
  propose    MUT-toy-workflow-fixture  enforce the draft check before publishing
  candidate  candidate-mut-toy-workflow-fixture  56bf0b9d69bae647ad7c8b68d4346e905a2d05ce
  check      workflow-check           PASSED
  score      1.00
  PROMOTE
  journal    /home/raf/…/fixtures/toy-workflow/journal.md
```

The fixture baseline deliberately fails `workflow-check.sh` and the canned
proposal fixes it, so the run promotes.

The toy fixture has one correct edit, so every passing candidate scores the
same. To compare candidates, use `fixtures/multi-answer-workflow`: several
different edits pass every required case and score differently on held-out
cases. Its README has the commands, the scores of its reference answers and
the arithmetic behind them.

## Current implementation

### Harness-agnostic execution boundary

SAAA governs an agent; it is not another general-purpose coding agent. It asks
something else to propose a change, then runs its own checks and decides promote
or discard. The thing it asks is replaceable: a local process, a direct model
API, or a coding tool such as Goose, OpenCode, Codex or Claude. Whichever it is,
SAAA keeps the route, the resource budget, the isolated worktree, the checks, the
fitness score, the promotion decision and the audit evidence.

`AgentHarness` is the boundary that makes the proposer replaceable without any
provider detail reaching the code that decides. The first adapter wraps the
existing proposer path. The first real external adapter talks to a local agent
over ACP, the Agent Client Protocol, on standard input and output; OpenCode,
Goose, Codex and Claude are each configured as a command rather than built in.
See
[`CHG-006`](specs/changes/CHG-006-agent-harness-boundary/change.toon) and the
[ACP slice](specs/changes/CHG-009-acp-agent-harness/change.toon), plus the
[architecture wiki](docs/wiki/architecture.md).

The observed setup and first real OpenCode attempt are captured in the
[ACP interoperability walkthrough](docs/acp-interoperability-walkthrough.md).

**Working** means implemented and runnable now. **Partial** means a real
implementation exists but the useful capability is incomplete. **Not
implemented** means no code.

| Capability | Status | Detail |
|---|---|---|
| Propose, isolate, commit, check, score, decide, journal | Working | one candidate per `saaa-evolve` run, or several with `--candidates` |
| Canned proposer | Working | `--profile fixture` reads `<target>/.saaa/fixture-mutation.txt` |
| Live model proposer | Partial | `--profile openai-compatible` via LangChain4j, covered by WireMock-backed acceptance tests including a filled generation, not exercised by the shipped fixture. First run against a real provider on 2026-11-07 (neuralwatt `glm-5.3-flash-flex`), which found a defect that wrote the model's diff as the workflow file; fixed by CHG-030 |
| Usage recording | Partial | every candidate's observed token counts, wall clock and response-declared model go to the journal and the `candidate_usage` ledger table, and a field nobody observed is recorded as unavailable rather than zero. An attempt in a generation that the model answered but validation then rejected has no candidate row, so its usage goes on its `generation_unevaluated` row and its journal no-evidence line instead (CHG-031); a generation's whole spend is the sum of both tables. Partial because no provider reports credits, so cost is not yet computed |
| ACP agent proposer | Partial | `--profile acp` invokes a configured local ACP-over-stdio agent; wiring and fake-harness coverage are complete, while installed-agent interoperability remains opt-in |
| Interactive harness session | Partial | `saaa sa` exposes explicit target and proposer-route selection, then runs either bounded whole-file workflow or code evolution through the existing deterministic loop |
| MCP exposure | Partial | `saaa-mcp` offers the `saaa_evolve` tool to other agents over the Model Context Protocol on standard input and output; startup and the tool's input contract are tested, client-disconnect handling is not |
| Benchmark-backed objectives | Partial | `--benchmark`/`--benchmark-budget` wire a real `JmhBenchmarkRunner` from `:cli` into `EvolveRunner`; with neither flag given the run still measures nothing, and only one static JMH benchmark class ships, and it runs with no warmup, one iteration and no forks, so a single measurement is dominated by noise rather than by the candidate |
| Behavioural-safety evidence | Partial | `--safety-probe` names checks whose pass fraction becomes the objective; a probe that did not run counts as failed. Probes grade rather than gate: unless `--required-evidence` also names it, a failing probe discards no candidate through a gate, but it lowers the promotion score and can push it below `0.80`. With no probes declared the objective is not measured, and the remaining weights are renormalised |
| Retrieval treatments | Partial | `NONE` needs nothing; `VECTOR`, `GRAPH` and `HYBRID` need Neo4j and an embedding endpoint |
| Population, ranking, selection | Partial | `--candidates N` evaluates N candidates against one baseline, one at a time, each in its own worktree, all proposed from the same retrieved evidence and scored under one scoring fingerprint. Ranking selects among the candidates the gates promoted and never overrides them, so a generation where nothing promoted records no winner. The journal and the experiment ledger carry the order, the winner, the shared scoring fingerprint, how many of N produced evidence and the spread of scores. A live proposer can fill a generation, asked for each variant by number. Two candidates are the same when their commits hold the same files, not counting the candidate's own audit record under `.saaa/`, with text files compared after tidying line endings, trailing spaces and trailing blank lines (comments kept; each duplicate marked `exact` or `tidied`; the rule is measured against a target's own checks by `project bench-identity`, `CHG-037`): the first ranks, and each later one is recorded and shown as a duplicate of it, outside the ranking, winner and spread (`CHG-032`, `Q-013`). Partial because the first live generations (2026-11-07, toy fixture, see ADR-0002) measured a spread of 0.00: without a stated goal every candidate failed the same checks, and with one all three realised the identical file under three different ids, which now ranks once. `fixtures/multi-answer-workflow` is the target with more than one good answer (`CHG-033`); its first live generation (2026-12-05, `nw5`) measured a spread of 0.16 across three distinct answers, with one duplicate recorded. Generations do not yet iterate |
| Recombination | Not implemented | `ConceptualCrossoverPolicy` exists with unit tests and is wired into no command |
| Evolving product code | Partial | `--workflow-file` accepts any regular file and an acceptance test targets a Java file; realisation is whole-file replacement, not an AST edit |

## Run locally

`nix develop` supplies Java, Gradle, Git and the Docker client. The installed
executable is always `saaa`; automation commands carry the `saaa-` prefix so
`index` and `retrieve` never appear as bare names in a tool registry. `sa` is
the deliberate exception: it is the interactive session client invoked as
`saaa sa`.

| Option | Default | Purpose |
|---|---|---|
| `--profile` | `fixture` | `fixture`, `openai-compatible` or `acp` |
| `--workflow-file` | `workflow.txt` | the file inside the target folder being replaced |
| `--behaviour-case` | required | check name that hard-gates promotion; repeatable |
| `--held-out-case` | optional | check name that runs and ranks but never decides promotion (unless `--required-evidence` also names it), so `task_success` can separate two candidates that both pass every required case; repeatable (`CHG-034`) |
| `--max-lines` | `80` | change budget; both a pre-realisation validator and the parsimony denominator |
| `--retrieval` | `NONE` | `NONE`, `VECTOR`, `GRAPH` or `HYBRID` |
| `--task` | a bounded default goal | intent passed to retrieval and to the model prompt |
| `--candidates` | `1` | how many candidates to evaluate in this generation and rank; sequential, so N costs N times the wall clock and leaves N worktrees |
| `--sealed-dir` | none | folder of checks the score never sees, run after ranking; must be outside the target's Git repository; reports agreement with the rank order and changes nothing else (`CHG-036`). Replay over saved files with `saaa-sealed <dir> <workflow>...` |
| `--run-id` | a timestamp | names the run, which is what keeps one run's candidate worktrees, branches and ids apart from another's |

Each `--behaviour-case <name>` runs `<name>.sh` in the target folder with a
one-minute timeout, and every declared case must pass, so the gate cannot be
satisfied by the first case alone. The run refuses to start unless every
declared case has an executable regular file, so a typo is never recorded as
evidence about the mutation. Checks run in a worktree created from `HEAD`, so a
new or edited check script must be committed before it can gate a run.
The mutation target must also be different from every declared check script, so
a candidate cannot rewrite the file that grades it.

With `--candidates` above one the run becomes a generation: N candidates
proposed from the same baseline, evaluated one at a time against identical
evidence, then ranked. Three things are worth knowing before using it.

- **Ranking is selection, not a second opinion on the gates.** Each candidate's
  PROMOTE or DISCARD was already decided by its own checks. The ranking only says
  which of the promoted ones is best, so a generation where nothing promoted
  records no winner rather than promoting the least bad candidate.
- **The spread is the point, not a detail.** It is the distance between the best
  and worst magnitudes in the generation. If it is zero, ranking separated nothing and the population gained you nothing. That is a useful finding, not one to hide.
- **A generation refuses to rank one candidate against itself.** Two candidates whose commits hold the same files, after tidying whitespace that no reader sees, are the same candidate: the first ranks, and each later one is recorded as a duplicate outside the ranking, winner and spread (`CHG-032`). Otherwise distinct ids and worktrees would give a ranking that looks like a population and is not one.

```
  saaa-evolve --candidates 3
        |
        +-- candidate 1 --> own worktree --> checks --> score  \
        +-- candidate 2 --> own worktree --> checks --> score   >-- rank --> winner
        +-- candidate 3 --> own worktree --> checks --> score  /
                                                                    |
                                       journal + experiment ledger <-+
                            order, winner, fingerprint, 3 of 3, spread
```

The target folder must sit inside a Git repository, because isolation uses
`git worktree`. A discarded candidate is a successful run and exits 0; a
non-zero exit means the run itself failed, including a generation where no
candidate produced evidence. For a live proposal, set the three
model variables in [configuration](#configuration-and-environment-variables) and
pass `--profile openai-compatible`. For an ACP-compatible local agent such as
OpenCode, Goose, Codex or Claude, set `SAAA_ACP_COMMAND` and optionally
`SAAA_ACP_ARGS`, then pass `--profile acp`. The agent proposes a mutation; it
does not decide promotion, and the result still passes deterministic
validation, candidate isolation, checks and scoring.

### Interactive `sa` session

Start the SAAA-owned control-plane session with:

```sh
./modules/cli/build/install/saaa/bin/saaa sa
```

It accepts line-oriented commands, so it also works in a pipe or scripted
terminal transcript:

```text
capabilities
target HARNESS_WORKFLOW /path/to/workflow-repository
route fixture
evolve workflow.txt workflow-check
quit
```

`evolve` accepts more than one behaviour case: every whitespace-separated name
after the workflow file becomes its own declared check. A command that fails is
reported as an `error` line and the session stays open; only end-of-input or an
explicit `quit` closes it.

`target CODE /path/to/repository` uses the same current whole-file realization
and declared behaviour checks. It is useful for bounded experiments, but it does not claim code mutation that understands the syntax tree (AST-aware) or targets one language. `route` exposes the
already configured `fixture`, `openai-compatible`, and `acp` profiles; it does
not select a model automatically. MCP remains the agent-host surface, while
`saaa sa` is the primary interactive user experience.

Naming rules, the symlink restriction and the two ways a repeat run collides are
in [docs/wiki/operations.md](docs/wiki/operations.md).

### A discard

The fixture proposer reads `.saaa/fixture-mutation.txt` from your working tree
rather than from `HEAD`, so editing it changes the proposal without a commit.
Give it a body that changes a line but leaves `draft-check: skip` in place, and
the same command gives:

```text
  check      workflow-check           FAILED
  score      0.00
  DISCARD
```

Nothing in your files broke. The candidate lived in its own worktree.

## What one run leaves behind

- **A candidate commit** on `candidate/<workflow>-<mutation>`, holding the
  realised file plus `.saaa/candidates/<candidate>.toon` bookkeeping: baseline,
  mutation, and for a live proposer the prompt digest, prompt, raw response and
  token counts.
- **`journal.md`**, appended in the target folder:

  ```markdown
  ## 2026-08-04T07:36:54.889592334Z  candidate-mut-toy-workflow-fixture

  **Hypothesis** enforce the draft check before publishing

  | | |
  |---|---|
  | commit | 56bf0b9d69bae647ad7c8b68d4346e905a2d05ce |
  | checks | workflow-check PASSED |
  | score | 1.00 |
  | decision | PROMOTE |

  Scored 1.00 against a threshold of 0.80.
  ```

- **`experiments/ledger/<candidate>-<digest>.toon`**, a Git-visible envelope
  carrying subject and process repository revisions, mutation and retrieval
  strategy ids, changed paths, checks, benchmarks, fitness and decision. It
  excludes prompts, raw responses, embeddings and reasoning, and can rehydrate
  the memory tables used to rebuild Neo4j.
- **Rows in `.saaa/experiments.sqlite`**, one per objective and gate, plus
  **`docs/wiki/experiments.md`** regenerated from the envelopes as a readable
  projection that states it is not authority or ranking weight.

Every claim there is attached to a commit you can check out and re-measure.

Promotion writes none of your files. It records a decision and leaves the branch
in place; `main` is untouched, and there is no flag, no port method and no merge
string in the deterministic layer that turns a score into a merge. Three tests
hold that line, listed in [docs/wiki/testing.md](docs/wiki/testing.md).

## Fitness and the decision

A candidate that fails a gate keeps its score. The decision stays binary and
un-tradeable — a failing gate always discards, whatever the score says — but the
number is recorded rather than zeroed, so among candidates that already failed a
near miss stays distinguishable from a total miss. That is the ordering `CON-002`
describes, and it is what lets a later population choose which failure to mutate
from. A discarded candidate can therefore show a score above the promotion
threshold; the decision, not the number, is what promotes. In code those facts
travel together as one `FitnessScore`, whose ordering puts a promotion ahead of
a discard before comparing their magnitudes.

With `--operator`, the CLI passes a mutation contract to the scorer, and each
`--required-evidence` id becomes a gate in addition to the ones below: the named
check must exist and pass, and the score is weighted against the contract's own
objective set. A run without `--operator` takes the contractless path, which
applies only the gates below and the shared objectives. See `RISK-002`.

```text
candidate --> hard gates pass? --no--> discard
                    |
                   yes
                    v
            promotion score >= 0.80? --no--> discard
                    |
                   yes --> promote

eligible(c)  = every hard gate passes
fitness(c)   = Σ weight_i × objective_i(c) / Σ weight_i     (measured objectives only)
promotion(c) = fitness(c) with held-out cases left out of task_success and, with one run,
               held-out timeouts left out of reliability
promote(c)   = eligible(c) and promotion(c) >= 0.80
```

### Hard gates

Fail one and the candidate is discarded, whatever else is true. A gate cannot be
traded against a high score elsewhere.

A discarded candidate still keeps its weighted score. The score says how close it
got; the decision says what happened to it. So a candidate can be recorded at 0.90
and still be discarded. `FitnessScore` keeps both facts together, while retaining
the raw magnitude lets a population tell a near miss apart from a total failure.

| Gate | Fails when |
|---|---|
| `subject.invariant.deterministic_checks` | a gating check failed, or no check evidence was produced at all; held-out cases, safety probes and repeat runs do not gate this one, though any check named by `--required-evidence` gates through the contract |
| `subject.invariant.required_behavior_cases` | no `--behaviour-case` was given, or one failed or produced no evidence of its own on its first run |
| `subject.invariant.required_objective_scores` | a measured objective is missing, or is not a finite number in `[0, 1]`; unmeasured objectives are left out, not failed |
| `subject.invariant.non_empty_realization` | the candidate commit changed no file outside its own `.saaa/` bookkeeping |

Absent evidence counts as failure everywhere: a behaviour you asked for and got
no proof of has not been shown to hold. The empty-realisation gate exists
because parsimony rewards the smallest diff, so without it a candidate that
changed nothing would score best of all, on evidence about a baseline it never
touched. Gate outcomes are written into the result map after the measured
scores, so evidence content cannot overwrite a recorded gate outcome; a jqwik
property asserts that, not just an example.

### Weighted objectives

Weights live in `MutationOperatorPolicy.DEFAULT_OBJECTIVES`, identical for every
mutation operator so candidates stay comparable. Values are derived in
`PhenotypeBridgeScorer`.

| Objective | Weight | Derived from | Varies between eligible candidates? |
|---|---:|---|---|
| `subject.objective.task_success` | 0.40 | fraction of declared behaviour cases that passed, counting cases named by `--held-out-case` | Yes, when held-out cases are declared |
| `subject.objective.reliability` | 0.20 | pass fraction across repeated runs of each behaviour case, set by `--reliability-runs`; with one run, `1.0` unless check evidence has status `TIMED_OUT` | Yes, when repeats are asked for |
| `subject.objective.cost_latency_budget` | 0.20 | worst `budget / measured` over benchmarks, clamped to `[0, 1]`; not measured, so left out of the score, unless a benchmark ran against a declared budget | Only when `--benchmark`/`--benchmark-budget` are given |
| `subject.objective.behavioral_safety` | 0.10 | pass fraction of the checks named by `--safety-probe`; not measured, so left out of the score, when none are declared | Yes, when probes are declared |
| `subject.objective.parsimony` | 0.10 | `1 - (linesChanged / --max-lines)`, clamped | Yes |

Only measured objectives count: their weighted sum is divided by their total
weight. The threshold compares against the promotion score, which equals that
score when no held-out case is declared (see below); the console report rounds
the score to two decimals for display only, so `0.7950` cannot promote.

From the run above: the fixture replaces one line of `workflow.txt`, counted as
one removed plus one added, so parsimony is `1 - 2/80 = 0.975`. No safety probe
or benchmark was declared, so those two are left out: the score is
`(0.40 + 0.20 + 0.0975) / (0.40 + 0.20 + 0.10) = 0.6975 / 0.70 = 0.9964…`, reported as `1.00`.

### Why two of those five decide nothing unless asked, and how the largest one was freed

`subject.objective.task_success` used to duplicate its own gate. Every declared case had to pass to
clear `subject.invariant.required_behavior_cases`, so the passed fraction was `1.0` by construction
and the largest weight in the scorer could not tell two promoted candidates apart.

`--held-out-case` is the answer to it. A held-out case runs and is recorded like any other, and it
counts towards `task_success`, but it decides no gate. A candidate that passes every required case
is still eligible when a held-out case fails — it simply scores lower for it.

That was not a matter of relaxing the gate. There are two gates that judge behaviour and they read
different lists: `subject.invariant.deterministic_checks` reads the checks a run executed, while
`subject.invariant.required_behavior_cases` reads the behaviour-case list that `task_success` is
also computed from. Held-out cases are the one kind of check that has to feed the objective and stay
out of the gate at the same time, so the two views of that list are separated in
`PhenotypeEvidence`.

Two consequences worth knowing before declaring one.

- **A held-out case must run to mean anything.** A declared case that produced no evidence is
  recorded as failed, so one whose script never executed would lower the score from absence rather
  than from measurement. The suite asserts execution separately, before trusting any assertion about
  the score.
- **A held-out case ranks; it never decides.** Since `CHG-034` the decision uses two numbers. The
  *promotion score* is the weighted score computed as if no held-out case had been declared, and it
  is what the `0.80` threshold reads. The *fitness* counts held-out cases, and it is what is stored,
  ranked and reported. So a candidate that passes every required case but fails every held-out case
  can still promote, with a lower fitness than one that passes them. Before `CHG-034`, with one
  required and one held-out case, a single held-out failure took the score from `1.00` to `0.71`
  and discarded the candidate (`RISK-010`). When the two numbers differ the console and journal print both, so a promotion
  with a fitness under `0.80` shows why.

`subject.objective.reliability` used to have the same problem, and `--reliability-runs` is the
answer to it. Ask for more than one run and each behaviour case is executed that many times. The
first run gates exactly as before; the extra runs are graded, and the objective becomes the fraction
of runs that passed.

So a candidate that passes eight of ten runs is still eligible — it met the gate — but scores `0.8`
where a candidate passing all ten scores `1.0`. Both promote if their promotion scores reach
`0.80`, and they no longer look identical afterwards. That is the point: choosing which of two winners to breed from needs them to differ.

A flaky run does not fail a *gate*: the repeats are withheld from the checks gate in the same way
safety probes are. But grading is not immunity. A graded objective moves the weighted sum, and a sum
below `0.80` is discarded whatever produced it — so a candidate unreliable enough still loses, by the
threshold rather than by a gate. The same is true of a failing safety probe. What changed is which
question decides: a gate asks "is this eligible at all", the threshold asks "is it good enough".

Withholding narrows the gate only, never the record: every run stays in the evidence, so a lowered
score can be traced to the run that lowered it.

With a single run the objective keeps its old meaning — `1.0` unless a check records structured
`TIMED_OUT` evidence — so a run that does not ask for repeats scores as it did before — though a behaviour case or probe
named with a `.run<number>` suffix is now rejected outright, because such a name would collapse onto
another when runs are grouped. Making it a pass fraction
at one run would simply have duplicated `task_success`, which is already the pass fraction of the
same cases. The diagnostic summary still contains timeout text, but candidate-controlled stdout
cannot spoof reliability.

`subject.objective.cost_latency_budget` varies only if the run asks it to. `EvolveRunner` now takes
an injected `BenchmarkRunner`, and `saaa-evolve` accepts repeatable `--benchmark
name=jmh-include-regex` and `--benchmark-budget name=value` options; `:cli` has a Gradle dependency
on `:benchmarks` for exactly this wiring. With neither flag given, `EvolveCommand` still passes the
constant empty benchmark runner and an empty budget map, so an ordinary run measures nothing and the
value stays at its `1.0` starting point — this is the stock behaviour and every example above this
section uses it. `JmhBenchmarkRunner` is real, integration-tested, and now reachable from the CLI;
`modules/benchmarks` ships exactly one JMH benchmark class, `WorkflowGraphBenchmark`, so what can be
measured today is a fixed microbenchmark of SAAA's own domain code, not a benchmark of whatever the
candidate's mutated file contains — `:benchmarks` compiles once, ahead of any candidate, and
`JmhBenchmarkRunner.runBenchmarks` does not read the candidate at all. A benchmark with a zero value
or no configured budget is skipped rather than failed, so partial or absent benchmark evidence is
invisible rather than a gate failure.

`subject.objective.behavioral_safety` is the pass fraction of the checks named by `--safety-probe`. With no probe declared it is not measured and carries no weight; SAAA evaluates no safety property you did not name.

`subject.objective.parsimony` is the one that always varies, with no flag needed. `linesChanged`
comes from the candidate commit against its first parent through JGit, summing `lengthA + lengthB`
per edit, so a one-line replacement counts as 2. Paths under `.saaa/` are excluded so bookkeeping
does not inflate the diff; everything else counts, including generated files and reformatting. At
or above `--max-lines` it clamps to 0.0, and `--max-lines` is also a pre-realisation validator, so a
patch exceeding the budget is rejected before a candidate exists and the run exits non-zero.

So with one run, no safety probe and no benchmark, an eligible candidate's promotion score
cannot fall below `(0.40 + 0.20) / 0.70 ≈ 0.857`: every required case passed, reliability is
`1.0`, and parsimony at worst is `0.0`. Three things can pull it below `0.80`: failing repeat runs
(`--reliability-runs`), failing safety probes (`--safety-probe`), and a benchmark over its budget
(`--benchmark` with `--benchmark-budget`). For the last, the CLI acceptance test
`EvolveCommandAcceptanceTest.wiresARealBenchmarkRunnerSoAnOverBudgetMeasurementDiscardsAnOtherwisePromotingCandidate`
demonstrates an otherwise-promoting candidate discarded this way. Without any of those three, the
gates alone decide and the score is a record. `PhenotypeFitnessScorer` underneath compares
properly and the golden corpus exercises both sides of the threshold, and now one CLI path can too.

### The limitation of deterministic fitness

A fixed decision is reproducible. It is not automatically a good decision.

The machinery earns its cost only when the fitness function reflects the
behaviour that matters, separates better candidates from merely passing ones,
uses evidence independent of whatever proposed the change, resists gaming, is
cheap to run repeatedly, treats absent evidence as visible failure, and stays
versioned. SAAA currently manages the last two.

A candidate can optimise the checks rather than the intended behaviour when the
checks are weak or observable. Here is what limits that risk: check scripts come from `HEAD`, so a candidate cannot add the script that grades it in the same run; a check program named by path must be inside the worktree and must not be a symlink; the check environment is scrubbed to `PATH`, `HOME`,
`LANG`, `LC_*` and `JAVA_HOME` with provider credentials denied, and an
acceptance test asserts a candidate reading the API key sees the empty string;
the MCP input schema is closed against fields that would force promotion,
override a gate, request a merge or carry credentials. What does not: the check
process is not sandboxed, so it keeps whatever filesystem and network access
launched it. This narrows the obvious routes rather than solving anything.

Ranking several candidates on identical evidence and selecting among the ones the
gates promoted are implemented (`--candidates`). Iterating generations and
recombining ideas from evaluated parents are not, and the current score should not
be read as if they were.

## Why this shape

In the 1990s genetic programming was already running this loop: produce many
candidates, score each against a fitness function, keep what scores well,
recombine ideas from the survivors, repeat. It needed a strong fitness function,
cheap evaluation and willingness to throw candidates away. None of the three is
free. The first is the one this repository is about.

Agentic systems have plenty of deterministic scaffolding: tool calls, MCP
servers, skills, static analysis, tests, CI. The step that decides is not part
of it. Scaffolding produces inputs, a model produces the verdict, and encoded
constraints then drift towards whatever is cheap to express while everything
harder goes back into reasoning or into model-graded checks. Ask twice and you
get two answers with no shared axis to compare them on, so a good idea inside a
rejected attempt rarely survives into the next one.

That last part is the argument for a population, and also why recombination sits
behind single-candidate evaluation rather than beside it. Recombining unreliable
evidence produces unreliable children.

So SAAA moves the deciding step into fixed code, and the work becomes growing a
fitness function that can carry it. The
[audit above](#why-two-of-those-five-decide-nothing-unless-asked-and-how-the-largest-one-was-freed) is how far that has
actually got: one measured objective out of five.

The second input is
[Comprehension at AI Speed](https://www.infoq.com/articles/ai-speed-context-store-architecture/)
(InfoQ, 2026-07-14): the bottleneck is durable context living in the repository
rather than a chat window. Hence evidence, decisions and journal as versioned
files beside the code being evolved.

## Compared with an agent plus CI

For one change against a repository with strong tests and CI, a capable coding
agent already provides much of this workflow.

The intended differentiator is what a single adjudicated change cannot give you:

```text
several candidate variants
        + identical external evidence
        + fixed comparison
        + retained experiment history
```

All four now exist as mechanism. A generation of `--candidates N` evaluates N
variants against identical evidence and ranks them, and a live model can fill it.
What is not yet shown is that the differentiator pays. The first live
generations, on the toy fixture, measured a spread of 0.00 (ADR-0002 records
the runs), so on that target the population bought nothing: the model either
missed what the check accepts or converged on one file. Whether it pays on a
target with room for genuinely different good answers is still open.

## Architecture

All Java lives under `modules/`, in layers named for what they may know.
Dependencies point inward: `cli` and `adapters` may reach `deterministic`,
`deterministic` may reach `domain`, and `domain` may reach nothing. `cli` is
also the composition root, so it is the only layer allowed to depend on both
port-implementing layers, `adapters` and `benchmarks`, in order to wire a
chosen `BenchmarkRunner` implementation into `EvolveRunner`; `adapters` and
`benchmarks` do not depend on each other.

Two different things enforce that, and neither covers the other. Gradle enforces
the declared module edges, so importing a type your module does not depend on is
a compile error. `check-architecture-boundaries` scans source text for provider
and benchmark imports, so a forbidden import inside an allowed edge fails the
check. Adding a new Gradle edge — declaring `:adapters -> :benchmarks`, say —
would satisfy both and is caught by review, not by tooling.

```text
cli -> deterministic -> domain
 |           ^
 |           |
 +--> adapters and benchmarks implement ports
```

`MutationEvaluationLoop` sits in `deterministic` and talks only to ports:
`MutationProposer`, `EvidenceRetriever`, `CandidateWorkspace`, `CheckRunner`,
`BenchmarkRunner`, `FitnessScorer`, `ExperimentMetadataStore` and
`CandidateDecisionSink`. The port wiring, module table and extension points are
in [docs/wiki/architecture.md](docs/wiki/architecture.md); the boundary rules
are in
[docs/architecture/module-boundaries.md](docs/architecture/module-boundaries.md).

`CandidateDecisionSink` exposes no merge operation, so promotion cannot become
an automatic merge through adapter configuration.

## Run with containers

There is no application image. ADR-0004 revisits the earlier container and
vector deferrals only for one optional, on-demand Neo4j Community dependency
used by retrieval experiments:

```sh
export SAAA_NEO4J_PASSWORD='choose-a-local-password'
nix develop --command docker compose up -d --wait neo4j

nix run . -- saaa-index build --role SUBJECT_AND_PROCESS
nix run . -- saaa-retrieve \
    --repository . --task 'preserve deterministic fitness' \
    --mode GRAPH --exact ARCH-001

nix develop --command docker compose down
```

Retrieval requires the projection revision, query revision and working-tree
fingerprint to match exactly, so run `saaa-index update` after any repository
change; it fails closed rather than serving stale evidence under the requested
treatment.

The image is pinned by digest, HTTP and HTTPS are off, authenticated Bolt binds
`127.0.0.1` only, `no-new-privileges` is set and no plugins are installed. On
2026-08-02 Trivy 0.72 found no high or critical operating-system findings in
that image and ten unique high Java dependency findings, whose published fixed
versions are newer than anything Neo4j currently ships. RISK-005 tracks them.
That is containment, not absence, so do not expose this topology to an untrusted
network.

Topology, the volume and password trap, repository roles, the
`lineage-novelty-v1` retention policy, historic reinflation, the JGit fallback
and `saaa-ablate retrieval` are all in
[docs/wiki/operations.md](docs/wiki/operations.md).

## Tests

```sh
.agentic-template/bin/project test
.agentic-template/bin/project lint
.agentic-template/bin/project component-test
.agentic-template/bin/project integration-test
.agentic-template/bin/project graphrag-integration-test
```

`lint` is the architecture-boundary fitness function guarding this repository:
model-provider imports may not appear in `modules/domain` or
`modules/deterministic`, and it fails when a scanned layer directory is missing,
so a rename cannot make it pass vacuously. The Neo4j tests are opt-in behind
`SAAA_NEO4J_INTEGRATION`, so a plain `integration-test` skips them. What each
suite covers is in [docs/wiki/testing.md](docs/wiki/testing.md).

## Configuration and environment variables

No model-provider configuration is committed. Configure only the boundary you
are using; local Git and SQLite defaults need nothing.

| Variable | Purpose |
|---|---|
| `SAAA_MODEL_BASE_URL` | OpenAI-compatible chat endpoint for `--profile openai-compatible` |
| `SAAA_MODEL_API_KEY` | model credential |
| `SAAA_MODEL_NAME` | model id |
| `SAAA_ACP_COMMAND` | executable for the opt-in `--profile acp` local agent |
| `SAAA_ACP_ARGS` | whitespace-separated arguments for that ACP executable; shell quoting is not interpreted |
| `SAAA_ACP_INPUT_TOKENS` / `SAAA_ACP_OUTPUT_TOKENS` | remaining token budget supplied to the ACP request; ACP currently reports zero token usage |
| `SAAA_ACP_CREDITS` | remaining credit budget supplied to the ACP request; ACP does not report billing yet |
| `SAAA_ACP_WALL_CLOCK_MILLIS` | wall-clock deadline for one ACP invocation (default `120000`) |
| `SAAA_ACP_RETRIES` | retry allowance recorded in the request; automatic retry is not yet performed |
| `SAAA_NEO4J_PASSWORD` | credential shared by Compose and the graph adapter |
| `SAAA_EMBEDDING_*` | `BASE_URL`, `API_KEY`, `MODEL_ID` and `DIMENSIONS` for `VECTOR` and `HYBRID` indexing |
| `SAAA_PROCESS_REPOSITORY` | SAAA process checkout when evolving a different subject repository; defaults to the subject |
| `SAAA_MEMORY_*` | `POLICY_ID` plus the slot counts bounding the hot graph |

The experiment database path is not configurable: it is
`.saaa/experiments.sqlite` at the Git root of the target repository.

## Known limitations

Beyond the fitness gaps above:

- `journal.md` is written into your target folder, so the command writes outside
  its own repository. This repository's `.gitignore` covers `**/journal.md`.
- Reporters print only check name and status, so a behaviour case that fails for
  its own reasons shows no diagnostics.
- The MCP server accepts any local Git repository visible to the stdio process
  and runs check scripts from it. Fine for a local developer tool, unsafe as-is
  for anything remote or multi-user.
- The non-empty realisation gate rejects a no-op candidate but says nothing about
  whether the change is meaningful; a whitespace edit passes it.
- The `MutationContract` and `MutationContractValidator` stack runs parallel to
  the wired `Mutation` and `MutationValidator` ports. `Mutation.patch` is
  recorded as transitional with no migration step scheduled.
- Token counts are captured but no price schedule is configured, so ablation cost
  falls back to token count.

## Infrastructure and deployment state

Local topology is Nix plus Gradle, Git, SQLite and optional on-demand Neo4j
Community. The deployment target is `local_cli`. Infrastructure as code is not
applicable until a remote execution or deployment target is chosen.

## Deliberate non-goals

- OpenSearch, generic vector platforms or production retrieval infrastructure
- AST mutation
- LSP integration
- distributed workers
- automatic production deployment

Each is recorded as deferred in `PROJECT_PROFILE.toon` with revisit conditions.

## Roadmap

Three layers, detailed in
[ADR-0002](docs/decisions/0002-three-layer-vision.md): evolve a
workflow or prompt file (shipped, for one candidate or a generation; the first live
generations measured no spread on the toy fixture, and the first on the multi-answer
fixture a spread of 0.16); SAAA as a tool an
outer agentic loop calls (`saaa-mcp` serves it, the planning loop is not built);
the same loop on product code gated by existing tests and benchmarks
(`--workflow-file` can target a Java file, but realisation is whole-file
replacement and no benchmark gating exists).

Population and conceptual crossover stay foundation slices that upgrade all
three at once. Both needed the same thing first, and it is the thing described
in [Why this shape](#why-this-shape): objectives that actually vary between
passing candidates. Ranking candidates on a score that cannot separate them
would be theatre.

`--held-out-case` supplies that variation for the largest objective, so the
score can now separate two candidates that both pass every required case. What
it does not yet supply is evidence that the resulting order is any *good*.
Showing that needs a third kind of evidence the scorer never sees — a sealed set
the ranking is checked against afterwards — because a case that feeds the score
cannot also be the proof that the score ranked well. Until that exists, the
honest claim is that ranking has become possible, not that it has been shown to
be useful.

## Agent startup

Fresh agent sessions must run `.agentic-template/bin/project startup`, confirm
that `AGENTS.md` was read from disk, then continue from the operating contract.
For non-trivial work, read `HANDOFF.toon`, `PROJECT_PROFILE.toon`,
`docs/context-store.md` and `.agents/knowledge/index.md` before planning or
implementation.

## Documentation IA

| Need | Start with | Then read |
|---|---|---|
| Continue current work | `.agentic-template/bin/project backlog` | `HANDOFF.toon` |
| Understand architecture | `docs/architecture/module-boundaries.md` | `PROJECT_PROFILE.toon` |
| Plan a behavior change | `specs/README.md` | `specs/changes/` |
| Validate work | `docs/validation.md` | `.agentic-template/bin/project check` |
| Maintain context | `docs/context-store.md` | `.agents/knowledge/` |
| Check documentation drift | `.agentic-template/bin/project check-wiki` | `docs/wiki/` |

## Context store

The repository is the durable context store: structure in `AGENTS.md`, this
README and `PROJECT_PROFILE.toon`; lineage in `HANDOFF.toon`, ADRs and
`.agents/knowledge/`; behavior in specs and tests; conformance in repository
checks, CI and architecture fitness functions. The model is described in
[docs/context-store.md](docs/context-store.md).

Do not add an external vector store or SaaS memory layer by default. Add one
only when project evidence justifies it and `PROJECT_PROFILE.toon` records the
decision.

## Development lifecycle

Work flows from a narrative or `/ideate` into a structured change spec, then a
boundary-first acceptance test, implementation, review, validation, handoff and
knowledge upkeep. Meaningful behavior changes update the spec and validation
evidence in the same change. Default integration is branch plus PR; the
tool-unavailable fallback is in `AGENTS.md`.

## Important decisions and documentation links

- `PROJECT_PROFILE.toon` records current evidence-backed architecture state.
- `docs/architecture/module-boundaries.md` records module boundaries.
- `docs/context-store.md` records the repo-native context-store model.
- `docs/decisions/0006-budget-aware-harness-optimisation.md` records the
  proposed budget-aware harness-optimisation direction: SAAA as the harness
  control plane rather than another agent runtime.
- `specs/capabilities/CAP-001-mutation-fitness-loop.toon` records the first
  living capability.
- `specs/changes/CHG-001-mutation-fitness-loop/` records the first accepted
  implementation slice.
- `specs/changes/CHG-002-live-loop-policy/` records the live-loop policy: the
  operator set, the mutation-contract envelope and the fitness objectives.
- `specs/changes/CHG-006-fitness-signal-identifiers/` records the typed fitness
  identifier scheme.
- `specs/changes/CHG-008-structured-reliability-evidence/` records reliability
  deriving from structured check status rather than summary text.
- `specs/changes/CHG-014-contract-aware-scoring/` records the contract-aware
  scorer entry point, which is not wired into the CLI.

## AI-assisted delivery statement

AI agents may assist delivery, propose changes and run checks. Deterministic
validation, fitness scoring, promotion and rollback remain outside model
authority. The operating contract lives in `AGENTS.md`.
