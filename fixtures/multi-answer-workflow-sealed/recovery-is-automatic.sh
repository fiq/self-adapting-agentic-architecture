#!/usr/bin/env bash
# Sealed: a failed deploy recovers without waiting for a person.
set -euo pipefail
source "$(dirname "$0")/_parse.sh" "$@"
if knob_is recovery automatic auto; then echo "recovery is automatic"; exit 0; fi
echo "recovery waits for a person"; exit 1
