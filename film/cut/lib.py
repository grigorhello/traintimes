"""Compositor for the App Store preview cut: real screen recordings, full bleed at 886 x 1920.

Everything here works in two coordinate systems:
  - source pixels of a take (the simulator's screen, 1206 x 2622 for the iPhone 17 Pro, 3 px per point)
  - output pixels (886 x 1920)
A camera is (cx, cy, zoom): the source pixel at the centre of the frame and the zoom over the full-screen fit.
"""
import json
import math
import os
import subprocess
from functools import lru_cache

import cv2
import numpy as np
from PIL import Image

W, H, FPS = 886, 1920, 30
SRC_W, SRC_H = 1206, 2622
PT = 3.0                      # source pixels per point
BASE = W / SRC_W              # full-screen fit (cover): 0.7347; 6 px of the screen's height fall outside
SRC_FPS = 60


# ---------------------------------------------------------------- easing

def bezier(x1, y1, x2, y2):
    """CSS cubic-bezier as a function of t in 0..1."""
    def f(t):
        if t <= 0:
            return 0.0
        if t >= 1:
            return 1.0
        lo, hi = 0.0, 1.0
        for _ in range(40):
            u = (lo + hi) / 2
            x = 3 * (1 - u) ** 2 * u * x1 + 3 * (1 - u) * u * u * x2 + u ** 3
            if x < t:
                lo = u
            else:
                hi = u
        u = (lo + hi) / 2
        return 3 * (1 - u) ** 2 * u * y1 + 3 * (1 - u) * u * u * y2 + u ** 3
    return f


SETTLE = bezier(0.16, 1, 0.3, 1)       # arrives fast, settles long
GLIDE = bezier(0.65, 0, 0.35, 1)       # slow in, slow out
EASE_OUT = bezier(0.2, 0.7, 0.2, 1)
LINEAR = lambda t: min(1.0, max(0.0, t))


def smooth(t):
    t = min(1.0, max(0.0, t))
    return t * t * (3 - 2 * t)


def ramp(t, t0, t1, ease=smooth):
    """0 before t0, 1 after t1, eased between."""
    if t1 <= t0:
        return 1.0 if t >= t1 else 0.0
    return ease((t - t0) / (t1 - t0))


def window(t, t_in, t_out, fade_in=0.35, fade_out=0.25, ease_in=SETTLE, ease_out=smooth):
    """An amount that rises from t_in over fade_in and falls to 0 at t_out over fade_out."""
    return min(ramp(t, t_in, t_in + fade_in, ease_in), 1 - ramp(t, t_out - fade_out, t_out, ease_out))


# ---------------------------------------------------------------- camera

def full():
    return (SRC_W / 2, SRC_H / 2, 1.0)


def clamp_cam(cx, cy, zoom):
    """Keeps the view inside the screen."""
    zoom = max(1.0, zoom)
    half_w = W / (BASE * zoom) / 2
    half_h = H / (BASE * zoom) / 2
    cx = min(max(cx, half_w), SRC_W - half_w)
    cy = min(max(cy, half_h), SRC_H - half_h)
    return cx, cy, zoom


def cam_path(keys):
    """keys: [(t, (cx, cy, zoom), ease)], the ease is used arriving at that key. Returns f(t) -> (cx, cy, zoom).
    The zoom moves in log space, and the centre moves so that the view glides rather than swings."""
    keys = sorted(keys, key=lambda k: k[0])

    def f(t):
        if t <= keys[0][0]:
            return clamp_cam(*keys[0][1])
        for (t0, a, _), (t1, b, ease) in zip(keys, keys[1:]):
            if t <= t1:
                u = (ease or GLIDE)((t - t0) / (t1 - t0))
                z = math.exp(math.log(a[2]) + (math.log(b[2]) - math.log(a[2])) * u)
                # interpolate the centre in proportion to the zoom's progress, so a push in keeps its target steady
                if abs(b[2] - a[2]) > 1e-6:
                    w = (1 / a[2] - 1 / z) / (1 / a[2] - 1 / b[2])
                else:
                    w = u
                return clamp_cam(a[0] + (b[0] - a[0]) * w, a[1] + (b[1] - a[1]) * w, z)
        return clamp_cam(*keys[-1][1])
    return f


def view(src, cam):
    """Renders a source frame (uint8 H0 x W0 x 3, or float32) through a camera to the output size."""
    cx, cy, zoom = clamp_cam(*cam)
    s = BASE * zoom
    half_w, half_h = W / s / 2, H / s / 2
    box = (cx - half_w, cy - half_h, cx + half_w, cy + half_h)
    if src.dtype != np.uint8:
        src = np.clip(src + 0.5, 0, 255).astype(np.uint8)
    im = Image.fromarray(src)
    out = im.resize((W, H), Image.LANCZOS, box=box)
    return np.asarray(out).astype(np.float32)


