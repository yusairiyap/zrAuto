// Draws docs/banner.html as docs/banner.webp (a PNG of it is ten times the size), and tools/pictures/tv.html as Android TV's banner.
const { chromium } = require('playwright');
const docs = require('path').resolve(__dirname, '../../docs');
(async () => {
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 1600, height: 1000 }, deviceScaleFactor: 2 });
  await p.goto(`file://${docs}/banner.html`, { waitUntil: 'networkidle' });
  const png = await p.screenshot({ omitBackground: true });
  const webp = await p.evaluate(async src => {
    const i = new Image();
    i.src = src;
    await i.decode();
    const c = document.createElement('canvas');
    c.width = i.width;
    c.height = i.height;
    c.getContext('2d').drawImage(i, 0, 0);
    return c.toDataURL('image/webp', .88);
  }, 'data:image/png;base64,' + png.toString('base64'));
  require('fs').writeFileSync(`${docs}/banner.webp`, Buffer.from(webp.split(',')[1], 'base64'));
  await p.setViewportSize({ width: 480, height: 270 });
  await p.goto(`file://${__dirname}/tv.html`, { waitUntil: 'networkidle' });
  await p.screenshot({ path: `${docs}/../fermata/src/main/res/drawable-nodpi/banner.png` });
  await b.close();
})();
