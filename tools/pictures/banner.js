// Draws docs/banner.html as docs/banner.png.
const { chromium } = require('playwright');
const docs = require('path').resolve(__dirname, '../../docs');
(async () => {
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 1600, height: 960 }, deviceScaleFactor: 2 });
  await p.goto(`file://${docs}/banner.html`, { waitUntil: 'networkidle' });
  await p.screenshot({ path: `${docs}/banner.png`, omitBackground: true });
  await b.close();
})();
