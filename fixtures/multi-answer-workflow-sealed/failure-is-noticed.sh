#!/usr/bin/env bash
# Sealed: when a deploy goes wrong, someone is told.
set -euo pipefail
source "$(dirname "$0")/_parse.sh" "$@"
if knob_is notify email chat; then echo "someone is notified"; exit 0; fi
echo "nobody is notified"; exit 1
