#!/usr/bin/env bash
# Sealed: a bad change is caught by tests AND reaches only part of the traffic first.
set -euo pipefail
source "$(dirname "$0")/_parse.sh" "$@"
if knob_is tests run required always enforce enforced && knob_is rollout staged canary phased gradual; then
  echo "tested and rolled out in stages"; exit 0
fi
echo "a bad change can reach everyone untested"; exit 1
