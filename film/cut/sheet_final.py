"""Contact sheet of rendered film frames: python3 sheet_final.py <frames dir> <out.png> [step frames] [cols] [first] [last]"""
import glob, os, sys
import cv2, numpy as np
src, out = sys.argv[1], sys.argv[2]
step = int(sys.argv[3]) if len(sys.argv) > 3 else 15
cols = int(sys.argv[4]) if len(sys.argv) > 4 else 10
files = sorted(glob.glob(os.path.join(src, 'f*.png')))
first = int(sys.argv[5]) if len(sys.argv) > 5 else 0
last = int(sys.argv[6]) if len(sys.argv) > 6 else len(files) - 1
cells = []
for n in range(first, last + 1, step):
    im = cv2.imread(os.path.join(src, 'f%04d.png' % n))
    if im is None:
        continue
    im = cv2.resize(im, (222, 480), interpolation=cv2.INTER_AREA)
    cv2.rectangle(im, (0, 0), (58, 15), (255, 255, 255), -1)
    cv2.putText(im, '%.2f s' % (n / 30), (3, 12), cv2.FONT_HERSHEY_SIMPLEX, 0.42, (0, 0, 220), 1, cv2.LINE_AA)
    cv2.rectangle(im, (0, 0), (221, 479), (200, 200, 200), 1)
    cells.append(im)
rows = []
for r in range(0, len(cells), cols):
    row = cells[r:r + cols]
    while len(row) < cols:
        row.append(np.full((480, 222, 3), 255, np.uint8))
    rows.append(np.concatenate(row, axis=1))
img = np.concatenate(rows, axis=0)
cv2.imwrite(out, img)
print(out, img.shape[1], 'x', img.shape[0], len(cells), 'frames')
