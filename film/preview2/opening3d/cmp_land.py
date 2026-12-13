# usage: cmp_land.py <a rendered last frame> [the body's first frame]   how far the 3D frame is from the recording, by region
import sys, os, numpy as np, cv2, json
HERE = os.path.dirname(os.path.abspath(__file__))
a = cv2.imread(sys.argv[1]).astype(np.float32)          # mine
b = cv2.imread(sys.argv[2] if len(sys.argv) > 2 else os.path.join(HERE, '../final/A-body-first.png')).astype(np.float32)
m = json.load(open(os.path.join(HERE, 'real/meta.json')))
S = 886 / 1206; oy = -(2622 * S - 1920) / 2
def box(x0, y0, x1, y1, pad=6): return (int(x0 * S) - pad, int(y0 * S + oy) - pad, int(x1 * S) + pad + 1, int(y1 * S + oy) + pad + 1)
d = np.abs(a - b)
print('all: mean abs %.2f  p99 %.1f  max %.0f' % (d.mean(), np.percentile(d, 99), d.max()))
regs = {'label': box(*m['label']['box']), 'digits': box(*m['digits']['box']), 'pill': box(m['pill']['x0'], m['pill']['y0'], m['pill']['x1'], m['pill']['y1']),
        'card': box(m['card']['x0'], m['card']['y0'], m['card']['x1'], m['card']['y1']), 'clock': (150, 180, 740, 560), 'wall': (60, 700, 820, 1300), 'top': (0, 0, 886, 120)}
ga, gb = cv2.cvtColor(a.astype(np.uint8), cv2.COLOR_BGR2GRAY).astype(np.float32), cv2.cvtColor(b.astype(np.uint8), cv2.COLOR_BGR2GRAY).astype(np.float32)
for k, (x0, y0, x1, y1) in regs.items():
    x0, y0 = max(x0, 0), max(y0, 0)
    ra, rb = ga[y0:y1, x0:x1], gb[y0:y1, x0:x1]
    (dx, dy), resp = cv2.phaseCorrelate(rb, ra, cv2.createHanningWindow((ra.shape[1], ra.shape[0]), cv2.CV_32F))
    gra = np.abs(np.diff(ra, axis=1)).mean() + np.abs(np.diff(ra, axis=0)).mean(); grb = np.abs(np.diff(rb, axis=1)).mean() + np.abs(np.diff(rb, axis=0)).mean()
    print('%-6s mean abs %5.2f  signed %+5.2f  shift (%+.3f, %+.3f)  sharp mine %.2f body %.2f' % (k, d[y0:y1, x0:x1].mean(), (a - b)[y0:y1, x0:x1].mean(), dx, dy, gra, grb))
