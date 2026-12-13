#!/bin/bash
# App Store screenshots: runs one test of Tests/UITests/FilmCapture.swift (or StoreShots.swift) on the iPhone 17 Pro Max
# simulator with the status bar set, and keeps its stills (1320 x 2868) in appstore/raw and its FILM lines in
# appstore/raw/logs. Run from the repository's root after scripts/film/build.sh <udid>.
#   appstore/shoot.sh <udid> <Class/test> <status bar time H:MM>
set -uo pipefail
UDID="$1"; TEST="$2"; CLOCK="$3"
OUT="appstore/raw"
mkdir -p "$OUT/logs" build/film
SHOTS="$(cd "$OUT" && pwd)"
if [[ "$CLOCK" =~ ^([0-9]{1,2}):([0-9]{2})$ ]]; then
  BAR=$(printf "2026-12-14T%02d:%s:00.000-05:00" "${BASH_REMATCH[1]}" "${BASH_REMATCH[2]}")
fi
xcrun simctl status_bar "$UDID" override --time "$BAR" --dataNetwork wifi --wifiMode active --wifiBars 3 \
  --cellularMode active --cellularBars 4 --batteryState discharging --batteryLevel 100 --operatorName "" || exit 1
NAME="${TEST//\//_}"
LOG="build/film/$NAME.store.log"
: > "$LOG"
tail -n +1 -F "$LOG" 2>/dev/null | while read -r line; do
  if [[ "$line" =~ ^FILM\ CLOCK\ ([0-9]{1,2}):([0-9]{2}) ]]; then
    T=$(printf "2026-12-14T%02d:%s:00.000-05:00" "${BASH_REMATCH[1]}" "${BASH_REMATCH[2]}")
    xcrun simctl status_bar "$UDID" override --time "$T" >/dev/null 2>&1
  fi
done &
WATCH=$!
disown "$WATCH" 2>/dev/null
NSUnbufferedIO=YES TEST_RUNNER_FILM_SHOTS="$SHOTS" xcodebuild test-without-building \
  -project TrainTimes.xcodeproj -scheme TrainTimes -configuration Debug -destination "id=$UDID" \
  -derivedDataPath build/film-dd -only-testing:"TrainTimesUITests/$TEST" >> "$LOG" 2>&1
STATUS=$?
kill "$WATCH" 2>/dev/null
pkill -f "tail -n \+1 -F $LOG" 2>/dev/null
grep -E "FILM|Test Case|error:|Assertion" "$LOG" > "$OUT/logs/$NAME.log"
echo "xcodebuild exit $STATUS" >> "$OUT/logs/$NAME.log"
cat "$OUT/logs/$NAME.log"
