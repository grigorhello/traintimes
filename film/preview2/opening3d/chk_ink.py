# Does the traced ink, laid over the clean plate the way iOS lays it (in encoded values), give the recorded still back?
import re, os, json, numpy as np, cv2, sys
HERE = os.path.dirname(os.path.abspath(__file__))
m = json.load(open(os.path.join(HERE, 'real/meta.json')))
still = cv2.imread(os.path.join(HERE, '../../takes/shots/L-departure.png')).astype(np.float32)
clean = cv2.imread(os.path.join(HERE, 'real/clean.png')).astype(np.float32)
def polys(d):
    out, cur, pos = [], [], None
    for cmd, args in re.findall(r'([MLCZ])([^MLCZ]*)', d):
        v = [float(x) for x in re.findall(r'-?\d+\.?\d*', args)]
        if cmd == 'M': cur = [(v[0], v[1])]; pos = (v[0], v[1])
        elif cmd == 'L':
            cur.append((v[0], v[1])); pos = (v[0], v[1])
        elif cmd == 'C':
            p0 = np.array(pos); c1, c2, p3 = np.array(v[0:2]), np.array(v[2:4]), np.array(v[4:6])
            for t in np.linspace(0, 1, 13)[1:]:
                q = (1-t)**3*p0 + 3*(1-t)**2*t*c1 + 3*(1-t)*t*t*c2 + t**3*p3; cur.append((q[0], q[1]))
            pos = (v[4], v[5])
        elif cmd == 'Z': out.append(np.array(cur)); cur = []
    return out
def cover(d, box, ss=8, dx=0.0, dy=0.0):
    x0, y0, x1, y1 = box; w, h = (x1 - x0) * ss, (y1 - y0) * ss
    img = np.zeros((h, w), np.uint8)
    cv2.fillPoly(img, [np.round((p + [dx - x0, dy - y0]) * ss * 16).astype(np.int32) for p in polys(d)], 255, shift=4)
    return cv2.resize(img, (x1 - x0, y1 - y0), interpolation=cv2.INTER_AREA).astype(np.float32) / 255
for name, alpha, pillfill in (('label', m['label']['alpha'], 0.0), ('digits', 1.0, m['pill']['alpha'])):
    b = m[name]['box']; box = [b[0] - 10, b[1] - 10, b[2] + 10, b[3] + 10]
    S = still[box[1]:box[3], box[0]:box[2]]; C = clean[box[1]:box[3], box[0]:box[2]]
    base = C + (255 - C) * pillfill                       # the pill's white fill goes over the ground first
    best = None
    for dx in np.arange(-1.5, 1.51, 0.1):
        for dy in np.arange(-0.6, 0.61, 0.1):
            cv = cover(m[name]['d'], box, dx=dx, dy=dy)[..., None]
            e = np.abs(base + (255 - base) * alpha * cv - S).mean()
            if best is None or e < best[0]: best = (e, dx, dy)
    cv0 = cover(m[name]['d'], box)[..., None]; e0 = np.abs(base + (255 - base) * alpha * cv0 - S).mean()
    print('%-6s as placed: mean abs %.2f | best shift (%+.1f, %+.1f): %.2f | signed as placed %+.2f' % (name, e0, best[1], best[2], best[0], (base + (255 - base) * alpha * cv0 - S).mean()))
