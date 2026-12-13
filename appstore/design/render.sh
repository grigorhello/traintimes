#!/bin/bash
# Draws the App Store screenshots: compose.py's pages through headless Chrome (the Mac's own SF Pro), then finalize
# (build it once: swiftc -O appstore/design/finalize.swift -o build/appstore-finalize) for the two upload sizes.
#   appstore/design/render.sh [slide id ...]      (from the repository's root)
set -euo pipefail
python3 appstore/design/compose.py "$@" > build/appstore-ids.txt
mkdir -p build/appstore/png appstore/screenshots/6.9-inch-1320x2868 appstore/screenshots/6.3-inch-1206x2622
CHROME="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
while read -r id; do
  "$CHROME" --headless=new --disable-gpu --hide-scrollbars --force-color-profile=srgb --force-device-scale-factor=1 \
    --allow-file-access-from-files --user-data-dir="$PWD/build/appstore/chrome" --window-size=1320,2868 \
    --virtual-time-budget=3000 --screenshot="$PWD/build/appstore/png/$id.png" "file://$PWD/build/appstore/html/$id.html" \
    >/dev/null 2>&1
  build/appstore-finalize "build/appstore/png/$id.png" "appstore/screenshots/6.9-inch-1320x2868/$id.png" \
    "appstore/screenshots/6.3-inch-1206x2622/$id.png"
  echo "drew $id"
done < build/appstore-ids.txt
