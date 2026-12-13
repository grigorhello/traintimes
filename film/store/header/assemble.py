#!/usr/bin/env python3
"""assemble.py <renderdir> <seqdir>: mix the loop's first frames (the last loop's platform leaves during the move in)."""
import sys, os, numpy as np
from PIL import Image
src, dst = sys.argv[1], sys.argv[2]; os.makedirs(dst, exist_ok=True)
F0, F1, TOTAL = 15, 42, 300
sm = lambda x: x * x * (3 - 2 * x)
ld = lambda d, f: np.asarray(Image.open(f'{src}/{d}/f{f:04d}.png').convert('RGB'), dtype=np.float32)
for f in range(TOTAL):
    if f < F0: im = ld('B', f)
    elif f <= F1:
        a = sm((f - F0 + 1) / (F1 - F0 + 2)); im = ld('B', f) * (1 - a) + ld('A', f) * a
    else: im = ld('A', f)
    Image.fromarray(np.clip(im + 0.5, 0, 255).astype(np.uint8)).save(f'{dst}/f{f:04d}.png', compress_level=1)
print('assembled', TOTAL)
