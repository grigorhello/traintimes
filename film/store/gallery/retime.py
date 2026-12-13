#!/usr/bin/env python3
"""Sets the status bar clock of a capture to the moment its own screen tells (the demo ride and the demo departure run
faster than the simulator's status bar). Only the status bar's time changes: digits are moved as coverage masks from
captures of the same simulator (same font, same size, flat ground), nothing of the app is touched.
    retime.py <in.png> <out.png> <new time, e.g. 5:04>"""
import os, sys
import numpy as np
from PIL import Image

RAW = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'raw')
Y0, Y1, X0, X1 = 70, 126, 150, 360          # the clock's band in a 1320 x 2868 capture
# where each glyph can be read: (capture, index of the glyph in its clock)
SOURCES = {'5': ('S-schedule', 0), ':': ('S-schedule', 1), '0': ('S-schedule', 2), '4': ('A-schedule', 0),
           '2': ('C-details', 3), '3': ('D-ride-50', 3), '7': ('F-my-trains', 0), '6': ('S-delays-demo', 0)}

def coverage(path):
    a = np.asarray(Image.open(path).convert('RGB')).astype(float)[Y0:Y1, X0:X1]
    bg = np.median(a.reshape(-1, 3), axis=0)
    cov = np.clip((bg - a).mean(axis=2) / bg.mean(), 0, 1)      # ink is black: coverage = how far from the ground
    return cov, bg

def glyphs(cov):
    cols = cov.max(axis=0) > 0.04
    out, start = [], None
    for x, on in enumerate(list(cols) + [False]):
        if on and start is None: start = x
        if not on and start is not None: out.append((start, x)); start = None
    return out

def main(src, dst, new):
    img = Image.open(src).convert('RGB')
    cov, bg = coverage(src)
    old = glyphs(cov)
    assert len(old) == len(new), (old, new)
    canvas = np.zeros_like(cov)
    x = old[0][0]
    gaps = [old[i + 1][0] - old[i][1] for i in range(len(old) - 1)]
    for i, ch in enumerate(new):
        name, k = SOURCES[ch]
        c, _ = coverage(f'{RAW}/{name}.png')
        g = glyphs(c)[k]
        w = g[1] - g[0]
        canvas[:, x:x + w] = np.maximum(canvas[:, x:x + w], c[:, g[0]:g[1]])
        x += w + (gaps[i] if i < len(gaps) else 0)
    # keep the clock centred where it was
    shift = int(round(((old[0][0] + old[-1][1]) - (old[0][0] + x)) / 2))
    canvas = np.roll(canvas, shift, axis=1)
    a = np.asarray(img).astype(float).copy()
    band = bg[None, None, :] * (1 - canvas[..., None])
    a[Y0:Y1, X0:X1] = band
    Image.fromarray(a.round().astype('uint8')).save(dst)
    print(src.split('/')[-1], '->', new, 'glyph boxes', old, 'shift', shift)

main(*sys.argv[1:4])