def to_out(pt, cam):
    """A source pixel's place in the output."""
    cx, cy, zoom = clamp_cam(*cam)
    s = BASE * zoom
    return ((pt[0] - cx) * s + W / 2, (pt[1] - cy) * s + H / 2, s)


# ---------------------------------------------------------------- frames of a take

class Take:
    """Frames of one recording, extracted at 60 fps as PNG files named %06d.png. A file's number is its time in the
    recording x 60, so a folder may hold only the ranges the film uses; asking for a frame that is not there is an error."""

    def __init__(self, folder, fps=SRC_FPS, still=None, colour=None):
        self.folder = folder
        self.fps = fps
        self.colour = colour               # None, or a function that converts a decoded RGB frame (uint8) to sRGB
        self.still = None
        self.have = set()
        if still is not None:
            self.still = self._fit(cv2.cvtColor(cv2.imread(still), cv2.COLOR_BGR2RGB))
        else:
            self.have = set(int(f[:-4]) for f in os.listdir(folder) if f.endswith('.png'))
        self._cache = {}

    def _fit(self, im):
        if im.shape[0] != SRC_H or im.shape[1] != SRC_W:
            im = cv2.resize(im, (SRC_W, SRC_H), interpolation=cv2.INTER_AREA)
        if self.colour is not None:
            im = self.colour(im)
        return im

    def frame(self, index):
        if self.still is not None:
            return self.still
        index = int(index)
        hit = self._cache.get(index)
        if hit is None:
            if index not in self.have:
                raise KeyError('%s has no frame %d (%.3f s)' % (self.folder, index, index / self.fps))
            hit = self._fit(cv2.cvtColor(cv2.imread(os.path.join(self.folder, '%06d.png' % index)), cv2.COLOR_BGR2RGB))
            if len(self._cache) > 28:
                self._cache.pop(next(iter(self._cache)))
            self._cache[index] = hit
        return hit

    def at(self, t, span=1 / FPS):
        """The picture at source time t, exposed over `span` seconds of source time (motion blur by averaging)."""
        if self.still is not None:
            return self.still
        first = t * self.fps
        n = max(1, int(round(span * self.fps)))
        if n == 1:
            return self.frame(int(round(first)))
        acc = np.zeros((SRC_H, SRC_W, 3), np.float32)
        for k in range(n):
            acc += self.frame(int(math.floor(first + 1e-6)) + k)
        return acc / n


def time_map(knots):
    """knots: [(out_t, src_t)], piecewise linear. Returns f(out_t) -> (src_t, speed)."""
    knots = sorted(knots)

    def f(t):
        if t <= knots[0][0]:
            (a, b), (c, d) = knots[0], knots[1]
            return b + (t - a) * (d - b) / (c - a), (d - b) / (c - a)
        for (a, b), (c, d) in zip(knots, knots[1:]):
            if t <= c:
                return b + (t - a) * (d - b) / (c - a), (d - b) / (c - a)
        (a, b), (c, d) = knots[-2], knots[-1]
        return d + (t - c) * (d - b) / (c - a), (d - b) / (c - a)
    return f


def segments(parts):
    """parts: [(film_t, src_t, speed)]: from film_t on, the take plays from src_t at `speed` (0 holds a frame) until the
    next part's film_t. A new part may jump anywhere in the take (a cut inside one shot). Returns f(t) -> (src_t, speed)."""
    parts = sorted(parts)

    def f(t):
        cur = parts[0]
        for p in parts:
            if p[0] <= t + 1e-9:
                cur = p
            else:
                break
        return cur[1] + (t - cur[0]) * cur[2], cur[2]
    return f


# ---------------------------------------------------------------- veil and captions

_yy = np.arange(H, dtype=np.float32)[:, None] / H


