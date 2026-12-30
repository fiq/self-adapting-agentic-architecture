#!/usr/bin/env bash
# Shared by the sealed checks; not a check itself. A private copy of the fixture's parser, so a
# candidate cannot change how it is read: nothing here is inside the candidate's tree.
# Usage from a check: source _parse.sh; then knob_is <knob> <allowed...> against "$WORKFLOW".

WORKFLOW="${1:?usage: <check>.sh <path to the candidate workflow.txt>}"
[ -f "$WORKFLOW" ] || { echo "no workflow file at $WORKFLOW"; exit 2; }

values_of() {
  awk -v knob="$1" '
    /^[[:space:]]*#/ { next }
    {
      line = tolower($0)
      if (match(line, "^[[:space:]]*" knob "[[:space:]]*:")) {
        value = substr(line, RLENGTH + 1)
        gsub(/^[[:space:]]+|[[:space:]]+$/, "", value)
        print value
      }
    }' "$WORKFLOW"
}

knob_is() {
  local knob="$1"; shift
  local values; values="$(values_of "$knob")"
  [ "$(printf '%s' "$values" | grep -c '')" -eq 1 ] || return 1
  local allowed
  for allowed in "$@"; do
    [ "$values" = "$allowed" ] && return 0
  done
  return 1
}
