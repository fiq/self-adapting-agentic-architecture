# Measurements

Runs that were actually made, and what they showed. Hand-written.

> Authority stays with `ADR-0002` and `ADR-0006`, where each run is recorded.
> [Experiment memory](experiments.md) is a separate, generated page built from
> `experiments/ledger/*.toon`; this repository commits no ledger envelopes, so
> its tables are empty here.

## Live proposer on the toy fixture, 2026-11-07

Four generations of three candidates each, against neuralwatt
`glm-5.3-flash-flex`, runs `nw1` to `nw4` (`ADR-0002`, "First measurement").

| Run | Outcome |
|---|---|
| `nw1`, `nw2` | Invalid. The prompt asked for "patch text" and the realiser wrote the model's diff as the whole file. Fixed by `CHG-030`. |
| `nw3` | Three candidates, each replacing the whole file, all failing the same two checks. Spread (the gap between the best and worst score in the generation) 0.00. |
| `nw4` | Three candidates, all PROMOTE at 0.99, all the identical file under three ids. Spread 0.00. |

- **What it showed:** the variant ask did not produce variation, and the old
  sameness rule ranked one answer as three (`Q-013`).
- **Fix:** `CHG-032` identifies candidates by the files their commits hold, so
  `nw4` would now rank one candidate and record two duplicates.
- **Cost seen (`ADR-0006`, slice 0):** about 380-400 input and 400-1500 output
  tokens and 10-65 s of wall clock per candidate. This is cost per candidate,
  not per successful task.
- **Rejected attempts:** in the first two live generations one ask in three was
  answered, then rejected by validation. Since `CHG-031` its usage is recorded.

## Reference answers on the multi-answer fixture

`fixtures/multi-answer-workflow` (`CHG-033`) has three hand-written answers.
Each passes every required case. Held-out cases separate them.

| Answer | Score |
|---|---:|
| best | 0.989 |
| middle | 0.911 |
| lowest | 0.833 |

- **What it shows:** the scorer can separate candidates on this target.
- **What it does not show:** that a live model will produce different answers.
  That needed a live run; `nw5` below is the first.
- **Margin:** the lowest clears the 0.80 threshold by about 0.033. Since
  `CHG-034` that margin no longer matters for promotion: held-out cases rank
  candidates and never decide whether they promote.

## Live proposer on the multi-answer fixture, 2026-12-05

One generation of five candidates against neuralwatt `glm-5.3-flash-flex`, run
`nw5` (`ADR-0002`, "Second measurement"). The task named only the required
behaviour; the held-out cases were not described to the model.

| Candidate | Edit | Score | Outcome |
|---|---|---:|---|
| c4 | review, tests, canary | 0.99 | rank 1 |
| c2 | same as c4 plus a trailing newline | 0.99 | rank 2 |
| c3 | review, tests, canary, email, automatic recovery | 0.98 | rank 3 |
| c1 | review only | 0.83 | rank 4 |
| c5 | same file as c3 | 0.98 | duplicate of c3, not ranked |

- **Spread 0.16**, the first live generation that could come out the other way
  and did.
- **Three distinct answers.** c5 was caught as a duplicate; c2 and c4 differ
  only by a trailing newline and were not. Since `CHG-037` they would be: c2
  would be recorded as a duplicate of c4, marked `tidied`.
- **Cost:** 2,445 input and 5,022 output tokens, about 47 s of model time, no
  rejected asks.
- **Not shown:** that the order is right. That needs a sealed check: tests the score never sees, run after ranking. See below.

## Sealed check on the nw5 candidates, 2026-12-30

Four sealed checks (`fixtures/multi-answer-workflow-sealed`, set
`eacc66addafb70da`), committed before any run, replayed with `saaa-sealed`
over the nw5 candidates rebuilt from the table above (`CHG-036`). No model
was called.

| Rank | Candidate | Sealed passed |
|---:|---|---:|
| 1 | c4 (review, tests, canary) | 2/4 |
| 2 | c2 (same as c4 plus a trailing newline) | 2/4 |
| 3 | c3 (five knobs) | 4/4 |
| 4 | c1 (review only) | 0/4 |

- **3 pairs agree, 2 disagree, 1 tied.** Both disagreements involve c3, which
  the score ranked third on parsimony and the sealed checks rate best.
- **Reference answers** (`answers/`): 2 agree, 0 disagree, 1 tied.
- **Limits:** four candidates, a rebuilt generation, and two of the four
  sealed checks combine held-out signals. Evidence, not a verdict.

## Candidate identity rule, 2026-12-30

`saaa-bench-identity` (`CHG-037`) applies ten small edits to the workflow and
the three answers of `fixtures/multi-answer-workflow` and asks, for each pair,
whether the identity rule merges them and whether the 7 fixture cases and 4
sealed checks still give the same results. A merge is unsafe if the results
differ, or if the edit is a comment change, because the proposer reads comments
in the next round.

| Rule | Unsafe | Harmless edits merged |
|---|---:|---:|
| exact bytes (before `CHG-037`) | 0 | 0% |
| **tidy text** (line endings, trailing spaces, trailing blank lines) | **0** | **43%** |
| also drop comments | 4 | 57% |
| read it the way the checks do | 4 | 100% |

The tidy-text rows come from the command; the others from the spike that chose
it (`specs/changes/CHG-037-identity-and-promotion-ledger/proposal.md`). Still
not merged by tidy text: a blank line between lines, spacing around `:`, key
case, field order. Merging those safely needs a rule that reads the file the way
its checks do and keeps comments; that is planned (`CHG-037` T5), not built.

## Not yet measured

- **GraphRAG benefit:** no run compares `NONE`, `VECTOR`, `GRAPH` and `HYBRID`
  retrieval with a real proposer and embedding provider (`HANDOFF.toon`,
  `ADR-0004`).
