#!/usr/bin/env python3
# Prepare a real Lock Screen still (1206 x 2622: the departure card with its platform posted) for the 3D opening.
#   python3 prep_real2.py <still.png> <plate@16x.png> <out dir>
# The plate is the app's own card drawn again at 16 px a point on a clear ground (film/takes/plates/render): it gives
# the letter shapes and the pill's corner sharply; the still gives every colour and every place.
# Writes clean.png (the still with the pill and its label lifted off the card), chip.png (the still with the pill's
# digits lifted off its fill), meta.json (all measures in continuous still px: a pixel i spans i .. i + 1), check.png.
import sys, json, os
import numpy as np, cv2, potrace
from PIL import Image

src, plate_src, outdir = sys.argv[1], sys.argv[2], sys.argv[3]
os.makedirs(outdir, exist_ok=True)
im = Image.open(src).convert('RGB')
A = np.asarray(im).astype(np.float32)
Hh, Ww = A.shape[:2]
LUM = np.array([0.2126, 0.7152, 0.0722], np.float32)
L = A @ LUM
P = np.asarray(Image.open(plate_src)).astype(np.float32)
PA = P[..., 3] / 255.0
K = 16 / 3                                                              # plate px per still px

def step_edge(profile, lo, hi):
    """Sub-pixel place (continuous coordinates) of the strongest step of `profile` between lo and hi."""
    p = np.convolve(profile.astype(np.float64), np.ones(3) / 3, 'same')
    g = np.gradient(p)
    i = lo + int(np.argmax(np.abs(g[lo:hi])))
    a = np.median(p[max(0, i - 12):i - 4]); b = np.median(p[i + 5:i + 13]); mid = (a + b) / 2
    best = None
    for j in range(i - 6, i + 6):
        if (p[j] - mid) * (p[j + 1] - mid) <= 0 and p[j] != p[j + 1]:
            x = j + (mid - p[j]) / (p[j + 1] - p[j])
            if best is None or abs(x - i) < abs(best - i): best = x
    return float(best if best is not None else i) + 0.5

def first_smooth(px, i, step, tol=14, far=3, lim=12):
    """Walking from index i by `step`, the first pixel that already equals the one `far` further on (the wallpaper)."""
    for k in range(lim):
        j = i + k * step
        if np.abs(px[j] - px[j + far * step]).sum() < tol: return j
    return i + lim * step

def fit_corner(pts, grid_a, grid_n=np.arange(2.0, 3.81, 0.02)):
    """Superellipse corner |u|^n + |v|^n = 1 on a square of side a; pts = (px in from one side, px in from the other)."""
    best = (1e18, None, None)
    for a_ in grid_a:
        m = (pts[:, 0] < a_) & (pts[:, 1] < a_)
        if m.sum() < 8: continue
        u, v = np.maximum((a_ - pts[m, 0]) / a_, 0), np.maximum((a_ - pts[m, 1]) / a_, 0)
        rest = np.minimum(pts[~m, 0], pts[~m, 1])                       # beyond the corner the outline is the straight side
        for n_ in grid_n:
            res = ((u ** n_ + v ** n_) ** (1 / n_) - 1) * a_
            err = float(np.mean(np.concatenate([res, rest]) ** 2))
            if err < best[0]: best = (err, float(a_), float(n_))
    return best[1], best[2], best[0] ** 0.5

# ---- the card: its body, then its outer outline (the body wears a 1 pt light rim) and its continuous corner ----
top = float(np.median([step_edge(L[:, x], 1860, 2000) for x in (300, 603, 800)]))
bottom = float(np.median([step_edge(L[:, x], 2180, 2290) for x in (300, 603, 800)]))
left = float(np.median([step_edge(L[y, :], 15, 90) for y in (int(top) + 120, int(top) + 150, int(top) + 180)]))
right = float(np.median([step_edge(L[y, :], 1132, 1195) for y in (int(top) + 150, int(top) + 165, int(top) + 220)]))
ob = float(np.median([first_smooth(A[:, x], int(bottom - 0.5), 1) for x in (300, 603, 800)]))
ot = float(np.median([first_smooth(A[:, x], int(top - 0.5), -1) + 1 for x in (300, 603, 800)]))
orr = float(np.median([first_smooth(A[y], int(right - 0.5), 1) for y in (int(top) + 150, int(top) + 165, int(top) + 220)]))
ol = float(np.median([first_smooth(A[y], int(left - 0.5), -1) + 1 for y in (int(top) + 150, int(top) + 165, int(top) + 220)]))
pts = []
for sx in (1, -1):                                                      # the two bottom corners
    side = ol if sx > 0 else orr
    for d in range(2, 125):
        x = int(side + sx * (d + 0.5)); col = A[:, x]; y = int(ob) + 4
        while y > ob - 140 and np.abs(col[y] - col[y + 4]).sum() < 30: y -= 1
        pts.append((d + 0.5, ob - (y + 1)))
    for e in range(2, 125):
        y = int(ob - e - 0.5); row = A[y]; x = int(side - sx * 5)
        while abs(x - side) < 140 and np.abs(row[x] - row[x - sx * 4]).sum() < 30: x += sx
        pts.append(((x - side) if sx > 0 else (side - (x + 1)), e + 0.5))
