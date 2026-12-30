# CHG-036: Sealed post-ranking check

## Why

Held-out cases feed the fitness, so "c4 ranks first" only means "c4 scored
best". Nothing independent says the order is right. Roadmap step S1 (`DEBT.toon`)
and the mission's held-out evaluation tier both need checks the score never sees.

## Intent

```text
generation ranked (unchanged) ──► sealed checks on each ranked candidate ──► agreement report
                                    (scripts outside the target repo)         (journal, console, ledger)
```

- **Sealed results feed nothing**: not the decision, rank, fitness, memory or retrieval.
- **Versioned**: the sealed set is identified by a hash of its files.
- **Evidence, not verdict**: with few candidates the agreement is noisy; it is reported, never acted on.
- **Replay**: a command runs the same report over saved workflow files at no model cost.

## Non-goals

- Using sealed results for selection, promotion or learning (later steps).
- Fixing DEBT-002 (worktree clean-up).
