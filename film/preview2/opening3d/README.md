# Preview 2 (A): the 3D macro opening

The first 4.3 s of the film: the Lock Screen card in macro, the platform number drops into its slot, then one
pull-back onto the recorded Lock Screen, where the film cuts to the take. Film branch only, never merged.

Nothing in it is drawn by hand. The screen is the recorded still (`film/takes/shots/L-departure.png`), the card is a
raised tile that carries its own recorded pixels, and the letters are the app's own shapes, traced from the plate the
app drew at 16 px a point (`film/takes/plates/render/departure-9min@16x.png`). All studio light is scaled by one value
(`uF` in `optA.js`) that is 0 when the camera arrives, so the last 3D frame is the recording.

## Steps

1. `npm install` here (three 0.170, opentype.js), then serve this folder: `python3 -m http.server 8771`.
2. Measure the still and lift the pill, its digits and its label off the card (opencv, numpy, potracer):
   `python3 prep_real2.py ../../takes/shots/L-departure.png "../../takes/plates/render/departure-9min@16x.png" real`
   It writes `real/clean.png` and `real/meta.json`, which are committed. `python3 chk_ink.py` lays the traced letters
   back over the clean plate and compares with the still (label about 2.9, digits about 1.1 mean levels).
3. Render (headless Chromium through Playwright, about 3 s a frame; three processes side by side are fine):
   `PORT=8771 OPT=A RANGE=0-129 node shoot.cjs out3d`
   then the falling chip's frames again with more samples: `N=256 PORT=8771 OPT=A RANGE=15-30 node shoot.cjs out3d`
4. The landing. Read the camera's framing, decode the body's settled frame, and let the 3D frames give way to it:
   `node proj.cjs proj.json 100 129 8`
   `ffmpeg -i ../final/A-body.mp4 -vf "select='eq(n,6)',scale=in_color_matrix=bt709:in_range=tv:out_range=pc:flags=accurate_rnd+full_chroma_int" -frames:v 1 body6.png`
   `python3 land.py out3d body6.png proj.json opening 106 122` (then delete `opening/f0129.png`)
   From frame 106 to 122 the 3D frames cross over to the body's own picture, carried by the same camera move; from 122
   on the frames are that picture alone. `python3 cmp_land.py out3d/f0128.png` says how far a 3D frame is from it.
5. Join and encode: `./encode_final.sh opening ../final/A-body.mp4 preview2-A-final.mp4 6 12`
   Two passes at 10.8 Mbps, H.264 High 4.0, 30 fps, silent stereo AAC. The 12 frames of hold between the opening and the
   body are the body's frame 6, repeated, and the body starts there: 129 + 588 = 717 frames, 23.9 s.

## Traps found

- A perspective lens straight above still sees height: the card's top sat 0.5 px, the chip 0.7 px, away from where the
  recording has them. The pieces go flat as the camera arrives (`uK`).
- The renderer mixes its samples in linear light; iOS anti-aliases text in encoded values. Thin white text therefore
  comes out a little bolder at the final size, which is why the last frames are the recording itself (step 4).
- Setting the plate's letters on the still by centre of mass was 1 px off for the label (anything else in the box pulls
  it). `settle()` searches a wide range for the best fit.
- A fast fall seen through an open lens shows fine hatching: the moments of the shutter and the lens positions fall on
  a lattice, and each sample is a sharp copy. The chip is kept out of the lens blur while it falls (`setSample`), and
  its frames take 256 samples.
- The engine switched its up vector above 89.9 degrees of elevation, a 0.3 px roll jump at the frame's corners four
  frames before the end. The switch is now at 89.9999.
- ffmpeg's concat filter dropped the body's first frame and shifted its times when given a PNG sequence and the mp4.
  `encode_final.sh` writes both as raw frames into one file and encodes that.
- The body's first key frame is rougher than the frames after it (they settle by frame 6), so the hold is frame 6.

Fonts: Inter, under the SIL Open Font License (`fonts/LICENSE.txt`). The engine loads them at start; this scene sets no
type with them.
