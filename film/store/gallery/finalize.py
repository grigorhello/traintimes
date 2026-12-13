#!/usr/bin/env python3
"""Export the rendered slides as opaque sRGB PNGs at both iPhone sizes."""
import sys, os
from PIL import Image, ImageCms
src, out = sys.argv[1], sys.argv[2]
srgb = ImageCms.ImageCmsProfile(ImageCms.createProfile('sRGB')).tobytes()
big = os.path.join(out, 'screenshots'); small = os.path.join(out, 'screenshots-6.3-inch')
os.makedirs(big, exist_ok=True); os.makedirs(small, exist_ok=True)
for name in sorted(os.listdir(src)):
    if not name.endswith('.png'): continue
    im = Image.open(os.path.join(src, name))
    assert im.size == (1320, 2868), (name, im.size)
    im = im.convert('RGB')
    im.save(os.path.join(big, name), optimize=True, icc_profile=srgb)
    im.resize((1206, 2622), Image.LANCZOS).save(os.path.join(small, name), optimize=True, icc_profile=srgb)
    print(name, 'ok')
