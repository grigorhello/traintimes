# The App Store preview cut

Makes the 886 x 1920 preview film from the screen recordings in `film/takes` (`scripts/film/README.md` says how those are
taken). Film branch only: never merged.

Needs Python 3 with numpy, Pillow and OpenCV, ffmpeg, and for new captions Node with Playwright. Run everything from this
folder.

1. `python3 takes.py proxy <take>`: the whole take as small frames, for looking through it (`takes.py sheet` and
   `takes.py change` read them). A frame's number is always its time in the recording x 60.
2. `python3 extract_true.py frames`, then `python3 extract_true.py frames_real testE_FeaturePages`: the full-size frames
   the film uses, each at its true number. Do not use `takes.py extract`: it seeks first, which fills the start of a range
   that begins on a still screen with copies of the next frame that changed.
3. `python3 synth_push.py`: writes the two rebuilt first steps of the slide to the Lock Screen card page over frames 1318
   and 1319 of take E (the recording jumps from rest to 42 % of the slide in one frame). `--check` compares its model with
   the recorded frame 1320.
4. `python3 picks.py spec_film4`: one sharp take frame for every film frame (`picks_spec_film4.json`). The recorder
   delivers frames late or in bursts, so frames are picked, never blended.
5. `python3 audit.py spec_film4`: every hidden jump in time must join two equal pictures, and every touch mark must be
   gone when its screen moves.
6. `python3 build.py spec_film4 --out out/v6`: renders `f0000.png` to `f0887.png` (about 3 minutes).
7. `./encode2.sh out/v6 app-preview.mp4`: two passes, H.264 High 4.0 at about 11 Mbps with a silent stereo AAC track,
   then ffprobe's numbers (Apple asks for 886 x 1920, 30 fps, 10 to 12 Mbps, 15 to 30 s).

`spec_film4.py` is the film: its shots (take, time map, camera, touch marks, pinned frames), the captions and their times.
The caption lines are the PNGs in `captions/out`, rendered by `node captions/render.cjs captions/captions.json captions/out`
(Inter Display; set `fontDir` in it, and run it without `NODE_PATH`).

To look at a render: `sheet_final.py` (contact sheet), `keyframes.py` (half-size frames), `deliver_sheet.py` (the stills
that go with the film).
