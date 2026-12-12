"""Side-by-side half-size film frames: python3 keyframes.py <frames dir> <out.png> <n> [n …]"""
import os, sys
import cv2, numpy as np
src, out = sys.argv[1], sys.argv[2]
cells = []
for n in map(int, sys.argv[3:]):
    im = cv2.imread(os.path.join(src, 'f%04d.png' % n))
    im = cv2.resize(im, (443, 960), interpolation=cv2.INTER_AREA)
    cv2.rectangle(im, (0, 0), (443, 960), (180, 180, 180), 1)
    cv2.rectangle(im, (0, 0), (78, 18), (255, 255, 255), -1)
    cv2.putText(im, '%.2f s' % (n / 30), (3, 14), cv2.FONT_HERSHEY_SIMPLEX, 0.5, (0, 0, 220), 1, cv2.LINE_AA)
    cells.append(im)
cv2.imwrite(out, np.concatenate(cells, axis=1))
print(out, len(cells))
