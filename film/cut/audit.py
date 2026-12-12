"""Checks a spec's hidden time skips and its touch marks.

A shot may jump ahead in its take between two parts while the screen stands still; the jump is invisible only if the two
frames on either side are the same picture. This prints, for every such jump, how much the picked frames differ and where.

python3 audit.py <spec>
"""
import importlib, json, os, sys
import cv2, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from lib import *
from build import load_picks


def main():
    name = sys.argv[1]
    spec = importlib.import_module(name)
    if not load_picks(spec, name):
        raise SystemExit('run picks.py first')
    for si, shot in enumerate(spec.SHOTS):
        take = spec.TAKES[shot.take]
        for pi in range(1, len(shot.parts)):
            n = int(round(shot.parts[pi][0] * FPS))
            a, b = shot.picks[n - 1], shot.picks[n]
            ia = take.frame(a).astype(np.float32)
            ib = take.frame(b).astype(np.float32)
            d = np.abs(ia - ib).max(axis=2)
            ys, xs = np.where(d > 10)
            box = 'nothing' if len(ys) == 0 else 'x %.0f-%.0f y %.0f-%.0f pt, %d px' % (xs.min() / PT, xs.max() / PT, ys.min() / PT, ys.max() / PT, len(ys))
            print('%-22s film frame %3d (%.3f s)  take %d -> %d (%+d)  mean %.3f  changed: %s' % (
                shot.name, n, n / FPS, a, b, b - a, float(d.mean()), box))
        for tp in shot.taps:
            shape = dict(down=0.11, hold=0.16, up=0.34)
            if len(tp) > 2:
                shape.update(tp[2] if isinstance(tp[2], dict) else {'hold': tp[2]})
            t0 = tp[0]
            print('%-22s mark at (%.0f, %.0f) pt lands %.3f, is down %.3f, lets go %.3f, gone %.3f (film frames %.1f to %.1f)' % (
                shot.name, tp[1][0], tp[1][1], t0, t0 + shape['down'], t0 + shape['down'] + shape['hold'],
                t0 + shape['down'] + shape['hold'] + shape['up'], t0 * FPS, (t0 + shape['down'] + shape['hold'] + shape['up']) * FPS))


if __name__ == '__main__':
    main()
