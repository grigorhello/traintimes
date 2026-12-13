# The landing: over the last frames of the pull-back (the camera is already straight above, the studio light is off and
# the pieces are flat), the 3D frames give way to the body's own first picture, carried by the same camera move.
# So the opening ends on the recording itself and the join is a plain cut.
#   python3 land.py <3D frames dir> <body frame png> <proj.json> <out dir> [first blend frame] [last blend frame]
import sys, os, json, shutil, numpy as np, cv2
src, body_png, pj, out = sys.argv[1:5]
F0, F1 = int(sys.argv[5]) if len(sys.argv) > 5 else 106, int(sys.argv[6]) if len(sys.argv) > 6 else 122
P = json.load(open(pj)); body = cv2.imread(body_png).astype(np.float32)
os.makedirs(out, exist_ok=True)
def homography(a, b):
    """3x3 H with b ~ H a for four point pairs, in float64."""
    A, r = [], []
    for (x, y), (u, v) in zip(a, b):
        A.append([x, y, 1, 0, 0, 0, -u * x, -u * y]); r.append(u)
        A.append([0, 0, 0, x, y, 1, -v * x, -v * y]); r.append(v)
    h = np.linalg.solve(np.array(A, np.float64), np.array(r, np.float64))
    return np.append(h, 1).reshape(3, 3)
sm = lambda x: x * x * (3 - 2 * x)
last = max(int(k) for k in P['frames'])
for i in range(0, last + 1):
    f = '%s/f%04d.png' % (src, i); o = '%s/f%04d.png' % (out, i)
    if i < F0: shutil.copyfile(f, o); continue
    acc = np.zeros_like(body)
    for c in P['frames'][str(i)]['subs']:
        acc += cv2.warpPerspective(body, homography(P['final'], c), (886, 1920), flags=cv2.INTER_LANCZOS4, borderMode=cv2.BORDER_REFLECT)
    warped = np.clip(acc / len(P['frames'][str(i)]['subs']), 0, 255)
    w = sm(min(1.0, max(0.0, (i - F0) / (F1 - F0))))
    mine = cv2.imread(f).astype(np.float32) if w < 1 else warped
    res = (1 - w) * mine + w * warped
    cv2.imwrite(o, np.clip(np.rint(res), 0, 255).astype(np.uint8))
    H = homography(P['final'], P['frames'][str(i)]['mid'])
    d = np.abs(mine - warped)
    print('frame %d  w %.3f  scale %.5f  corner moves %.2f px  | 3D frame against the carried recording: mean abs %.2f p99 %.1f' % (i, w, np.sqrt(abs(np.linalg.det(H[:2, :2]))), np.abs(np.array(P['frames'][str(i)]['mid']) - np.array(P['final'])).max(), d.mean(), np.percentile(d, 99)))
