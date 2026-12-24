// Starts Chromium with the mock YouTube page (player.html) and the app's real page scripts in it.
'use strict';
const fs = require('fs');
const http = require('http');
const os = require('os');
const path = require('path');
const {chromium} = require('playwright');
const {EVENTS, NAMES, run, pageScripts} = require('./scripts');

/** A tone as a WAV file, `sec` long. */
const RATE = 8000;
const wavs = new Map();
function wav(sec) {
  if (wavs.has(sec)) return wavs.get(sec);
  const n = Math.round(RATE * sec), b = Buffer.alloc(44 + n * 2);
  b.write('RIFF', 0); b.writeUInt32LE(36 + n * 2, 4); b.write('WAVEfmt ', 8); b.writeUInt32LE(16, 16);
  b.writeUInt16LE(1, 20); b.writeUInt16LE(1, 22); b.writeUInt32LE(RATE, 24); b.writeUInt32LE(RATE * 2, 28);
  b.writeUInt16LE(2, 32); b.writeUInt16LE(16, 34); b.write('data', 36); b.writeUInt32LE(n * 2, 40);
  for (let i = 0; i < n; i++) b.writeInt16LE(Math.round(9000 * Math.sin(i * 2 * Math.PI * 440 / RATE)), 44 + i * 2);
  wavs.set(sec, b);
  return b;
}

/** Serves <id>.wav?len=seconds&stallAt=seconds&stallMs=ms: the stall is a connection that gives out for a while. */
function mediaServer() {
  return new Promise((ok) => {
    const s = http.createServer((q, r) => {
      const u = new URL(q.url, 'http://localhost');
      const b = wav(+(u.searchParams.get('len') || 12));
      const from = +(/bytes=(\d+)/.exec(q.headers.range || '') || [0, 0])[1];
      r.writeHead(q.headers.range ? 206 : 200, {'Content-Type': 'audio/wav', 'Accept-Ranges': 'bytes', 'Cache-Control': 'no-store',
        'Access-Control-Allow-Origin': '*', 'Content-Length': b.length - from, 'Content-Range': `bytes ${from}-${b.length - 1}/${b.length}`});
      const stall = +u.searchParams.get('stallAt') * RATE * 2 + 44;
      if (u.searchParams.has('stallAt') && (from < stall)) {
        r.write(b.subarray(from, stall));
        const t = setTimeout(() => r.end(b.subarray(stall)), +u.searchParams.get('stallMs'));
        q.on('close', () => clearTimeout(t));
      } else r.end(b.subarray(from));
    });
    s.listen(0, '127.0.0.1', () => ok(s));
  });
}

async function start() {
  const server = await mediaServer();
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'zr-page-'));
  // Real background throttling, as in a WebView: Playwright turns it off by default.
  const ctx = await chromium.launchPersistentContext(dir, {headless: false, viewport: null,
    args: ['--autoplay-policy=no-user-gesture-required', '--no-sandbox', '--proxy-server=direct://', '--window-size=500,800'],
    ignoreDefaultArgs: ['--disable-background-timer-throttling', '--disable-backgrounding-occluded-windows',
      '--disable-renderer-backgrounding', '--mute-audio']});
  // The https page may load the tones from this machine without asking.
  await ctx.grantPermissions(['local-network-access'], {origin: 'https://m.youtube.com'});
  const html = fs.readFileSync(path.join(__dirname, 'player.html'), 'utf8')
    .replace('__MEDIA__', `http://127.0.0.1:${server.address().port}`);
  await ctx.route('https://m.youtube.com/**', (r) => r.fulfill({contentType: 'text/html', body: html}));
  return {ctx, async stop() {
    await ctx.close();
    server.closeAllConnections();
    server.close();
    fs.rmSync(dir, {recursive: true, force: true});
  }};
}

/** One page with everything pageLoaded() injects; opts.hidden: behind another tab, like the page behind Home or Music. */
async function open(env, opts = {}) {
  const page = await env.ctx.newPage();
  page.errors = [];
  page.on('pageerror', (e) => page.errors.push(String(e)));
  await page.goto('https://m.youtube.com' + (opts.path || '/watch?v=none'));
  // As WebView runs them: global code, whatever it starts with.
  const js = (s) => page.evaluate((code) => (0, eval)(code), s);
  for (const s of pageScripts(opts)) await js(s);
  await js(run('applyQualityPolicy', [opts.audioOnly ? 'lowest' : 'large', false]));
  if (opts.hidden) {
    // A window of its own keeps the tests apart: its first tab is this page, its second covers it.
    // Desktop Chromium does not load media in a tab that was never seen playing (WebView does): a moment of it first.
    await js(run('navigateToVideoJs', ['first', true, true]));
    await page.waitForFunction(`document.querySelector('video').currentTime > 0.05`, null, {polling: 20, timeout: 5000});
    const cover = await env.ctx.newPage();
    // Playwright makes every page believe it has the focus, which also keeps it visible; only its own session can undo that.
    await page._connection.toImpl(page).delegate._mainFrameSession._client
      .send('Emulation.setFocusEmulationEnabled', {enabled: false});
    await cover.bringToFront();
    page.cover = cover;
    await page.waitForFunction('__fermataPageHidden()', null, {polling: 50, timeout: 5000});
    await js('window.log.length = 0; window.calls.length = 0; window.samples.length = 0');
  }
  const h = {
    page, js, EVENTS,
    script: (name, ...args) => run(name, args, opts),
    sleep: (ms) => page.waitForTimeout(ms),
    quirk: (q) => js(`Object.assign(window.quirks, ${JSON.stringify(q)})`),
    /** The app's queue switch: YoutubeWebView#loadVideo. */
    load: (id) => js(run('navigateToVideoJs', [id, true, true])),
    app: (name, ...args) => js(run(name, args, opts)),
    events: async (n) => (await js('window.log')).filter((e) => !n || (e.type === EVENTS[n])).map((e) => ({...e, name: NAMES[e.type]})),
    calls: (n) => js(`window.calls.filter((c) => c[0] === '${n}')`),
    samples: () => js('window.samples'),
    time: () => js(`document.querySelector('video').currentTime`),
    until: (expr, timeout = 15000) => page.waitForFunction(expr, null, {polling: 50, timeout}),
    playingAt: (t) => page.waitForFunction(`(() => { const v = document.querySelector('video'); return !v.paused && !v.seeking && (v.currentTime >= ${t}) && (v.volume > 0.9); })()`, null, {polling: 20, timeout: 9000}),
    async close() {
      if (page.cover) await page.cover.close();
      await page.close();
    },
  };
  return h;
}

/** The biggest change of what is heard within `ms`, while it plays: a cut, or a jump in, that no fade covers. */
function biggestJump(samples, ms = 40) {
  let max = 0, at = 0, j = 0;
  for (let i = 0; i < samples.length; i++) {
    while (samples[i][0] - samples[j][0] > ms) j++;
    const d = Math.abs(samples[i][2] - samples[j][2]);
    if (d > max) { max = d; at = samples[i][1]; }
  }
  return {jump: +max.toFixed(2), at: +at.toFixed(2)};
}

module.exports = {start, open, biggestJump};
