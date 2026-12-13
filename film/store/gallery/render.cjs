// Draws build/html/<id>.html at 1320 x 2868 to build/png/<id>.png and prints each caption's width.
const { chromium } = require('playwright');
const fs = require('fs'), path = require('path');
(async () => {
  const ids = process.argv.slice(2);
  const b = await chromium.launch({ args: ['--allow-file-access-from-files', '--force-color-profile=srgb'] });
  const p = await b.newPage({ viewport: { width: 1320, height: 2868 }, deviceScaleFactor: 1 });
  fs.mkdirSync(path.join(__dirname, 'build/png'), { recursive: true });
  for (const id of ids) {
    await p.goto('file://' + path.join(__dirname, 'build/html', id + '.html'));
    await p.evaluate(() => document.fonts.ready);
    await p.waitForTimeout(150);
    const w = await p.evaluate(() => Math.round(document.getElementById('cap').getBoundingClientRect().width));
    await p.screenshot({ path: path.join(__dirname, 'build/png', id + '.png') });
    console.log(id, 'caption width', w);
  }
  await b.close();
})();
