// Renders each caption line as a transparent PNG at 2x with real typography (Inter Display, tracking, kerning).
// usage: node captions/render.cjs captions/captions.json captions/out
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');
(async () => {
  const spec = JSON.parse(fs.readFileSync(process.argv[2], 'utf8'));
  const outDir = process.argv[3];
  fs.mkdirSync(outDir, { recursive: true });
  const fontDir = '/home/user/film/fonts';
  const b64 = f => fs.readFileSync(path.join(fontDir, f)).toString('base64');
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 1000, height: 400 }, deviceScaleFactor: 2 });
  const meta = {};
  for (const [id, line] of Object.entries(spec.lines)) {
    const size = line.size || spec.size;
    const weight = line.weight || spec.weight;
    const html = `<!doctype html><html><head><style>
      @font-face { font-family: "InterD"; font-weight: 600; src: url(data:font/otf;base64,${b64('InterDisplay-SemiBold.otf')}); }
      @font-face { font-family: "InterD"; font-weight: 700; src: url(data:font/otf;base64,${b64('InterDisplay-Bold.otf')}); }
      @font-face { font-family: "InterD"; font-weight: 500; src: url(data:font/otf;base64,${b64('InterDisplay-Medium.otf')}); }
      html, body { margin: 0; background: transparent; }
      #t { display: inline-block; padding: 24px 28px; font-family: "InterD"; font-weight: ${weight}; font-size: ${size}px;
           letter-spacing: ${spec.tracking}em; line-height: 1.12; color: ${line.color || spec.ink}; white-space: nowrap;
           font-feature-settings: "kern" 1, "calt" 1, "ss03" 0; -webkit-font-smoothing: antialiased; text-rendering: geometricPrecision; }
      #t b { font-weight: inherit; color: ${spec.accent}; }
    </style></head><body><span id="t">${line.html}</span></body></html>`;
    await page.setContent(html);
    await page.evaluate(() => document.fonts.ready);
    const el = await page.$('#t');
    const box = await el.boundingBox();
    await el.screenshot({ path: path.join(outDir, id + '.png'), omitBackground: true });
    meta[id] = { w: box.width, h: box.height, pad: [28, 24], size };
  }
  fs.writeFileSync(path.join(outDir, 'meta.json'), JSON.stringify(meta, null, 1));
  await browser.close();
  console.log('rendered', Object.keys(meta).length, 'lines');
})();
