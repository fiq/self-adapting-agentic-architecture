# ADR-0007: Change depth: plug in first, climb by default, leap only when stuck

Date: 2027-01-01

## Status

Accepted for the recorded measures and the two written-reason rules below.

The numeric rule for when small steps have stalled is **not yet decided**. It
is planned for roadmap step S5 (empirical operator statistics), because it needs
the per-operator evidence S5 collects.

## Context

SAAA keeps comparing approaches: identity rules (`CHG-037`), scoring tiers
(`CHG-034`, `CHG-036`), and next a Pareto archive (S2) and model routing
(`ADR-0006`). Each comparison tempts a rebuild of whatever it touches.

The recent record shows that the temptation is real. Counted from each merge
commit's diff:

```text
PR    change                         layers touched                      ports changed
----  -----------------------------  ----------------------------------  ----------------------------------------
#67   CHG-034 held-out ranking       domain, deterministic, adapters, cli  none
#71   CHG-036 sealed check           domain, deterministic, adapters, cli  ExperimentMetadataStore, SealedCheckRunner (new)
#72   CHG-037 identity and ledger    domain, deterministic, adapters, cli  RealisedTreeIdentity
```

Every code change reached all four layers. That was not wrong in itself: each
one added a new kind of evidence, and no existing port carried it. It does mean
that nothing currently asks *could this have been shallower?*, and nothing
records the answer.

There is a counter-example in the same period. The identity spike behind
`CHG-037` compared five normalisers, N0 to N4, by swapping one function and
changing nothing else. The benchmark that shipped keeps that shape:
`IdentityBenchCommand` takes the rule as a `UnaryOperator<String>`. Comparing a
sixth rule costs one function, not a change to the loop.

The opposite failure is just as real. Building plug-in points before anything
needs them is pre-abstraction, which `AGENTS.md` already forbids ("reuse at the
second occurrence; do not pre-abstract").

## Decision

Four forces govern how deep a change may reach. They apply to how we change
SAAA. The same two operators already name how SAAA changes a target
(`hill-climb` and `exploratory-leap` in `AGENTS.md`). This ADR applies them to
our own work too.

```text
               cheap                                              costly
depth  0 ----------- 1 ------------- 2 ----------------- 3 ----------- 4
       data, config  new adapter     changed policy      port changed  domain record
       fixture, flag behind a port   inside deterministic or new port  changed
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