ca, cn, ce = fit_corner(np.array(pts, np.float64), np.arange(56, 131, 0.5))
print('card outer', ol, ot, orr, ob, 'w', orr - ol, 'h', ob - ot, '| corner a', ca, 'n', round(cn, 2), 'rms', round(ce, 2), '| body', round(left, 2), round(top, 2), round(right, 2), round(bottom, 2))
assert abs((orr - ol) * K - P.shape[1]) < 8 and abs((ob - ot) * K - P.shape[0]) < 8, 'the plate is not this card'
p2s = lambda x, y: (ol + x / K, ot + y / K)                             # plate px -> still px

# ---- the pill: found on the plate (the largest run of its fill's alpha), measured on the still ----
right_half = PA[:, PA.shape[1] // 2:]
vals, cnt = np.unique(np.round(right_half * 255).astype(int), return_counts=True)
af = float(sorted((c, v) for c, v in zip(cnt, vals) if 5 < v < 250)[-1][1]) / 255
fillm = np.abs(PA - af) < 0.02
rows = np.where(fillm.sum(1) > 300)[0]; cols = np.where(fillm[rows.min():rows.max()].sum(0) > 200)[0]
px0, py0 = p2s(cols.min(), rows.min()); px1, py1 = p2s(cols.max() + 1, rows.max() + 1)
ym, xm = int((py0 + py1) / 2), int((px0 + px1) / 2)
pill_l = step_edge(L[ym], int(px0) - 7, int(px0) + 7); pill_r = step_edge(L[ym], int(px1) - 7, int(px1) + 7)
pill_t = step_edge(L[:, xm], int(py0) - 7, int(py0) + 7); pill_b = step_edge(L[:, xm], int(py1) - 7, int(py1) + 7)   # the digits stand well inside
# its corner, from the plate
c0, r0 = cols.min(), rows.min(); pp = []
edge = af / 2
for d in range(2, 330, 2):
    col = PA[r0 - 4:r0 + 400, c0 + d]; i = int(np.argmax(col >= edge)); f = (edge - col[i - 1]) / max(col[i] - col[i - 1], 1e-6)
    pp.append(((d + 0.5) / K, (i - 1 + f + 0.5 - 4) / K))
    row = PA[r0 + d, c0 - 4:c0 + 400]; i = int(np.argmax(row >= edge)); f = (edge - row[i - 1]) / max(row[i] - row[i - 1], 1e-6)
    pp.append(((i - 1 + f + 0.5 - 4) / K, (d + 0.5) / K))
pa, pn, pe = fit_corner(np.array(pp, np.float64), np.arange(24, 80.5, 0.5))
print('pill', round(pill_l, 2), round(pill_t, 2), round(pill_r, 2), round(pill_b, 2), 'w', round(pill_r - pill_l, 2), 'h', round(pill_b - pill_t, 2), '| corner a', pa, 'n', round(pn, 2), 'rms', round(pe, 2), '| fill alpha', round(af, 4), '| plate says', [round(v, 2) for v in (px0, py0, px1, py1)])

# ---- the plate's letters, set on the still's own letters (to a part of a pixel) ----
def plate_to_still(alpha, box):
    """The plate's coverage `alpha` (16 px a point) resampled onto still pixels of `box` (x0, y0, x1, y1)."""
    x0, y0, x1, y1 = box
    M = np.float32([[1 / K, 0, ol - x0 + 0.5 / K - 0.5], [0, 1 / K, ot - y0 + 0.5 / K - 0.5]])
    return cv2.warpAffine(alpha, M, (x1 - x0, y1 - y0), flags=cv2.INTER_AREA)

def centroid(w):
    ys, xs = np.mgrid[0:w.shape[0], 0:w.shape[1]]; s = w.sum()
    return float((w * xs).sum() / s), float((w * ys).sum() / s)

def settle(box, still_w, plate_w, tag):
    """How far the plate's shape sits from the still's, in still px: the best fit over a wide search, then a fine one.
    (A centre of mass alone is pulled by anything else in the box, and was 1 px off for the label.)"""
    def err(ddx, ddy):
        sh = cv2.warpAffine(plate_w, np.float32([[1, 0, ddx], [0, 1, ddy]]), plate_w.shape[::-1], flags=cv2.INTER_LINEAR)
        m = 6; return float(np.mean((sh[m:-m, m:-m] - still_w[m:-m, m:-m]) ** 2))
    best = (1e18, 0.0, 0.0)
    for step, span in ((0.5, 5.0), (0.1, 0.6), (0.02, 0.12)):
        cx, cy = best[1], best[2]
        for ddx in np.arange(cx - span, cx + span + 1e-6, step):
            for ddy in np.arange(cy - span, cy + span + 1e-6, step):
                e = err(ddx, ddy)
                if e < best[0]: best = (e, float(ddx), float(ddy))
    cs, cp = centroid(still_w), centroid(plate_w)
    print(' settle', tag, 'by', round(best[1], 2), round(best[2], 2), 'px, rms', round(best[0] ** 0.5, 4), '| centre of mass says', round(cs[0] - cp[0], 2), round(cs[1] - cp[1], 2))
    return best[1], best[2]

def bbox_of(mask, x0, y0, pad=0):
    ys, xs = np.where(mask)
    return [int(x0 + xs.min() - pad), int(y0 + ys.min() - pad), int(x0 + xs.max() + 1 + pad), int(y0 + ys.max() + 1 + pad)]

def under(reg, glyph):
    """The slow ground of `reg` under its letters: a quadratic surface through the pixels well clear of `glyph`."""
    clear = cv2.dilate((glyph > 0.02).astype(np.uint8), np.ones((3, 3), np.uint8), iterations=5) == 0
    ys, xs = np.where(clear); s = 100.0
    basis = lambda x, y: np.stack([np.ones_like(x), x / s, y / s, x * x / s / s, x * y / s / s, y * y / s / s], 1)
    coef, *_ = np.linalg.lstsq(basis(xs.astype(np.float64), ys.astype(np.float64)), reg[ys, xs].astype(np.float64), rcond=None)
    yy, xx = np.mgrid[0:reg.shape[0], 0:reg.shape[1]]
    return (basis(xx.reshape(-1).astype(np.float64), yy.reshape(-1).astype(np.float64)) @ coef).reshape(reg.shape).astype(np.float32)

# the digits: white on the fill, inside the pill
ib = [int(pill_l) + 4, int(pill_t) + 4, int(pill_r) - 4, int(pill_b) - 4]
reg = L[ib[1]:ib[3], ib[0]:ib[2]]
dig_p = np.clip((plate_to_still(PA, ib) - af) / (1 - af), 0, 1)
bg = under(reg, dig_p); l_fill = float(np.median(bg))
dig_s = np.clip((reg - bg) / (255 - bg), 0, 1)
ddx, ddy = settle(ib, dig_s, dig_p, 'digits')
dig_box = bbox_of(dig_s > 0.25, ib[0], ib[1])
# the label: a soft white over the card, above the pill
lb = [int(pill_l) - 40, int(top) + 30, int(right) - 20, int(pill_t) - 8]
reg = L[lb[1]:lb[3], lb[0]:lb[2]]
lpb = [int((lb[0] - ol) * K), int((lb[1] - ot) * K), int((lb[2] - ol) * K), int((lb[3] - ot) * K)]     # that box on the plate
PL = np.zeros_like(PA); PL[lpb[1]:lpb[3], lpb[0]:lpb[2]] = PA[lpb[1]:lpb[3], lpb[0]:lpb[2]]
lab_p = plate_to_still(PL, lb); la_max = float(PL.max())
bg = under(reg, lab_p); l_ground = float(np.median(bg))
lab_s = np.clip((reg - bg) / ((255 - bg) * la_max), 0, 1)
ldx, ldy = settle(lb, lab_s, np.clip(lab_p / la_max, 0, 1), 'label')
# how strong the label's white really is on the Lock Screen (iOS sets a Live Activity's second-rank text back a little)
sh = cv2.warpAffine(np.clip(lab_p / la_max, 0, 1), np.float32([[1, 0, ldx], [0, 1, ldy]]), lab_p.shape[::-1], flags=cv2.INTER_LINEAR)
raw = (reg - bg) / (255 - bg)                                           # the still's white over its ground, unclipped
core = sh > 0.9
lab_white = float(np.median(raw[core])) if core.sum() > 20 else la_max
k_ls = float((raw * sh).sum() / (sh * sh).sum())
print(' label white: plate says', round(la_max, 3), '| still, where the plate is solid:', round(lab_white, 3), '| least squares', round(k_ls, 3), '| solid px', int(core.sum()))
lab_s = np.clip(raw / lab_white, 0, 1)
lab_box = bbox_of(lab_s > 0.3, lb[0], lb[1])
lab_rgb = np.array([255.0 * la_max] * 3)                                # set in the shader as white at la_max over the card; here only for the record
print('label box', lab_box, 'colour', [round(float(v), 1) for v in lab_rgb], '| digits box', dig_box, '| fill lum', round(l_fill, 1), 'ground lum', round(l_ground, 1))

def trace(alpha, level, dx, dy, tag):
    """Outline of plate coverage >= level, as SVG path data in continuous still px."""
    ys, xs = np.where(alpha >= level); x0, y0, x1, y1 = xs.min() - 4, ys.min() - 4, xs.max() + 5, ys.max() + 5
    big = cv2.resize(alpha[y0:y1, x0:x1], None, fx=2, fy=2, interpolation=cv2.INTER_CUBIC)
    pl = potrace.Bitmap(big < level).trace(turdsize=8, alphamax=1.1, opticurve=True, opttolerance=0.4)   # this potrace takes False as ink
    d = []; f = lambda p: '%.3f,%.3f' % (ol + (x0 + p.x / 2) / K + dx, ot + (y0 + p.y / 2) / K + dy)
    n = 0
    for c in pl:
        d.append('M' + f(c.start_point)); n += 1
        for s in c.segments:
            if s.is_corner: d.append('L' + f(s.c) + 'L' + f(s.end_point))
            else: d.append('C' + f(s.c1) + ' ' + f(s.c2) + ' ' + f(s.end_point))
        d.append('Z')
    print(' traced', tag, n, 'contours')
    return ''.join(d)

# the plate's region of each: the label's letters above the pill, the digits inside it
pr0, pr1 = rows.min(), rows.max() + 1
dig_alpha = np.zeros_like(PA); dig_alpha[pr0:pr1, cols.min():cols.max() + 1] = PA[pr0:pr1, cols.min():cols.max() + 1]
lab_d = trace(PL, 0.5 * la_max, ldx, ldy, 'label')
dig_d = trace(dig_alpha, (af + 1) / 2, ddx, ddy, 'digits')

# ---- lift the pill and its label off the card; lift the digits off the pill ----
def rr_cover(x0, y0, x1, y1, a, n):
    """Coverage (0..1) of a superellipse-cornered rectangle on the still's pixel grid, 4 x 4 samples a pixel."""
    X0, Y0, X1, Y1 = int(x0) - 2, int(y0) - 2, int(x1) + 3, int(y1) + 3
    s = (np.arange(4) + 0.5) / 4
    ys = (np.arange(Y0, Y1)[:, None] + s[None, :]).reshape(-1); xs = (np.arange(X0, X1)[:, None] + s[None, :]).reshape(-1)
    yy, xx = np.meshgrid(ys, xs, indexing='ij')
    dx = np.minimum(xx - x0, x1 - xx); dy = np.minimum(yy - y0, y1 - yy)
    ins = (dx >= 0) & (dy >= 0)
    u, v = np.clip((a - dx) / a, 0, 1), np.clip((a - dy) / a, 0, 1)
    ins &= (u ** n + v ** n) <= 1
    cov = ins.reshape(Y1 - Y0, 4, X1 - X0, 4).mean((1, 3)).astype(np.float32)
    full = np.zeros((Hh, Ww), np.float32); full[Y0:Y1, X0:X1] = cov
    return full

cov = rr_cover(pill_l, pill_t, pill_r, pill_b, pa, pn)
k3 = np.ones((3, 3), np.uint8)
digm = np.zeros((Hh, Ww), np.uint8); digm[ib[1]:ib[3], ib[0]:ib[2]] = (dig_s > 0.02)
digm = cv2.dilate(digm, k3, iterations=2)
labm = np.zeros((Hh, Ww), np.uint8); labm[lb[1]:lb[3], lb[0]:lb[2]] = (lab_s > 0.03)
labm = cv2.dilate(labm, k3, iterations=2)
edgem = ((cov > 0.001) & (cov < 0.999)).astype(np.uint8); edgem = cv2.dilate(edgem, k3, iterations=1)

def inpaint(img, mask):
    out8 = np.clip(img + 0.5, 0, 255).astype(np.uint8)
    res = cv2.inpaint(out8, mask.astype(np.uint8), 5, cv2.INPAINT_TELEA).astype(np.float32)
    keep = img.copy(); keep[mask > 0] = res[mask > 0]
    # the ground is a slow gradient: smooth what was painted in, so that no brush mark stays
    soft = cv2.GaussianBlur(keep, (0, 0), 2.0); w = cv2.GaussianBlur(mask.astype(np.float32), (0, 0), 1.0)[..., None]
    return keep * (1 - w) + soft * w

# the card's ground under the pill: take the white fill back out
ground = (A - 255.0 * af * cov[..., None]) / (1 - af * cov[..., None])
lab_rgb = 255.0 * lab_white + (1 - lab_white) * np.median(ground[lab_box[1]:lab_box[3], lab_box[0]:lab_box[2]].reshape(-1, 3), 0)
clean = inpaint(ground, np.maximum(np.maximum(digm, labm), edgem))
Image.fromarray(np.clip(clean + 0.5, 0, 255).astype(np.uint8)).save(os.path.join(outdir, 'clean.png'))
# the pill's own face: that ground under the fill again, without the digits
chip = clean * (1 - af) + 255.0 * af
chip_img = A.copy(); inner = cov > 0
chip_img[inner] = chip[inner]
Image.fromarray(np.clip(chip_img + 0.5, 0, 255).astype(np.uint8)).save(os.path.join(outdir, 'chip.png'))
res = np.abs(chip_img - A)[(cov > 0.999) & (digm == 0)]
print('pill face against the still, away from the digits: mean abs', round(float(res.mean()), 3), 'max', float(res.max()))

meta = {
    'size': [Ww, Hh],
    'card': {'x0': ol, 'y0': ot, 'x1': orr, 'y1': ob, 'a': ca, 'n': cn, 'rim': float(np.median([left - ol, top - ot, orr - right, ob - bottom])) + 1.0},
    'pill': {'x0': pill_l, 'y0': pill_t, 'x1': pill_r, 'y1': pill_b, 'a': pa, 'n': pn, 'alpha': af},
    'label': {'box': lab_box, 'rgb': [float(v) for v in lab_rgb], 'alpha': lab_white, 'd': lab_d},
    'digits': {'box': dig_box, 'rgb': [255, 255, 255], 'd': dig_d},
    'ground': [float(v) for v in clean[int(pill_t):int(pill_b), int(pill_l):int(pill_r)].reshape(-1, 3).mean(0)],
    'fill': [float(v) for v in chip[int(pill_t) + 8:int(pill_b) - 8, int(pill_l) + 8:int(pill_r) - 8].reshape(-1, 3).mean(0)],
}
json.dump(meta, open(os.path.join(outdir, 'meta.json'), 'w'))
print('label path', len(lab_d), 'digits path', len(dig_d), 'ground', [round(v) for v in meta['ground']], 'fill', [round(v) for v in meta['fill']], 'rim', round(meta['card']['rim'], 2))
x0, y0, x1, y1 = int(ol) - 20, int(ot) - 20, int(orr) + 20, int(ob) + 20
sheet = np.concatenate([A[y0:y1, x0:x1], clean[y0:y1, x0:x1], chip_img[y0:y1, x0:x1]], 0)
Image.fromarray(np.clip(sheet, 0, 255).astype(np.uint8)).save(os.path.join(outdir, 'check.png'))
