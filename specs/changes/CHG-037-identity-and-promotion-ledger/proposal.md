# CHG-037: Tidy-text candidate identity, promotion score in the ledger, identity benchmark

## Why

Two debts block roadmap step S2 (an archive of the best answers kept across rounds):

- **DEBT-001.** The ledger stores fitness and decision but not the promotion score, so a reader
  of the ledger alone cannot see why a candidate whose fitness is below 0.80 promoted. The journal
  shows it; the ledger does not.
- **DEBT-004.** Two candidates differing only by a trailing newline count as distinct (nw5 c2 and
  c4). An archive would fill with near-copies.

## Evidence for the identity rule (spike, 2026-12-30)

41 pairs: the baseline and three reference answers of `fixtures/multi-answer-workflow`, each with
11 small edits. A merge is unsafe when the two files give different results on the 7 fixture cases
and 4 sealed checks, or when the edit is one expected to change meaning. A comment edit is expected
to change meaning: the proposer reads the whole file in the next round, so a comment carries intent
into later mutations even when no check reads it.

| Rule | Unsafe | Harmless edits merged |
|---|---:|---:|
| N0 exact bytes (today) | 0 | 0% |
| N1 ignore end-of-file newlines | 0 | 14% |
| N2 tidy text: line endings, trailing spaces, trailing blank lines | 0 | 43% |
| N3 N2 and drop comments | 4 | 57% |
| N4 parse it the way the checks read it | 4 | 100% |

A deliberately wrong rule (keys only, values ignored) scored 8 unsafe, so the benchmark can fail.

N3 and N4's unsafe merges are all comment edits. A first run that treated comment edits as a
judgement call scored them 0; that was wrong for this system, because a model is always one of the
file's readers.

Decision: **every reader of a file decides what counts as a change, and the model is always one.**
N2 keeps comments and every line's words, so it is the default. A parsed-meaning rule (T5) is
planned only in a form that keeps comments as part of identity; it is not built here.

Limits: one fixture, synthetic edits; passing the same checks is necessary, not sufficient, for
two files to be the same answer.

## What changes

- Candidate identity hashes each text file after N2 tidying; binary files (any NUL byte) by blob
  id as today. The exact (untidied) identity is still computed, and each duplicate records whether
  it was exact or matched only after tidying.
- The ledger stores the promotion score (migration 8).
- `saaa-bench-identity` runs the fixed edit list through the production identity rule and the
  target's own checks, prints JSON, and exits non-zero on any unsafe merge. It is reusable on any
  fixture with case scripts, so it can later be a metric for evolving SAAA itself.

## Not in scope

- N4 parsed-meaning identity and reader routing (T5, planned).
- Pareto archive (S2).