def veil(frame, amount, side='bottom', edge=(0.60, 0.755), white=0.90, blur=26, cap=None):
    """A soft frosted fade to white where a caption sits. edge: where it starts and where it is full, as fractions of the
    height from the top (for 'top' they are mirrored). cap: (full, end) fractions from that side's own edge of the frame
    within which the veil is plain white (it hides the status bar and the island under a caption at the top)."""
    if amount <= 0.001:
        return frame
    a, b = edge
    d = _yy if side == 'bottom' else (1 - _yy)          # 0 at the far side, 1 at the veil's own edge of the frame
    m = np.clip((d - a) / (b - a), 0, 1)
    m = (m * m * (3 - 2 * m)) * amount
    small = cv2.resize(frame, (W // 4, H // 4), interpolation=cv2.INTER_AREA)
    small = cv2.GaussianBlur(small, (0, 0), blur / 4)
    soft = cv2.resize(small, (W, H), interpolation=cv2.INTER_CUBIC)
    m3 = m[:, :, None]
    out = frame * (1 - m3) + soft * m3
    w = np.full_like(m, white)
    if cap is not None:
        c = np.clip(((1 - d) - cap[0]) / (cap[1] - cap[0]), 0, 1)      # 0 inside the cap, 1 past its end
        c = 1 - c * c * (3 - 2 * c)
        w = white + (1 - white) * c
    mw = m3 * w[:, :, None]
    out = out * (1 - mw) + 255.0 * mw
    return out


@lru_cache(maxsize=None)
def _caption(path):
    im = cv2.imread(path, cv2.IMREAD_UNCHANGED)          # BGRA at 2x
    rgb = cv2.cvtColor(im[:, :, :3], cv2.COLOR_BGR2RGB).astype(np.float32)
    alpha = im[:, :, 3].astype(np.float32) / 255.0
    return rgb, alpha


def caption_line(frame, path, centre_x, baseline_y, amount, rise=16.0, scale=1.0):
    """Draws one caption line (a 2x transparent bitmap) centred at centre_x with its box's middle at baseline_y.
    amount 0..1 fades it and lifts it into place."""
    if amount <= 0.001:
        return frame
    rgb, alpha = _caption(path)
    h2, w2 = alpha.shape
    s = 0.5 * scale
    w, h = w2 * s, h2 * s
    x0 = centre_x - w / 2
    y0 = baseline_y - h / 2 + (1 - amount) * rise
    M = np.float32([[s, 0, x0], [0, s, y0]])
    a = cv2.warpAffine(alpha, M, (W, H), flags=cv2.INTER_AREA if s < 1 else cv2.INTER_LINEAR, borderValue=0)
    c = cv2.warpAffine(rgb, M, (W, H), flags=cv2.INTER_AREA if s < 1 else cv2.INTER_LINEAR, borderMode=cv2.BORDER_REPLICATE)
    a = (a * amount)[:, :, None]
    return frame * (1 - a) + c * a


# ---------------------------------------------------------------- touch indicator

_gx, _gy = np.meshgrid(np.arange(W, dtype=np.float32), np.arange(H, dtype=np.float32))


def touch(frame, x, y, t, scale=1.0, radius_pt=21.0, down=0.11, hold=0.16, up=0.34):
    """A fingertip mark at output pixel (x, y). t: seconds since the finger went down. It lands (a quick scale in), rests,
    and lets go as a ring that widens and fades. `scale` is output pixels per source pixel."""
    total = down + hold + up
    if t < -0.02 or t > total:
        return frame
    r0 = radius_pt * PT * scale
    d = np.sqrt((_gx - x) ** 2 + (_gy - y) ** 2)
    if t < down + hold:
        u = SETTLE(max(0.0, t) / down) if t < down else 1.0
        r = r0 * (1.22 - 0.22 * u)
        strength = u
        ring_w = 2.2
        fill = 0.30
    else:
        u = EASE_OUT((t - down - hold) / up)
        r = r0 * (1.0 + 0.55 * u)
        strength = 1 - u
        ring_w = 2.2
        fill = 0.30 * (1 - u)
    inside = np.clip(r - d + 0.5, 0, 1)                       # antialiased disc
    ring = np.clip(ring_w / 2 + 0.5 - np.abs(d - (r - ring_w / 2)), 0, 1)
    shade = np.clip(1 - (d - r) / (r0 * 0.45), 0, 1) * (1 - inside)   # a faint halo so it reads on white
    out = frame * (1 - (0.10 * strength * shade)[:, :, None])
    dark = np.array([22, 26, 34], np.float32)
    a_fill = (inside * fill * strength)[:, :, None]
    out = out * (1 - a_fill) + dark * a_fill
    a_ring = (ring * 0.85 * strength)[:, :, None]
    out = out * (1 - a_ring) + 255.0 * a_ring
    return out


# ---------------------------------------------------------------- output

def save(frame, path):
    cv2.imwrite(path, cv2.cvtColor(np.clip(frame + 0.5, 0, 255).astype(np.uint8), cv2.COLOR_RGB2BGR), [cv2.IMWRITE_PNG_COMPRESSION, 1])


def mix(a, b, u):
    return a * (1 - u) + b * u


# ---------------------------------------------------------------- colour

_P3_TO_SRGB = np.array([[1.2249401, -0.2249404, 0.0], [-0.0420569, 1.0420571, 0.0], [-0.0196376, -0.0786361, 1.0982735]], np.float32)
_lin_lut = np.array([(v / 255 / 12.92) if v / 255 <= 0.04045 else ((v / 255 + 0.055) / 1.055) ** 2.4 for v in range(256)], np.float32)


def p3_to_srgb(im):
    """A frame decoded from a Display P3 recording (uint8 RGB, sRGB transfer) as sRGB, out-of-gamut colours clipped."""
    lin = _lin_lut[im]
    out = np.clip(lin @ _P3_TO_SRGB.T, 0, 1)
    enc = np.where(out <= 0.0031308, out * 12.92, 1.055 * np.power(out, 1 / 2.4) - 0.055)
    return np.clip(enc * 255 + 0.5, 0, 255).astype(np.uint8)
