"""A sheet of stills for a quick look at the film: python3 deliver_sheet.py <frames dir> <out.png> <frame> [frame …]"""
import os, sys
import cv2, numpy as np
from PIL import Image, ImageDraw, ImageFont
src, out = sys.argv[1], sys.argv[2]
frames = list(map(int, sys.argv[3:]))
cols = (len(frames) + 1) // 2
cw, ch, gap, top = 332, 720, 22, 44
W = cols * cw + (cols + 1) * gap
H = 2 * (ch + top) + 3 * gap
sheet = Image.new('RGB', (W, H), (247, 247, 249))
draw = ImageDraw.Draw(sheet)
font = None
for path in ('/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf', '/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf'):
    if os.path.exists(path):
        font = ImageFont.truetype(path, 22)
        break
for k, n in enumerate(frames):
    im = cv2.cvtColor(cv2.imread(os.path.join(src, 'f%04d.png' % n)), cv2.COLOR_BGR2RGB)
    im = Image.fromarray(im).resize((cw, ch), Image.LANCZOS)
    r, c = divmod(k, cols)
    x = gap + c * (cw + gap)
    y = gap + r * (ch + top + gap)
    draw.text((x + 2, y + 8), '%.1f s' % (n / 30), fill=(90, 90, 98), font=font)
    sheet.paste(im, (x, y + top))
    draw.rectangle((x - 1, y + top - 1, x + cw, y + top + ch), outline=(214, 214, 220))
sheet.save(out)
print(out, sheet.size)
