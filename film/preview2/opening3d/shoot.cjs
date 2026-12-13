// node shoot.cjs <outDir> <frame> [frame...]   or   RANGE=a-b node shoot.cjs <outDir>     env: N (samples), PORT, NOCAP=1
const { chromium } = require('playwright'); const fs = require('fs');
(async () => {
  const out = process.argv[2] || 'out'; fs.mkdirSync(out, { recursive: true });
  const b = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist', '--force-color-profile=srgb'] });
  const p = await b.newPage({ viewport: { width: 886, height: 1920 }, deviceScaleFactor: 1 });   // the canvas keeps its own size (w, h in QS)
  p.on('console', m => { if (m.type() === 'error' || process.env.LOG) console.log('[page]', m.text()); });
  p.on('pageerror', e => console.log('[pageerror]', e.message));
  await p.goto(`http://localhost:${process.env.PORT || 8770}/index.html?opt=${process.env.OPT || 'A'}${process.env.QS ? '&' + process.env.QS : ''}`);
  await p.waitForFunction('window.ready===true || window.bootError', null, { timeout: 180000 });
  const err = await p.evaluate('window.bootError'); if (err) { console.log('BOOT ERROR', err); await b.close(); process.exit(1); }
  let list = []; if (process.env.RANGE) { const [a, z] = process.env.RANGE.split('-').map(Number); const st = +(process.env.STEP || 1); for (let i = a; i < z; i += st) list.push(i); } else list = process.argv.slice(3).map(Number);
  const opt = {}; if (process.env.N) opt.N = +process.env.N; if (process.env.NOCAP) opt.noCaption = true;
  if (process.env.INFO) console.log(JSON.stringify(await p.evaluate('window.info')));
  for (const i of list) {
    if (process.env.SKIP && fs.existsSync(`${out}/f${String(i).padStart(4, '0')}.png`)) continue;
    const r = await p.evaluate(([i, opt]) => window.renderFrame(i, opt), [i, opt]);
    const url = await p.evaluate('window.png()'); fs.writeFileSync(`${out}/f${String(i).padStart(4, '0')}.png`, Buffer.from(url.split(',')[1], 'base64'));
    if (process.env.WHERE) console.log(i, JSON.stringify(await p.evaluate(i => window.where(i), i)));
    console.log('frame', i, 'N', r.N, (r.ms / 1000).toFixed(1) + 's');
  }
  await b.close();
})();
