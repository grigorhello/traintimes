"""Checks the timing of the extracted full-size frames against the proxy (decoded from the start of the recording, so its
timing is right): for each extracted range, the frames at which the picture changes must be the same in both. A range
extracted from the middle of a still stretch can begin with copies of the next frame that changed; this finds them."""
import glob, os, sys
import cv2, numpy as np
import takes

def small(im):
    return cv2.resize(im, (100, 218), interpolation=cv2.INTER_AREA).astype(np.float32)

for folder in sorted(glob.glob('frames/*')):
    take = os.path.basename(folder)
    ks = sorted(int(os.path.basename(p)[:6]) for p in glob.glob(folder + '/*.png'))
    ranges = []
    for k in ks:
        if ranges and k == ranges[-1][1] + 1:
            ranges[-1][1] = k
        else:
            ranges.append([k, k])
    for a, b in ranges:
        pf = pp = None
        only_full, only_proxy, both = [], [], 0
        for k in range(a, b + 1):
            f = small(cv2.imread('%s/%06d.png' % (folder, k)))
            p = small(takes.proxy_frame(take, k))
            if pf is not None:
                sf = float(np.abs(f - pf).max(axis=2).mean()) if f.ndim == 3 else 0
                sp = float(np.abs(p - pp).max(axis=2).mean())
                cf, cp = sf > 0.12, sp > 0.12
                if cf and cp:
                    both += 1
                elif cf:
                    only_full.append((k, sf))
                elif cp:
                    only_proxy.append((k, sp))
            pf, pp = f, p
        # the proxy's last change before the range (does the range start inside a still stretch?)
        print('%s %d-%d: changes in both %d, only in the full frames %d, only in the proxy %d' % (take, a, b, both, len(only_full), len(only_proxy)))
        if only_full:
            print('     only full :', ' '.join('%d(%.2f)' % x for x in only_full[:14]))
        if only_proxy:
            print('     only proxy:', ' '.join('%d(%.2f)' % x for x in only_proxy[:14]))
