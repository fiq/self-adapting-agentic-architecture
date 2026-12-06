# CHG-034: Held-out cases order candidates and never decide promotion

## Why

`RISK-010`: a held-out case gates nothing directly, but it lowers
`task_success`, and promotion also needs the score to reach 0.80. On the toy
fixture one held-out failure turns a passing candidate from 1.00 PROMOTE into
0.71 DISCARD. The `--held-out-case` help says it "gates nothing", which is true
of the gates and false of the decision.

Decision (user, 2026-12-05): a held-out case may **not** flip PROMOTE to
DISCARD.

## Intent

```text
gates pass? ──no──> DISCARD
     │yes
promotion score (held-out cases left out) >= 0.80? ──no──> DISCARD
     │yes
PROMOTE, ranked by fitness (held-out cases counted)
```

- **Decide** on the promotion score.
- **Rank and record** the fitness, as today.
- **Say both** in the journal and console.

## Non-goals

- Threshold or weight changes.
- A sealed post-ranking test set.
- `RISK-008`.

## Related knowledge

`RISK-010`, `RISK-008`, `ADR-0002`, `CON-002`, `PAT-004`.
