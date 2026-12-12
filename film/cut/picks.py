"""Chooses which 60 fps take frame each 30 fps film frame shows.

The simulator's recording is not an even 60 fps: frames arrive a slot late or are repeated, so reading every second frame
gives uneven steps in fast motion, and averaging pairs gives double images. For each film frame this picks the nominal
take frame or one of its two neighbours (1/60 s earlier or later) so that the amount of change from one film frame to the
next varies as little as possible, never going back in time.

python3 picks.py <spec> [-v]      writes picks_<spec>.json: {shot index: {film frame: take frame}}
"""
import importlib, json, os, sys
import cv2, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from lib import *

LAMBDA = 0.003        # a small price per take frame of leaving the nominal one, so that still screens stay as they are
_low = {}


def low(take, k):
    key = (take.folder, k)
    if key not in _low:
        path = os.path.join(take.folder, '%06d.png' % k)
        if not os.path.exists(path):
            _low[key] = None
        else:
            im = cv2.imread(path, cv2.IMREAD_GRAYSCALE)
            im = cv2.resize(im, (100, 218), interpolation=cv2.INTER_AREA).astype(np.float32)
            _low[key] = cv2.GaussianBlur(im, (0, 0), 1.2)
    return _low[key]


def dist(take, a, b, memo={}):
    key = (take.folder, a, b)
    if key not in memo:
        memo[key] = float(np.abs(low(take, a) - low(take, b)).mean())
    return memo[key]


REACH = 3             # how many take frames (1/60 s each) a film frame may leave its nominal one


def choose(take, k0, n, pins=None, first=0):
    """n film frames, nominal take frames k0, k0+2, ... pins: {film frame: take frame} fixed by hand (film frame numbers
    start at `first`). Returns the chosen take frames."""
    pins = pins or {}
    cands = []
    for i in range(n):
        k = k0 + 2 * i
        if first + i in pins:
            cands.append([pins[first + i]])
            continue
        order = [k] + [k + s * d for d in range(1, REACH + 1) for s in (-1, 1)]
        cands.append([c for c in order if low(take, c) is not None])
        if not cands[-1]:
            raise KeyError('%s has no frame near %d' % (take.folder, k))
    if n < 3:
        return [c[0] for c in cands]

    def price(i, c):
        return 0.0 if first + i in pins else LAMBDA * abs(c - (k0 + 2 * i))

    def follows(prev, cur, i):      # never back in time; a frame pinned by hand may hold the one before it
        return cur > prev or (cur == prev and first + i in pins)

    best = {}
    for a in cands[0]:
        for b in cands[1]:
            if follows(a, b, 1):
                best[(a, b)] = (price(0, a) + price(1, b), [a, b])
    for i in range(2, n):
        nxt = {}
        for (a, b), (cost, path) in best.items():
            s0 = dist(take, a, b)
            for c in cands[i]:
                if not follows(b, c, i):
                    continue
                s1 = dist(take, b, c)
                val = cost + (s1 - s0) ** 2 + price(i, c)
                key = (b, c)
                if key not in nxt or val < nxt[key][0]:
                    nxt[key] = (val, path + [c])
        if not nxt:
            raise ValueError('no way through film frame %d' % (first + i))
        best = nxt
    return min(best.values(), key=lambda v: v[0])[1]


def main():
    name = sys.argv[1]
    spec = importlib.import_module(name)
    out = {}
    for si, shot in enumerate(spec.SHOTS):
        nxt = spec.SHOTS[si + 1] if si + 1 < len(spec.SHOTS) else None
        end = (nxt.start + nxt.dissolve) if nxt else spec.DURATION
        take = spec.TAKES[shot.take]
        table = {}
        for pi, (ft, st, speed) in enumerate(shot.parts):
            f_end = shot.parts[pi + 1][0] if pi + 1 < len(shot.parts) else end
            i0, i1 = int(round(ft * FPS)), int(round(f_end * FPS))
            k0 = int(round(st * SRC_FPS))
            picked = choose(take, k0, i1 - i0, shot.pins, i0)
            moved = [(i0 + j, k0 + 2 * j, c) for j, c in enumerate(picked) if c != k0 + 2 * j]
            for j, c in enumerate(picked):
                table[i0 + j] = c
            nominal = [dist(take, k0 + 2 * (j - 1), k0 + 2 * j) for j in range(1, i1 - i0)]
            chosen = [dist(take, picked[j - 1], picked[j]) for j in range(1, i1 - i0)]
            r0 = sum((nominal[j] - nominal[j - 1]) ** 2 for j in range(1, len(nominal)))
            r1 = sum((chosen[j] - chosen[j - 1]) ** 2 for j in range(1, len(chosen)))
            print('%-22s part %d  film frames %3d-%3d  moved %2d of %3d  unevenness %7.2f -> %7.2f' % (shot.name, pi, i0, i1 - 1, len(moved), i1 - i0, r0, r1))
            if '-v' in sys.argv and moved:
                lo = max(0, min(m[0] for m in moved) - i0 - 2)
                hi = min(i1 - i0, max(m[0] for m in moved) - i0 + 3)
                print('     nominal', ' '.join('%5.2f' % x for x in nominal[max(0, lo - 1):hi]))
                print('     chosen ', ' '.join('%5.2f' % x for x in chosen[max(0, lo - 1):hi]))
                print('     shifts ', ' '.join('%+d' % (picked[j] - (k0 + 2 * j)) for j in range(lo, hi)))
        out[str(si)] = table
    json.dump(out, open('picks_%s.json' % name, 'w'))
    print('wrote picks_%s.json' % name)


if __name__ == '__main__':
    main()
