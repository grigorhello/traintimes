#!/usr/bin/env bash
# Every button answers the finger (TT-279, D147; Grigor, 2026-12-11). A Button in the app's Sources is made with
# `Button(feel:)` (Sources/Design/TTHaptics.swift), which plays its feel from the tap; `feel: nil` says the action plays a
# feel of its own. Fails on a Button made any other way, so a new button cannot ship silent. Shared/ and Widgets/ are the
# Live Activity and the widgets, which play no haptics (D95 rule 5), and are not checked.
set -euo pipefail
cd "$(dirname "$0")/.."
# `Button {`, `Button(action:`, `Button("…")`, `Button(role:` and the like; not IconButton, GlassIconButton or
# AlertBellButton (no word boundary before "Button"), and not comments.
found=$(grep -rnE '(^|[^A-Za-z0-9_.])Button[[:space:]]*[({]' Sources --include='*.swift' \
  | grep -vE '^[^:]+:[0-9]+:[[:space:]]*//' \
  | grep -vE '(^|[^A-Za-z0-9_.])Button\(feel:' \
  | grep -vE 'extension Button' || true)
if [[ -n "$found" ]]; then
  while IFS= read -r line; do
    file=${line%%:*}
    rest=${line#*:}
    echo "::error file=$file,line=${rest%%:*}::A button without its haptic. Make it with Button(feel:) (.press for a plain button, nil when the action plays its own feel). TT-279, D147."
  done <<< "$found"
  exit 1
fi
echo "Every button has its haptic."
