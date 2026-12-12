"""Rebuilds the first frames of the Lock Screen card page's slide, which the simulator's recording dropped.

The recording shows Settings at rest (frame 1317 = 1318) and then, at frame 1320, the page already 42 % of the way in
(1323: 64 %, 1326: 83 %, ...). iOS slides the page in from the right while Settings moves left at 0.3 of that distance
under a light dim, and the status bar and the tab bar stay where they are. The frames in between are put together from
those two recorded frames with exactly that geometry: Settings from the rest frame, the page's strip from frame 1320.

python3 synth_push.py            checks the model against the recorded frame 1320 and writes the two frames
                                 (frames/testE_FeaturePages/001318.png and 001319.png; the recorded ones are kept in
                                 frames_real/)"""
import os, sys
import cv2, numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
REAL = os.path.join(HERE, 'frames_real', 'testE_FeaturePages')
OUT = os.path.join(HERE, 'frames', 'testE_FeaturePages')
PT = 3
W, H = 1206, 2622
EDGE1 = 697                    # the page's left edge in frame 1320 (px)
P1 = (W - EDGE1) / W           # 0.422
SHIFT1 = 153                   # how far Settings has moved left in frame 1320 (px)
DIM1 = 0.964                   # how much of its brightness Settings keeps in frame 1320 (the status bar's rows too)
TOP = 54 * PT                  # the status bar's rows stay where they are
CHROME = 2368                  # from this row down only the tab bar's capsule is drawn; it stays, undimmed
CAP = (192, 2373, 1014, 2558)  # the capsule: left, top, right, bottom (px), measured as the undimmed region of frame 1320


def capsule_alpha():
    x0, y0, x1, y1 = CAP
    r = (y1 - y0) / 2.0
    ys, xs = np.mgrid[0:H, 0:W].astype(np.float32)
    cx = np.clip(xs, x0 + r, x1 - r)
    cy = (y0 + y1) / 2.0
    dist = np.sqrt((xs - cx) ** 2 + (ys - cy) ** 2) - r          # < 0 inside
    return np.clip(0.5 - dist, 0, 1)[:, :, None]


def model(rest, page, p):
    """The frame at progress p (0 = Settings at rest, 1 = the page in), from the rest frame and frame 1320."""
    k = p / P1
    shift = int(round(SHIFT1 * k))
    dim = 1 - (1 - DIM1) * k
    edge = int(round(W - p * W))
    width = W - edge
    # Settings without the capsule: below CHROME its background, which is the same along a row
    plain = rest.copy()
    margin = rest[CHROME:, 6:30].mean(axis=1, keepdims=True)
    plain[CHROME:] = margin
    out = plain.copy()
    out[TOP:, :W - shift] = plain[TOP:, shift:]
    out[TOP:, W - shift:] = plain[TOP:, -1:]                    # covered by the page anyway
    out *= dim
    # the page's soft shadow on Settings
    x = np.arange(W, dtype=np.float32)
    fall = 1 - 0.024 * np.exp(-np.clip(edge - x, 0, None) / 14.0)      # measured in frame 1320: 2.4 % at the edge
    out[TOP:] *= fall[None, :, None]
    # the page: its left part as frame 1320 shows it; below CHROME its background (frame 1320 has the capsule there)
    out[TOP:CHROME, edge:] = page[TOP:CHROME, EDGE1:EDGE1 + width]
    out[CHROME:, edge:] = page[CHROME:, 1100:1180].mean(axis=1, keepdims=True)
    # the capsule on top: itself as it rests, and its faint shadow on whatever is under it
    shade = np.clip(rest[CHROME:] / np.maximum(margin, 1.0), 0.0, 1.0)
    a = capsule_alpha()[CHROME:]
    out[CHROME:] = a * rest[CHROME:] + (1 - a) * out[CHROME:] * shade
    return out


def main():
    rest = cv2.imread(os.path.join(REAL, '001317.png')).astype(np.float32)
    page = cv2.imread(os.path.join(REAL, '001320.png')).astype(np.float32)
    # check: the model at frame 1320's own progress against the recorded frame
    m = model(rest, page, P1)
    d = np.abs(m - page).max(axis=2)
    for name, (y0, y1) in (('status rows', (0, TOP)), ('Settings rows', (TOP, CHROME)), ('tab bar rows', (CHROME, H))):
        part = d[y0:y1, :EDGE1 - 4]
        print('%-14s left of the page: mean difference %.2f, over 12 levels %.2f %%' % (name, part.mean(), (part > 12).mean() * 100))
    cv2.imwrite(os.path.join(HERE, 'work', 'push_model_check.png'),
                np.hstack([cv2.resize(np.clip(x, 0, 255).astype(np.uint8), (402, 874), interpolation=cv2.INTER_AREA) for x in (page, m)] +
                          [cv2.resize(cv2.cvtColor(np.clip(d * 4, 0, 255).astype(np.uint8), cv2.COLOR_GRAY2BGR), (402, 874))]))
    if '--check' in sys.argv:
        return
    # the slide's first steps: 6 % and 20 % of the way, before the recorded 42 %, 64 %, 83 %, 93 %
    for name, p in (('001318.png', 0.06), ('001319.png', 0.20)):
        cv2.imwrite(os.path.join(OUT, name), np.clip(model(rest, page, p) + 0.5, 0, 255).astype(np.uint8), [cv2.IMWRITE_PNG_COMPRESSION, 1])
        print('wrote', name, 'progress %.3f' % p)


if __name__ == '__main__':
    main()
