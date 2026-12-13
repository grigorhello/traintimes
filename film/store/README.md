# App Store package (Dec 13): how the files were made

Film branch only, never merged. The finished files are in the project's shared folder, `app-store-package/`
(`screenshots/`, `screenshots-6.3-inch/`, `preview/app-preview.mp4`, `header/`, `README.md`). This folder holds the
tools that made them.

## Screenshots (`gallery/`)

Seven slides, 1320 x 2868 (iPhone 6.9") and the same at 1206 x 2622 (6.3"). Every picture of the app is a real capture
from the "TrainTimes iPhone 17 Pro Max" simulator; drawn here are the ground, the caption, Apple's bezel (Apple Design
Resources) and, on the first slide, the Lock Screen card shown again larger, cropped from the same capture.

1. The captures are on branch `claude/project-thread-q3ckpq` (commit 0b81084), `appstore/raw/*.png`, shot by
   `appstore/shoot.sh` and `Tests/UITests/StoreShots.swift` there. Copy them to `gallery/raw/`.
2. Two captures show a status bar clock that ran behind their own screen (the demo ride and the demo departure play
   faster than the simulator's clock). Only the clock's digits are replaced, with digits from other captures:
   `python3 retime.py raw/C-boarding.png build/C-boarding-504.png 5:04`
   `python3 retime.py raw/D-ride-50.png build/D-ride-50-535.png 5:35`
3. `python3 compose.py` writes one HTML page per slide from `slides.json` (caption as `line one|*line two*`, the
   second line in the accent), `node render.cjs $(cat build/ids.txt)` draws them with headless Chromium and prints each
   caption's width, `python3 finalize.py build/png out` exports opaque sRGB PNGs at both sizes.

Font: Inter Display Bold, 114 px (`/usr/share/fonts/opentype/inter/InterDisplay-Bold.otf`, SIL Open Font License).
Captions avoid the word "GO". Look: ground `#F5F8F6` to `#E8EFEA`, first line `#111827`, second line `#0C7B53`.

## App preview

`preview/app-preview.mp4` is the approved real-app film (`film/cut/`, 29.6 s, 886 x 1920) with its silent stereo track
at 256 kbps, as Apple's spec lists it; the picture is the approved film frame for frame. Poster frame 2.6 s.

## Header loop (`header/`, iOS 27 product page header)

A 10 s seamless loop at 21:9 for the header slot (3840 x 1646, 30 fps, H.264, no sound). The scene is
`film/preview2/opening3d/optH.js`, on the same engine and the same recorded Lock Screen still as preview 2's opening:
the phone lies on a pale floor with the departure card waiting for its platform, the camera goes in, the platform chip
drops into its slot, the camera comes back and rests. Key art stays inside Apple's safe area (1646 x 661 at 1097, 493)
in the wide pose; an iPhone shows about the middle 64 % of the width.

1. In `film/preview2/opening3d`: `npm install`, then `python3 -m http.server 8771`.
2. `header/render.sh 2560 1097 <dir>` renders with three processes (about 8 s a frame on four cores, 45 min; it
   resumes where it stopped). `A/` is the loop as it runs, `B/` its first 46 frames with the last loop's platform still
   in its slot (`?prechip=1`).
3. `python3 header/assemble.py <dir> <dir>/seq` joins them: over frames 15 to 42, while the camera moves in, the old
   platform gives way to the empty slot, so the loop point (frame 299 to 0) is the same picture twice.
4. `header/encode.sh <dir>/seq <out>` scales to 3840 x 1646 and encodes in two passes (H.264 High 5.1, BT.709,
   no audio), plus a light copy for the review page.
5. The poster still, at the full size: `PORT=8771 OPT=H QS="w=3840&h=1646&mix=1" node shoot.cjs <dir> 255`.

The render is 2560 wide because a frame at 3840 costs about three times as much here; an iPhone shows 64 % of the
width, so 2560 is more than any iPhone draws.

The engine takes its output size from the page's query now (`?w=&h=`, default 886 x 1920), and `shoot.cjs` skips
frames that exist when `SKIP=1`.
