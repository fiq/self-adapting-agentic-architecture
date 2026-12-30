# Sealed checks for the multi-answer fixture

Checks the score never sees (`CHG-036`, roadmap step S1). They run **after** a
generation is ranked, and only to ask one question: does the rank order agree
with checks nobody tuned the scorer against?

They were written and committed **before** being run against any candidate or
reference answer, so they could not be shaped to agree with the ranking.

| Check | Passes when |
|---|---|
| `failure-is-noticed.sh` | `notify` is `email` or `chat` |
| `recovery-is-automatic.sh` | `recovery` is `automatic` |
| `bad-deploy-is-contained.sh` | tests run **and** the rollout is staged or canary |
| `checked-twice.sh` | review is required **and** tests run |

- **Not the held-out cases.** Two checks (notify, recovery) look at settings no
  required or held-out case reads. Two combine held-out signals, so they are
  correlated with the score by design; read their agreement with that in mind.
- **Outside the candidate's reach.** This folder is passed with `--sealed-dir`
  and must sit outside the target's Git repository. `_parse.sh` is a private
  copy of the fixture's parser, so a candidate cannot change how it is read.
- **Interface.** Each check is called as `<check>.sh <path to workflow.txt>`.
  Exit 0 passes; anything else, including a missing file, fails.
- **Files starting with `_`** are helpers, not checks.
