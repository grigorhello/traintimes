#!/bin/bash
# App Store preview film: builds the app and the film takes (Tests/UITests/FilmCapture.swift) for one simulator.
#   scripts/film/build.sh <simulator udid>
# Run from the repository's root. Derived data goes to build/film-dd (git-ignored).
set -uo pipefail
UDID="$1"
mkdir -p build/film
xcodebuild build-for-testing \
  -project TrainTimes.xcodeproj \
  -scheme TrainTimes \
  -configuration Debug \
  -destination "id=$UDID" \
  -derivedDataPath build/film-dd \
  -skipMacroValidation \
  -skipPackagePluginValidation \
  > build/film/build.log 2>&1
STATUS=$?
grep -E "error:|warning: unre|BUILD|TEST BUILD" build/film/build.log | tail -n 40
echo "build exit $STATUS (full log: build/film/build.log)"
exit $STATUS
