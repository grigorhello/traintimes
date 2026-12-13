// node proj.cjs <out.json> <first frame> <last frame> [sub-steps]   the screen's four corners in output px at each (sub-)frame time
const { chromium } = require('playwright'); const fs = require('fs');
(async () => {
  const [out, a, z, J] = [process.argv[2], +process.argv[3], +process.argv[4], +(process.argv[5] || 8)];
  const b = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'] });
  const p = await b.newPage({ viewport: { width: 886, height: 1920 }, deviceScaleFactor: 1 });
  p.on('pageerror', e => console.log('[pageerror]', e.message));
  await p.goto(`http://localhost:${process.env.PORT || 8771}/index.html?opt=A`);
  await p.waitForFunction('window.ready===true || window.bootError', null, { timeout: 180000 });
  const hw = 6.6, hl = 2622 * (13.2 / 1206) / 2, pts = [[-hw, 0, -hl], [hw, 0, -hl], [-hw, 0, hl], [hw, 0, hl]];
  const res = { J, frames: {} };
  for (let i = a; i <= z; i++) {
    const subs = []; for (let j = 0; j < J; j++) subs.push(await p.evaluate(([t, pts]) => window.proj(t, pts), [i + ((j + 0.5) / J - 0.5) * 0.5, pts]));
    res.frames[i] = { mid: await p.evaluate(([t, pts]) => window.proj(t, pts), [i, pts]), subs };
  }
  res.final = await p.evaluate(([t, pts]) => window.proj(t, pts), [140, pts]);
  fs.writeFileSync(out, JSON.stringify(res)); console.log('final corners', JSON.stringify(res.final));
  await b.close();
})();
