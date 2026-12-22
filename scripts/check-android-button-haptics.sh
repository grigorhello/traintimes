#!/usr/bin/env bash
# Every button answers the finger on Android too (TT-302; D147 and D164 (m)). A tappable control in the Android app is
# made with `TTButton(feel:)` or a component built on it (android/app/src/main/kotlin/ca/traintimes/app/design/Buttons.kt),
# which plays its feel from the tap; `feel = null` says the action plays a feel of its own. Fails on a Material button or a
# raw tap modifier anywhere else in the app's sources, so a new control cannot ship silent.
set -euo pipefail
cd "$(dirname "$0")/.."
root=android/app/src/main
# Material's buttons, and Compose's tap modifiers and gestures; not comments, and not Buttons.kt, which wraps them once.
# The Home Screen widgets' Glance taps (WidgetViews.kt) are left out: widgets play no haptics (D147, TT-309).
found=$(grep -rnE 'import androidx\.compose\.material3\.[A-Za-z]*(Button|Chip|Switch|Checkbox|RadioButton)\b|\.(clickable|combinedClickable|selectable|toggleable|triStateToggleable)\(|detectTapGestures' \
  "$root" --include='*.kt' \
  | grep -vE '^[^:]+:[0-9]+:[[:space:]]*//' \
  | grep -v "^$root/kotlin/ca/traintimes/app/design/Buttons.kt:" \
  | grep -v "^$root/kotlin/ca/traintimes/app/widgets/WidgetViews.kt:" || true)
if [[ -n "$found" ]]; then
  while IFS= read -r line; do
    file=${line%%:*}
    rest=${line#*:}
    echo "::error file=$file,line=${rest%%:*}::A control without its haptic. Make it with TTButton(feel = …) (HapticMoment.PRESS for a plain button, null when the action plays its own feel). TT-302, D147."
  done <<< "$found"
  exit 1
fi
echo "Every Android button has its haptic."
