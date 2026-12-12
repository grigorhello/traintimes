"""Renders the cut: python3 build.py <spec module> [first_frame last_frame] [--out dir]

A spec module defines:
  TAKES     {name: Take}
  SHOTS     [Shot(...)] in order; a shot runs from its `start` to the next shot's start (the last to DURATION)
  CAPTIONS  [dict(lines=[ids], t_in, t_out, side)]
  DURATION  seconds
"""
import importlib
import json
import math
import os
import sys
import time

import cv2
import numpy as np

from lib import *

CAP_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'captions', 'out')

# where caption lines sit (their boxes' middles, as fractions of the height) and where the veil starts and is full
CAP_Y = {
    ('bottom', 2): (0.846, 0.893),
    ('bottom', 1): (0.872,),
    ('top', 2): (0.090, 0.137),
    ('top', 1): (0.112,),
}
VEIL_EDGE = {'bottom': (0.665, 0.795), 'top': (0.685, 0.815)}
VEIL_WHITE = {'bottom': 0.93, 'top': 0.95}
VEIL_CAP = {'top': (0.070, 0.125)}      # plain white over the status bar and the island under a caption at the top


class Shot:
    """One piece of a take on the timeline.
    take: name in TAKES. start: when it starts in the film (s). tmap: [(film_t, take_t)] knots. cam: [(film_t, (cx, cy, zoom), ease)].
    taps: [(film_t, (x_pt, y_pt))] finger marks in points on the take's screen. dissolve: seconds of cross-fade from the shot
    before (0 = cut). blur: False to take single frames (stills, text that must stay crisp)."""

    def __init__(self, take, start, tmap, cam, taps=(), drags=(), dissolve=0.0, blur=True, name='', soft=0.0, pins=None):
        self.take, self.start, self.dissolve, self.name = take, start, dissolve, name
        self.parts = list(tmap)
        self.tmap = segments(tmap) if len(tmap[0]) == 3 else time_map(tmap)
        self.cam = cam_path(cam)
        self.taps = list(taps)          # [(film_t when the finger lands, (x_pt, y_pt))]
        self.drags = list(drags)        # [(film_t down, film_t up, (x_pt, y_pt) from, (x_pt, y_pt) to)]
        self.blur = blur
        self.soft = soft                # the dissolve into this shot goes through a defocus of this many pixels at its middle
        self.pins = dict(pins or {})    # {film frame: take frame} chosen by hand (picks.py keeps them)
        self.picks = None               # {film frame: take frame} from picks.py; without it frames are averaged in pairs

    def render(self, takes, t):
        cam = self.cam(t)
        n = int(round(t * FPS))
        if self.picks is not None and n in self.picks:
            frame = view(takes[self.take].frame(self.picks[n]), cam)
        else:
            src_t, speed = self.tmap(t)
            span = max(1 / FPS, abs(speed) / FPS) if self.blur else 1 / SRC_FPS
            frame = view(takes[self.take].at(src_t, span), cam)
        for tap in self.taps:
            tap_t, (px, py) = tap[0], tap[1]
            x, y, s = to_out((px * PT, py * PT), cam)
            shape = tap[2] if len(tap) > 2 else {}
            if not isinstance(shape, dict):
                shape = {'hold': shape}
            frame = touch(frame, x, y, t - tap_t, scale=s, **shape)   # shape: the mark's down, hold and up in seconds
        for (t0, t1, a, b) in self.drags:
            u = smooth((t - t0 - 0.08) / max(0.01, t1 - t0 - 0.08))
            x, y, s = to_out(((a[0] + (b[0] - a[0]) * u) * PT, (a[1] + (b[1] - a[1]) * u) * PT), cam)
            frame = touch(frame, x, y, t - t0, scale=s, hold=max(0.05, t1 - t0 - 0.11))
        return frame


