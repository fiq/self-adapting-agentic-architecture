---
id: ADR-0007
type: decision
title: "Change depth: plug in first, climb by default, leap only when stuck"
status: canonical
summary: Each change records how deep into the architecture it reaches (operator, layers touched, interfaces changed); a change to a port or domain type must say why it could not plug in, and an exploratory leap must show that small steps have stalled.
owners:
  - architect
tags:
  - architecture
  - evolution
  - change-cost
relates_to:
  - ARCH-001
  - PAT-004
risks: []
decisions:
  - ADR-0002
  - ADR-0006
supersedes: []
superseded_by: null
evidence:
  - docs/decisions/0007-change-depth.md
  - specs/changes/CHG-037-identity-and-promotion-ledger/change.toon
  - .agentic-template/bin/check-changes
reviewed_at: 2027-01-01
review_after: 2027-04-01
---

# ADR-0007: Change depth

Details live in `docs/decisions/0007-change-depth.md`. This knowledge node
exists so specs and later changes can link the decision by id.

## Summary

The last three code changes (`CHG-034`, `CHG-036`, `CHG-037`) each reached all
four layers. Nothing asked whether they could have been shallower. This decision
makes the question routine:

```text
depth 0 data/config   1 new adapter   2 policy change   3 port changed   4 domain changed
cheap  --------------------------------------------------------------------------> costly
```

- **Plug in, don't rebuild:** compare a new approach behind an existing port.
- **Cost by depth:** a port or domain change needs a written `why_not_shallower`.
- **Hill-climb by default:** one small measured step at a time.
- **Leap only when stuck:** an `exploratory-leap` needs written `stuck_evidence`.

`check-changes` requires a `depth` block from `CHG-038` on.

## Not yet built or decided

- Computing the depth lists from the diff.
- Depth as a fitness objective for SAAA's own candidates.
- The numeric stall rule for a leap, planned for roadmap step S5.
