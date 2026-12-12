#!/bin/bash
# App Store preview film: one take. Records the simulator's screen while one test of Tests/UITests/FilmCapture.swift
# drives the app, and keeps the test's FILM lines and stills beside the video.
#   scripts/film/record.sh <simulator udid> <test method> <status bar time> [norec]
# Run from the repository's root after scripts/film/build.sh. Output in film/takes/:
#   <test>.mov         the screen, HEVC at the simulator's own resolution (not written with "norec")
#   <test>.start       the Mac's clock (seconds since 1970) when the recording began
#   <test>.log         the FILM lines (marks, taps with frames in points, what was on screen) and the test's result
#   shots/<name>.png   stills the take saved
set -uo pipefail
UDID="$1"; TEST="$2"; CLOCK="$3"; MODE="${4:-rec}"
OUT="film/takes"
mkdir -p "$OUT/shots" build/film
SHOTS="$(cd "$OUT/shots" && pwd)"

# simctl on Xcode 27 refuses some plain clock strings ("5:00") but takes an ISO date with milliseconds; the status bar
# shows only its hour and minute.
BAR_TIME="$CLOCK"
if [[ "$CLOCK" =~ ^([0-9]{1,2}):([0-9]{2})$ ]]; then
  BAR_TIME=$(printf "2026-12-14T%02d:%s:00.000-05:00" "${BASH_REMATCH[1]}" "${BASH_REMATCH[2]}")
fi
xcrun simctl status_bar "$UDID" override --time "$BAR_TIME" --dataNetwork wifi --wifiMode active --wifiBars 3 \
  --cellularMode active --cellularBars 4 --batteryState charged --batteryLevel 100 \
  || { echo "status bar override failed for $CLOCK"; exit 1; }

REC=""
if [[ "$MODE" != "norec" ]]; then
  xcrun simctl io "$UDID" recordVideo --codec=hevc --force "$OUT/$TEST.mov" > "build/film/$TEST.rec.log" 2>&1 &
  REC=$!
  for _ in $(seq 1 80); do
    grep -q "Recording started" "build/film/$TEST.rec.log" 2>/dev/null && break
    sleep 0.1
  done
  python3 -c 'import time; print("%.3f" % time.time())' > "$OUT/$TEST.start"
fi

NSUnbufferedIO=YES TEST_RUNNER_FILM_SHOTS="$SHOTS" xcodebuild test-without-building \
  -project TrainTimes.xcodeproj \
  -scheme TrainTimes \
  -configuration Debug \
  -destination "id=$UDID" \
  -derivedDataPath build/film-dd \
  -only-testing:"TrainTimesUITests/FilmCapture/$TEST" \
  > "build/film/$TEST.xcodebuild.log" 2>&1
STATUS=$?

if [[ -n "$REC" ]]; then
  sleep 1
  kill -INT "$REC" 2>/dev/null
  wait "$REC" 2>/dev/null
fi
grep -E "FILM|Test Case|error:|Assertion|XCTAssert" "build/film/$TEST.xcodebuild.log" > "$OUT/$TEST.log"
echo "xcodebuild exit $STATUS" >> "$OUT/$TEST.log"
cat "$OUT/$TEST.log"
[[ -n "$REC" ]] && ls -la "$OUT/$TEST.mov"
exit 0