def render_frame(spec, t):
    shots = spec.SHOTS
    index = max(i for i, s in enumerate(shots) if s.start <= t + 1e-9) if t >= shots[0].start else 0
    shot = shots[index]
    frame = shot.render(spec.TAKES, t)
    # cross-fade from the shot before: it keeps playing under the new one for `dissolve` seconds
    if shot.dissolve > 0 and index > 0 and t < shot.start + shot.dissolve:
        lin = (t - shot.start) / shot.dissolve
        # a soft mix trades the two pictures only while both are well out of focus: the first fifth is the old picture
        # going soft alone, the last fifth the new one coming into focus alone, so no doubled text is ever readable
        u = smooth((lin - 0.2) / 0.6) if shot.soft > 0 else smooth(lin)
        before = shots[index - 1].render(spec.TAKES, t)
        frame = mix(before, frame, u)
        if shot.soft > 0:
            # the defocus eases in and out (a plain sine starts with a step from sharp to soft in one frame)
            sigma = shot.soft * math.sin(math.pi * min(1.0, max(0.0, lin))) ** 1.5
            if sigma > 0.35:
                frame = cv2.GaussianBlur(frame, (0, 0), sigma)
    # captions: the veil first (the strongest one wins per side), then the lines
    for side in ('bottom', 'top'):
        amount = 0.0
        for cap in spec.CAPTIONS:
            if cap.get('side', 'bottom') == side and cap.get('veil', True):
                amount = max(amount, window(t, cap['t_in'] - 0.10, cap['t_out'] + 0.12, 0.40, 0.26))
        if amount > 0:
            frame = veil(frame, amount, side, VEIL_EDGE[side], white=VEIL_WHITE[side], cap=VEIL_CAP.get(side))
    for cap in spec.CAPTIONS:
        side = cap.get('side', 'bottom')
        ys = cap.get('y') or CAP_Y[(side, len(cap['lines']))]
        for k, (line, y) in enumerate(zip(cap['lines'], ys)):
            # under a veil the words leave first and the veil lifts after them, so they never sit over the screen coming back
            veiled = cap.get('veil', True)
            a = window(t, cap['t_in'] + 0.07 * k, cap['t_out'] - (0.08 if veiled else 0.0), 0.42, 0.20 if veiled else 0.22)
            frame = caption_line(frame, os.path.join(CAP_DIR, line + '.png'), W / 2, y * H, a)
    # the film's own fade at the very end
    fade = getattr(spec, 'FADE_OUT', 0.0)
    if fade > 0 and t > spec.DURATION - fade:
        u = smooth((t - (spec.DURATION - fade)) / fade)
        frame = mix(frame, np.full_like(frame, 255.0), u)
    return frame


def load_picks(spec, name):
    """Attaches picks_<spec>.json (written by picks.py) to the shots, if it is there."""
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'picks_%s.json' % name)
    if not os.path.exists(path):
        return False
    table = json.load(open(path))
    for i, shot in enumerate(spec.SHOTS):
        shot.picks = {int(k): v for k, v in table.get(str(i), {}).items()}
    return True


def main():
    spec = importlib.import_module(sys.argv[1])
    print('picked frames' if load_picks(spec, sys.argv[1]) else 'no picks file: frames are averaged in pairs', flush=True)
    rest = sys.argv[2:]
    out = 'out/frames'
    if '--out' in rest:
        k = rest.index('--out')
        out = rest[k + 1]
        rest = rest[:k] + rest[k + 2:]
    args = rest
    os.makedirs(out, exist_ok=True)
    total = int(round(spec.DURATION * FPS))
    first = int(args[0]) if args else 0
    last = int(args[1]) if len(args) > 1 else total - 1
    started = time.time()
    for n in range(first, last + 1):
        frame = render_frame(spec, n / FPS)
        save(frame, os.path.join(out, 'f%04d.png' % n))
        if (n - first) % 30 == 0:
            print('frame', n, 'of', total, '%.1f s' % (time.time() - started), flush=True)
    print('done', first, last, '%.1f s' % (time.time() - started))


if __name__ == '__main__':
    main()
