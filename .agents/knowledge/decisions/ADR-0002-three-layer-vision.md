---
id: ADR-0002
type: decision
title: Three-layer vision for SAAA, delivered as vertical slices
status: canonical
reviewed_at: 2026-08-01
summary: SAAA is designed as three concentric layers — workflow evolution, tool surface for a custom agentic loop, and product-code generalisation — and delivered through vertical slices across all three layers, with population and crossover as foundation slices that upgrade every layer at once. The deterministic decision boundary (ARCH-001) holds at every layer. Making the scorer itself a mutation target requires a superseding ADR that names guardrails proven to be in place.
owners:
  - architect
relates_to:
  - ARCH-001
  - SYS-001
  - CON-001
  - RISK-001
  - RISK-003
  - Q-005
evidence:
  - docs/decisions/0002-three-layer-vision.md
  - README.md
  - PROJECT_PROFILE.toon
  - specs/changes/CHG-003-first-vertical-slice/
  - specs/changes/CHG-004-live-mcp-and-l3-utility/
review_after: 2026-12-31
---

# ADR-0002: Three-layer vision for SAAA

Details live in `docs/decisions/0002-three-layer-vision.md`. This knowledge
node exists so specs, wiki pages and other knowledge entries can link the
decision by id.

## Summary

Three concentric layers:

1. **Layer 1** — evolve a workflow, prompt or agent-configuration file.
   Shipped end-to-end for one candidate per run (`CHG-003`), with a canned
   fixture proposer, and for a generation filled by a live model (`CHG-029`).
   The first live generations (2026-11-07, toy fixture) measured a spread of
   0.00: one good answer, reached identically by every candidate. Whether a
   population pays needs a target with more than one good answer:
   `fixtures/multi-answer-workflow` (`CHG-033`) is that target. Its first live
   generation (2026-12-05, `nw5`, five candidates) measured a spread of 0.16:
   three distinct answers, one duplicate and one near-duplicate differing only
   by a trailing newline (merged since `CHG-037`, which tidies text before
   taking identity and keeps comments). A sealed check (`CHG-036`, checks the score never
   sees) replayed over those candidates agreed on 3 pairs and disagreed on 2:
   the score ranked the five-knob answer third on parsimony, the sealed checks
   rated it best. Since `CHG-032` a generation ranks one
   candidate per distinct set of committed files and records the rest as
   duplicates (see the full ADR and `Q-013`).
2. **Layer 2** — SAAA exposed as a tool an outer agentic loop can call, so the
   outer loop plans *what to try* and consumes SAAA's scores rather than
   overriding them.
3. **Layer 3** — the same loop applied to product code, gated by existing
   tests and benchmarks rather than by workflow behaviour scripts.

Delivered as **vertical slices** across all three layers where possible, with
**population** and **conceptual crossover** as foundation slices that upgrade
every layer at once. The deterministic decision boundary in `ARCH-001` holds at
every layer: the model may propose or repair, never approve.

## Load-bearing rule

At Layer 2, the outer loop plans; the inner loop scores. An outer model
grading the inner scores is the original problem in a bigger box.

## Scorer-as-target requires a superseding ADR

Making `PhenotypeFitnessScorer` (or another core scoring policy in
`modules/deterministic`) a mutation target is recursive: the scorer would
grade a change to its own logic. This is not enabled by editing
configuration or a spec — it requires a superseding ADR that names the
guardrails proven to be in place. `CHG-004`'s staged hybrid provides some
of the prerequisites (property tests + golden corpus); the remaining ones
(mutation-testing sweep, independent-judge scorer, elitism against
best-so-far) land later. See `docs/decisions/0002-three-layer-vision.md`
under "Revisit triggers" for the full rationale.
