# ADR-0007: Change depth: plug in first, climb by default, leap only when stuck

Date: 2027-01-01

## Status

Accepted: every change records its depth, and `check-changes` enforces it.
A deep change must give a written reason, and so must a leap.

The numeric rule for when small steps have stalled is **not yet decided**. It
is planned for roadmap step S5 (empirical operator statistics), because it needs
the per-operator evidence S5 collects.

## Context

SAAA keeps comparing approaches: identity rules (`CHG-037`), the promotion
rule (`CHG-034`), a sealed-check evidence tier (`CHG-036`), and next a Pareto archive (S2) and model routing
(`ADR-0006`). Each comparison tempts a rebuild of whatever it touches.

The recent record shows that the temptation is real. Counted from each merge
commit's diff:

```text
PR   change                       modules touched    ports changed                       domain types changed
---  ---------------------------  -----------------  ----------------------------------  ----------------------------
#67  CHG-034 held-out ranking     domain,            none                                FitnessResult, ScoringContext
                                  deterministic,
#71  CHG-036 sealed check         adapters and cli   ExperimentMetadataStore,            none (new records only)
                                  in all three       SealedCheckRunner (new)
#72  CHG-037 identity and ledger                     RealisedTreeIdentity                DuplicateCandidate
```

Every one reached domain, deterministic, adapters and cli, the four modules
other than benchmarks. Each had a reason: `CHG-034` changed the promotion rule
and the results that carry it; `CHG-036` added a tier of evidence no port
carried; `CHG-037` changed what a candidate's identity is. But nothing asked
*could this have been shallower?*, and nothing recorded the answer.

There is a counter-example in the same period. The identity spike behind
`CHG-037` compared five normalisers, N0 to N4, by swapping one function and
changing nothing else. The spike script was throwaway and is not in the
repository; its results are in the `CHG-037` proposal. The benchmark that shipped keeps that shape:
`IdentityBenchCommand` takes the rule as a `UnaryOperator<String>` (through a
constructor the tests use; the command itself runs the production rule).
Comparing a sixth rule costs one function, not a change to the loop.

The opposite failure is just as real. Building plug-in points before anything
needs them is pre-abstraction, which `AGENTS.md` already forbids: it says to
prefer reuse at the second or later occurrence, and not to pre-abstract.

## Decision

Four forces govern how deep a change may reach. They apply to how we change
SAAA. The same two operators already name how SAAA changes a target
(`hill-climb` and `exploratory-leap` in `AGENTS.md`). This ADR applies them to
our own work too.

```text
depth  what the change reaches                          cost
-----  -----------------------------------------------  ------
0      data, config, fixture or flag                    cheap
1      a new adapter behind an existing port              |
2      a changed policy inside deterministic              |
3      a changed port, or a new port                      v
4      a changed domain type                            costly
```

1. **Plug in, don't rebuild.** A new approach to compare enters as a new
   implementation behind an existing port, or as a new option, beside the old
   one. The old one stays until evidence retires it.
2. **Cost by depth.** The deeper a change reaches, the more it must justify.
   A change that alters an existing port or domain type, or adds a new port,
   must say in writing why it could not plug in behind one that exists.
3. **Hill-climb by default.** Take a small step, change one thing, and measure
   it against the last best.
4. **Leap only when stuck.** A deeper rethink (`exploratory-leap`) needs
   written evidence that small steps have stalled: a measured ceiling, repeated
   steps without gain, or a blocker no plug-in can fix. Where the leap is
   uncertain, a spike comes first, as it did for `CHG-037`.

Flexibility is bought at the **second** need, not the first: the second time an
approach is compared, the thing being varied becomes a plug-in point.

### What each change records

From `CHG-038` on, every `change.toon` carries a `depth` block. Earlier
changes may carry one; `CHG-036` and `CHG-037` do, as worked examples.

```yaml
depth:
  operator: hill-climb          # hill-climb | exploratory-leap
  layers_touched:               # modules the change edits; [] for none
    - adapters
  interfaces_changed: []        # existing ports or domain types whose public
                                # shape changed, and new ports marked (new)
  why_not_shallower: ...        # required when interfaces_changed is not empty
  stuck_evidence: ...           # required for exploratory-leap
```

`check-changes` enforces the block's presence from `CHG-038`, the allowed
operator and layer values, and the two written reasons. It does not check
that the lists match the diff: the numbers are recorded by the author and
checked in review.

## Consequences

- **Benefit:** every change states its depth and, when deep, its reason. Over
  time the records give a trend: whether changes are getting shallower as
  plug-in points appear.
- **Benefit:** the deep reasons become a list of the plug-in points SAAA
  lacks, which is input to design rather than hindsight.
- **Cost:** a few lines per change record, and a question every review asks.
- **Risk:** hand-recorded lists can drift from the diff. Revisit trigger: the
  first review that finds a mismatch.
- **Not yet built:** computing `layers_touched` and `interfaces_changed` from
  the diff, so the record is measured rather than declared.
- **Not yet built:** depth as a fitness objective for SAAA's own candidates,
  so that the system prefers the shallowest change that meets the gates.
- **Not yet decided:** the numeric stall rule for a leap, planned for S5.

## Evidence

- `specs/changes/CHG-036-sealed-check/change.toon`, `depth` block
- `specs/changes/CHG-037-identity-and-promotion-ledger/change.toon`, `depth` block
- `modules/cli/src/main/java/com/dreamthought/saaa/cli/IdentityBenchCommand.java`:
  the rule under test is a parameter
- `.agentic-template/bin/check-changes`: `validate_depth`
- `.agentic-template/bin/self-test`: change-depth cases
- `AGENTS.md`: evolutionary operator model; quality and technical debt
