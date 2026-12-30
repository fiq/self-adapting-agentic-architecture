#!/usr/bin/env bash
# Sealed: a change is checked by a person and by tests before it ships.
set -euo pipefail
source "$(dirname "$0")/_parse.sh" "$@"
if knob_is review required require mandatory enforce enforced && knob_is tests run required always enforce enforced; then
  echo "reviewed and tested"; exit 0
fi
echo "not both reviewed and tested"; exit 1
