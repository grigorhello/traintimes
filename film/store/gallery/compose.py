#!/usr/bin/env python3
"""App Store screenshots for Train Times: one HTML page per screenshot (1320 x 2868), drawn by render.cjs with headless
Chromium. Layout after appstore/design/compose.py on branch claude/project-thread-q3ckpq (same phone place and size).
Every picture of the app is a real capture from the iPhone 17 Pro Max simulator; drawn here: the ground, the caption,
Apple's bezel and, on the first slide, the Lock Screen card shown again larger (cropped from the same capture)."""
import json, os, sys, html
ROOT = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(ROOT, "build/html")
BEZEL = os.path.join(ROOT, "bezel.png")
FONT = "/usr/share/fonts/opentype/inter/InterDisplay-Bold.otf"
W, H = 1320, 2868
BZ_W, BZ_H, SC_X, SC_Y, SC_R = 1470, 3000, 75, 66, 195      # Apple's bezel: screen 1320 x 2868 at (75, 66)
PHONE_W = 1110
S = PHONE_W / BZ_W
PHONE_H = BZ_H * S
PHONE_X = (W - PHONE_W) / 2
PHONE_BOTTOM = 112
PHONE_Y = H - PHONE_H - PHONE_BOTTOM
THEMES = {
    "light": dict(bg="linear-gradient(180deg,#F5F8F6 0%,#E8EFEA 100%)", ink="#111827", accent="#0C7B53",
                  shadow="drop-shadow(0 36px 56px rgba(17,40,28,.16))"),
    "dark": dict(bg="linear-gradient(180deg,#10251B 0%,#06110C 100%)", ink="#FFFFFF", accent="#6EE7B7",
                 shadow="drop-shadow(0 36px 70px rgba(0,0,0,.55))"),
}
def caption_html(text):
    out, emph = [], False
    for part in text.split("*"):
        part = html.escape(part).replace("|", "<br>")
        out.append(f"<em>{part}</em>" if emph else part)
        emph = not emph
    return "".join(out)
def page(slide):
    t = THEMES[slide.get("theme", "light")]
    shot = os.path.join(ROOT, slide["shot"])
    extra = ""
    if "card" in slide:
        c = slide["card"]; x, y, w, h = c["crop"]; dw = c["width"]; k = dw / w
        cx = PHONE_X + (SC_X + x + w / 2) * S
        cy = PHONE_Y + (SC_Y + y + h / 2) * S + c.get("dy", 0)
        r = c.get("radius", 66) * k
        extra = (f'<div class="card" style="left:{cx - dw/2:.1f}px;top:{cy - h*k/2:.1f}px;width:{dw:.1f}px;'
                 f'height:{h*k:.1f}px;border-radius:{r:.1f}px;background-image:url(file://{shot});'
                 f'background-size:{W*k:.1f}px {H*k:.1f}px;background-position:{-x*k:.1f}px {-y*k:.1f}px"></div>')
    return f"""<!doctype html><html><head><meta charset="utf-8"><style>
@font-face{{font-family:"Cap";src:url(file://{FONT});font-weight:700}}
html,body{{margin:0;padding:0}}
body{{width:{W}px;height:{H}px;overflow:hidden;position:relative;background:{t['bg']};font-family:"Cap";
 -webkit-font-smoothing:antialiased}}
.capwrap{{position:absolute;left:0;right:0;top:0;height:{PHONE_Y:.1f}px;display:flex;align-items:center;justify-content:center}}
.cap{{margin:0;white-space:nowrap;text-align:center;font-weight:700;font-size:{slide.get('size',114)}px;line-height:1.09;
 letter-spacing:-0.028em;color:{t['ink']};padding-top:14px;font-feature-settings:"ss01" 0,"cv11" 1}}
.cap em{{font-style:normal;color:{t['accent']}}}
.phone{{position:absolute;left:{PHONE_X:.2f}px;top:{PHONE_Y:.2f}px;width:{PHONE_W}px;height:{PHONE_H:.2f}px;filter:{t['shadow']}}}
.screen{{position:absolute;left:{SC_X*S:.3f}px;top:{SC_Y*S:.3f}px;width:{W*S:.3f}px;height:{H*S:.3f}px;
 border-radius:{SC_R*S:.1f}px;overflow:hidden;background:#000}}
.screen img{{width:100%;height:100%;display:block}}
.bezel{{position:absolute;left:0;top:0;width:100%;height:100%}}
.card{{position:absolute;background-repeat:no-repeat;box-shadow:0 34px 70px rgba(4,16,30,.42),0 10px 22px rgba(4,16,30,.22)}}
</style></head><body>
<div class="capwrap"><p class="cap" id="cap">{caption_html(slide["caption"])}</p></div>
<div class="phone"><div class="screen"><img src="file://{shot}"></div><img class="bezel" src="file://{BEZEL}"></div>
{extra}
</body></html>"""
slides = json.load(open(os.path.join(ROOT, sys.argv[1] if len(sys.argv) > 1 else "slides.json")))
os.makedirs(OUT, exist_ok=True)
for s in slides:
    open(os.path.join(OUT, s["id"] + ".html"), "w").write(page(s)); print(s["id"])
