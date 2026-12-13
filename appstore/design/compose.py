#!/usr/bin/env python3
"""App Store screenshots for Train Times: writes one HTML page per screenshot (1320 x 2868) from the captures in
appstore/raw, for render.sh to draw with headless Chrome. Run from the repository's root:
    python3 appstore/design/compose.py [slide id ...]
The pages go to build/appstore/html. Every picture of the app is a real capture from the iPhone 17 Pro Max simulator
(appstore/shoot.sh); the only things drawn here are the background, the caption, Apple's bezel and, on one slide, the
Lock Screen card shown again larger (cropped from the same capture)."""
import json, os, sys, html

ROOT = os.getcwd()
RAW = os.path.join(ROOT, "appstore/raw")
OUT = os.path.join(ROOT, "build/appstore/html")
BEZEL = os.path.join(ROOT, "appstore/design/bezel-iphone-pro-max.png")
W, H = 1320, 2868
# Apple's bezel (iPhone Pro Max, from Apple Design Resources): 1470 x 3000, screen 1320 x 2868 at (75, 66).
BZ_W, BZ_H, SC_X, SC_Y, SC_R = 1470, 3000, 75, 66, 195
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
    "green": dict(bg="linear-gradient(180deg,#0E8A5C 0%,#0A6A47 100%)", ink="#FFFFFF", accent="#C8F5DF",
                  shadow="drop-shadow(0 36px 70px rgba(4,40,26,.40))"),
}

def caption_html(text):
    # *word* marks the one emphasised phrase; | marks a line break.
    out, emph = [], False
    for part in text.split("*"):
        part = html.escape(part).replace("|", "<br>")
        out.append(f"<em>{part}</em>" if emph else part)
        emph = not emph
    return "".join(out)

def page(slide):
    t = THEMES[slide.get("theme", "light")]
    shot = os.path.join(RAW, slide["shot"] + ".png")
    extra = ""
    if "card" in slide:
        # The Lock Screen card again, larger than the phone: cropped from the same capture (native pixels, 3 px a pt),
        # drawn at `width` px, its middle where the card's middle is on the phone.
        c = slide["card"]
        x, y, w, h = c["crop"]
        dw = c["width"]
        k = dw / w
        cx = PHONE_X + (SC_X + x + w / 2) * S
        cy = PHONE_Y + (SC_Y + y + h / 2) * S
        r = c.get("radius", 66) * k
        extra = (f'<div class="card" style="left:{cx - dw/2:.1f}px;top:{cy - h*k/2:.1f}px;width:{dw:.1f}px;'
                 f'height:{h*k:.1f}px;border-radius:{r:.1f}px;background-image:url(file://{shot});'
                 f'background-size:{W*k:.1f}px {H*k:.1f}px;background-position:{-x*k:.1f}px {-y*k:.1f}px"></div>')
    cap = caption_html(slide["caption"])
    return f"""<!doctype html><html><head><meta charset="utf-8"><style>
html,body{{margin:0;padding:0}}
body{{width:{W}px;height:{H}px;overflow:hidden;position:relative;background:{t['bg']};
 font-family:-apple-system,BlinkMacSystemFont,system-ui;-webkit-font-smoothing:antialiased}}
.capwrap{{position:absolute;left:0;right:0;top:0;height:{PHONE_Y:.1f}px;display:flex;align-items:center;justify-content:center}}
.cap{{margin:0 90px;text-align:center;font-weight:700;font-size:{slide.get('size',104)}px;line-height:1.09;
 letter-spacing:-0.024em;color:{t['ink']};padding-top:14px}}
.cap em{{font-style:normal;color:{t['accent']}}}
.phone{{position:absolute;left:{PHONE_X:.2f}px;top:{PHONE_Y:.2f}px;width:{PHONE_W}px;height:{PHONE_H:.2f}px;filter:{t['shadow']}}}
.screen{{position:absolute;left:{SC_X*S:.3f}px;top:{SC_Y*S:.3f}px;width:{W*S:.3f}px;height:{H*S:.3f}px;
 border-radius:{SC_R*S:.1f}px;overflow:hidden;background:#000}}
.screen img{{width:100%;height:100%;display:block}}
.bezel{{position:absolute;left:0;top:0;width:100%;height:100%}}
.card{{position:absolute;background-repeat:no-repeat;box-shadow:0 30px 60px rgba(0,0,0,.35),0 8px 18px rgba(0,0,0,.18)}}
</style></head><body>
<div class="capwrap"><p class="cap">{cap}</p></div>
<div class="phone"><div class="screen"><img src="file://{shot}"></div><img class="bezel" src="file://{BEZEL}"></div>
{extra}
</body></html>"""

def main():
    slides = json.load(open(os.path.join(ROOT, "appstore/design/slides.json")))
    want = set(sys.argv[1:])
    os.makedirs(OUT, exist_ok=True)
    for s in slides:
        if want and s["id"] not in want:
            continue
        open(os.path.join(OUT, s["id"] + ".html"), "w").write(page(s))
        print(s["id"])

main()
