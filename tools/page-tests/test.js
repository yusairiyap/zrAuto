// What the YouTube page does with the app's own scripts in it: xvfb-run -a node tools/page-tests/test.js [part of a name]
// Every test plays real sound in Chromium on a stand-in for YouTube's player (player.html) and looks at how loud it is every 5 ms.
'use strict';
const {start, open, biggestJump} = require('./harness');
const AT_ONCE = 4;
const tests = [];
const test = (name, opts, body) => tests.push({name, opts, body});

/** The level heard when the song's clock first reached t (from the last jump back on, unless `all`). */
function levelAt(samples, t) {
  const s = samples.find((x) => x[3] && (x[1] >= t));
  return s ? s[2] : -1;
}
/** Only what was heard after the last time the clock went back to the start (the warm-up). */
function afterStart(samples) {
  let from = 0;
  for (let i = 1; i < samples.length; i++) if (samples[i][1] < samples[i - 1][1] - 0.2) from = i;
  return samples.slice(from);
}
/** The longest time without sound, ms, in samples. */
function silence(samples, level = 0.02) {
  let longest = 0, since = -1;
  for (const s of samples) {
    if (s[2] > level) since = -1;
    else if (since < 0) since = s[0];
    if (since >= 0) longest = Math.max(longest, s[0] - since);
  }
  return Math.round(longest);
}
function check(ok, what) {
  if (!ok) throw new Error(what);
}

for (const hidden of [false, true]) {
  const where = hidden ? 'behind another tab' : 'on screen';
  test(`a song starts and ends smoothly, ${where}`, {hidden, audioOnly: true}, async (h) => {
    await h.quirk({media: {len: 8.2}});
    await h.load('aaaaaaaaaaa');
    await h.playingAt(1.5);
    const begin = afterStart(await h.samples());
    check(biggestJump(begin.filter((s) => s[3] && (s[1] > 0.03))).jump < 0.45, 'the start jumps in: ' + JSON.stringify(biggestJump(begin)));
    check(levelAt(begin, 0.05) < 0.6, 'the start is at full volume: ' + levelAt(begin, 0.05));
    await h.until('window.log.some((e) => e.type === ' + h.EVENTS.JS_VIDEO_ENDED + ')', 14000);
    const end = (await h.samples()).filter((s) => s[1] > 5);
    const curve = [6.4, 7, 7.5, 8].map((t) => levelAt(end, t));
    check((curve[0] > 0.95) && (curve[1] > 0.55) && (curve[2] < 0.6) && (curve[2] > 0.08) && (curve[3] < 0.15), 'end curve ' + curve);
    check((await h.events('JS_VIDEO_ENDED')).length === 1, 'the end is said more than once');
    check((await h.js('window.autonav')) === 0, "YouTube's own next video was not held back");
  });
  test(`gapless: no fade at the end nor at the next start, ${where}`, {hidden, audioOnly: true, gapless: true}, async (h) => {
    await h.quirk({media: {len: 8.2}});
    await h.load('aaaaaaaaaaa');
    await h.playingAt(5);
    await h.until('window.log.some((e) => e.type === ' + h.EVENTS.JS_VIDEO_ENDED + ')', 14000);
    const end = (await h.samples()).filter((s) => s[3] && (s[1] > 6.4));
    check(Math.min(...end.map((s) => s[2])) > 0.95, 'the end was faded');
    await h.js('window.samples.length = 0');
    await h.load('bbbbbbbbbbb');
    await h.playingAt(1);
    const all = await h.samples();
    const on = all.filter((s) => s[3]);
    check(Math.min(...on.map((s) => s[2])) > 0.95, 'the next start was faded: ' + Math.min(...on.map((s) => s[2])));
    check(silence(all) < 400, 'silence of ' + silence(all) + ' ms between the songs');
    return 'silence between the songs ' + silence(all) + ' ms (this computer, no YouTube in between)';
  });
}

test('a video that is watched starts at once, without the silent moment', {audioOnly: false}, async (h) => {
  await h.load('aaaaaaaaaaa');
  await h.playingAt(1);
  check(!(await h.events()).some((e) => String(e.data).includes('warm-up:')), 'warmed up');
  const s = await h.samples();
  for (let i = 1; i < s.length; i++) check(s[i][1] >= s[i - 1][1] - 0.05, 'the picture jumped back');
});

test('gapless leaves a video that is watched as it was', {audioOnly: false, gapless: true}, async (h) => {
  await h.quirk({media: {len: 8.2}});
  await h.load('aaaaaaaaaaa');
  await h.playingAt(1);
  await h.until('window.log.some((e) => e.type === ' + h.EVENTS.JS_VIDEO_ENDED + ')', 14000);
  check(levelAt(await h.samples(), 8) < 0.15, 'the end was not faded');
});

// Songs 6 dB over YouTube's reference, at it, and 4 dB under it: what a file on the phone gets, Loudness.java gives by the same rule.
const LOUDNESS = {aaaaaaaaaaa: 6, bbbbbbbbbbb: 0, ccccccccccc: -4};
for (const unleveled of [false, true]) {
  test('same volume: a loud song is turned down once, ' + (unleveled ? 'by the app if YouTube did not' : 'by YouTube'),
    {audioOnly: true, normalize: true}, async (h) => {
      await h.quirk({loudness: LOUDNESS, unleveled});
      await h.load('aaaaaaaaaaa');
      await h.until(`document.querySelector('video').currentTime > 1.5`);
      await h.sleep(300);
      const vol = () => h.js(`document.querySelector('video').volume`);
      check(Math.abs(await vol() - 0.501) < 0.01, 'the loud song plays at ' + await vol());
      check(biggestJump(afterStart(await h.samples()).filter((s) => s[3] && (s[1] > 0.6))).jump < 0.1, 'it jumps');
      await h.quirk({unleveled: false});
      await h.load('bbbbbbbbbbb');
      await h.playingAt(1.5);
      check(await vol() > 0.99, 'the next plays at ' + await vol());
    });
}
test('same volume: what comes out with effects on, loud and quiet songs', {audioOnly: true, normalize: true}, async (h) => {
  // The effects' last node also feeds a meter.
  await h.js(`(() => {
    const connect = AudioNode.prototype.connect;
    AudioNode.prototype.connect = function(to, ...a) {
      if (to === this.context.destination) {
        const m = window.meter = this.context.createAnalyser();
        m.fftSize = 8192;
        connect.call(this, m);
      }
      return connect.call(this, to, ...a);
    };
    window.rms = () => {
      const d = new Float32Array(8192);
      window.meter.getFloatTimeDomainData(d);
      return Math.sqrt(d.reduce((s, x) => s + x * x, 0) / d.length);
    };
  })()`);
  await h.js(`FermataEqualizer.configure({bassEnabled: true, bassGain: 0.01})`);
  await h.quirk({loudness: LOUDNESS});
  const out = {};
  for (const id of ['bbbbbbbbbbb', 'aaaaaaaaaaa', 'ccccccccccc']) {
    await h.load(id);
    await h.until(`document.querySelector('video').currentTime > 2.5`);
    out[id] = await h.js('window.rms()');
  }
  const db = (id) => 20 * Math.log10(out[id] / out.bbbbbbbbbbb);
  check(out.bbbbbbbbbbb > 0.1, 'nothing heard: ' + JSON.stringify(out));
  check(Math.abs(db('aaaaaaaaaaa') + 6) < 0.5, 'the loud song is changed by ' + db('aaaaaaaaaaa'));
  check(Math.abs(db('ccccccccccc') - 4) < 0.5, 'the quiet song is changed by ' + db('ccccccccccc'));
  await h.js('FermataFade.configure({normalize: false})');
  await h.sleep(600);
  out.ccccccccccc = await h.js('window.rms()');
  check(Math.abs(db('ccccccccccc')) < 0.5, 'switched off, it is still changed by ' + db('ccccccccccc'));
});

test('pause, play and skip fade', {audioOnly: true}, async (h) => {
  await h.load('aaaaaaaaaaa');
  await h.playingAt(1);
  await h.js('window.samples.length = 0');
  await h.app('pause');
  await h.until(`document.querySelector('video').paused`, 2000);
  check(biggestJump((await h.samples()).filter((s) => s[3])).jump < 0.35, 'the pause cuts: ' + JSON.stringify(biggestJump((await h.samples()).filter((s) => s[3]))));
  await h.sleep(600);
  await h.js('window.samples.length = 0');
  await h.app('play');
  await h.playingAt(1);
  check(biggestJump((await h.samples()).filter((s) => s[3])).jump < 0.35, 'the play jumps in');
  await h.js('window.samples.length = 0');
  check(await h.js(`FermataFade.fadeOut(document.querySelector('video'), 300)`), 'nothing to fade');
  await h.sleep(310);
  await h.load('bbbbbbbbbbb');
  await h.playingAt(0.6);
  const s = await h.samples();
  check(biggestJump(s.filter((x) => x[3] && (x[1] > 1.2))).jump < 0.35, 'the skip cuts');
});

test('a pause undone while it fades', {audioOnly: true}, async (h) => {
  await h.load('aaaaaaaaaaa');
  await h.playingAt(1);
  await h.app('pause');
  await h.sleep(120);
  await h.app('play');
  await h.sleep(1200);
  check(await h.js(`!document.querySelector('video').paused && (document.querySelector('video').volume > 0.95)`), 'it did not go on at full volume');
});

test('the connection gives out for a moment mid-song', {audioOnly: true}, async (h) => {
  await h.quirk({media: {len: 60, stallAt: 20, stallMs: 7000}});
  await h.load('aaaaaaaaaaa');
  await h.playingAt(1);
  // On to shortly before the gap, once the start's own fade is over.
  await h.js(`document.querySelector('video').currentTime = 17`);
  await h.until(`(document.querySelector('video').currentTime > 17.5) && (document.querySelector('video').readyState < 3)`, 9000);
  await h.js('window.samples.length = 0');
  await h.playingAt(20.5);
  await h.sleep(500);
  const s = await h.samples();
  const on = s.filter((x) => x[3]);
  check(on[0][2] < 0.5, 'back at full volume at once: ' + on[0][2]);
  check(on[on.length - 1][2] > 0.95, 'left quiet: ' + on[on.length - 1][2]);
  check(biggestJump(on).jump < 0.4, 'jumps in ' + JSON.stringify(biggestJump(on)));
});

test('many skips in a row end on the last song, at full volume', {audioOnly: true}, async (h) => {
  for (const id of ['aaaaaaaaaaa', 'bbbbbbbbbbb', 'ccccccccccc', 'ddddddddddd', 'eeeeeeeeeee']) {
    await h.load(id);
    await h.sleep(130);
  }
  await h.playingAt(1);
  check((await h.js(`document.querySelector('#movie_player').getVideoData().video_id`)) === 'eeeeeeeeeee', 'another song');
  check((await h.events('JS_VIDEO_ENDED')).length === 0, 'an end was reported');
});

test('a song that ends on the replay screen, without saying so', {audioOnly: true}, async (h) => {
  await h.quirk({media: {len: 8}, replayScreen: true});
  await h.load('aaaaaaaaaaa');
  await h.until('window.log.some((e) => (e.type === ' + h.EVENTS.JS_VIDEO_ENDED + ') || (e.type === ' + h.EVENTS.JS_VIDEO_STUCK_AT_END + '))', 16000);
});

test('the next video is taken but left paused: a nudge plays it', {audioOnly: true}, async (h) => {
  await h.load('aaaaaaaaaaa');
  await h.playingAt(0.6);
  await h.quirk({staysPaused: true});
  await h.load('bbbbbbbbbbb');
  await h.sleep(1200);
  check(await h.js(`document.querySelector('video').paused`), 'the test page did not stay paused');
  const nudge = (id) => h.js(h.script('nudgeSwitchJs', id));
  check((await nudge('zzzzzzzzzzz')) === 'other', 'another video not told');
  check((await nudge('bbbbbbbbbbb')) === 'resumed', 'not resumed');
  await h.playingAt(0.5);
  check((await nudge('bbbbbbbbbbb')) === 'playing', 'not playing');
});

test('the next song loaded ahead leaves the one playing alone', {audioOnly: true, preload: true}, async (h) => {
  await h.load('aaaaaaaaaaa');
  await h.playingAt(1);
  await h.js('window.samples.length = 0');
  const load = (id) => h.js(h.script('preloadVideoJs', id));
  check((await load('aaaaaaaaaaa')) === 'playing', 'loads what is playing');
  check((await load('bbbbbbbbbbb')) === 'asked', 'not asked');
  await h.sleep(500);
  check(JSON.stringify(await h.calls('preloadVideoById')) === '[["preloadVideoById","bbbbbbbbbbb",0]]', 'asked otherwise');
  check(Math.min(...(await h.samples()).map((s) => s[2])) > 0.95, 'heard');
  await h.js(`document.querySelector('#movie_player').preloadVideoById = undefined`);
  check((await load('ccccccccccc')) === 'unsupported', 'breaks without it');
});

test('an ad is skipped once, not over and over', {audioOnly: true}, async (h) => {
  await h.load('aaaaaaaaaaa');
  await h.playingAt(0.6);
  await h.js(`window.seeks = 0; document.querySelector('video').addEventListener('seeking', () => window.seeks++);
    document.querySelector('#movie_player').classList.add('ad-showing')`);
  // The page is busy meanwhile.
  await h.js(`for (let i = 0; i < 50; i++) setTimeout(() => { const d = document.createElement('div'); document.querySelector('#movie_player').appendChild(d); }, i * 15)`);
  await h.sleep(900);
  check((await h.js('window.seeks')) <= 2, 'sought ' + (await h.js('window.seeks')) + ' times');
});

test('previews in the feed are stopped, the video on its own page is not', {audioOnly: true}, async (h) => {
  await h.load('aaaaaaaaaaa');
  await h.playingAt(0.8);
  const preview = (id) => h.js(`(() => { const x = document.createElement('video'); x.id = '${id}'; x.src = document.querySelector('video').src;
    document.querySelector('#feed').appendChild(x); x.play().catch(() => {}); })()`);
  await preview('beside');
  await h.sleep(500);
  check(await h.js(`!document.querySelector('#movie_player video').paused`), 'the video was stopped');
  await h.js(`history.pushState(null, '', '/')`);
  await preview('preview');
  await h.sleep(500);
  check(await h.js(`document.querySelector('#preview').paused`), 'the preview plays');
});

test('a busy page costs little', {audioOnly: true}, async (h) => {
  await h.load('aaaaaaaaaaa');
  await h.playingAt(0.8);
  // A long feed being filled in, as YouTube's is while scrolling.
  const ms = await h.js(`new Promise((done) => {
    const feed = document.querySelector('#feed');
    for (let i = 0; i < 3000; i++) { const d = document.createElement('div'); d.innerHTML = '<a href="/watch?v=x"><span></span></a>'; feed.appendChild(d); }
    let spent = 0, n = 0;
    const f = () => {
      const t = performance.now();
      const d = document.createElement('div'); d.innerHTML = '<a><img></a>'; feed.appendChild(d);
      // The observers run right after this task's own work.
      queueMicrotask(() => { spent += performance.now() - t; if (++n < 200) setTimeout(f, 5); else done(spent); });
    };
    f();
  })`);
  check(ms < 60, '200 changes took ' + Math.round(ms) + ' ms');
  return '200 page changes cost ' + Math.round(ms) + ' ms';
});

test("YouTube's glow behind the video is taken away, whatever it is called", {audioOnly: true}, async (h) => {
  const {run} = require('./scripts');
  await h.js(`(() => {
    const add = (html) => { const d = document.createElement('div'); d.innerHTML = html; document.body.appendChild(d); return d; };
    const v = document.querySelector('video');
    v.style.cssText = 'display:block;width:200px;height:200px';
    const r = v.getBoundingClientRect();
    add('<div class="ytmCinematicHost" id="named"><canvas></canvas></div>');
    add('<div class="cinematic-page" id="page"><a href="#">a</a></div>');
    const place = (id, k, m) => { const c = add('<canvas id="' + id + '"></canvas>').firstChild;
      c.style.cssText = 'position:absolute;width:' + 200 * k + 'px;height:' + 200 * m + 'px;left:' + (r.left + scrollX - 100 * (k - 1)) + 'px;top:' + (r.top + scrollY - 100 * (m - 1)) + 'px'; };
    place('glow', 1.5, 2.5);
    place('small', 0.5, 0.5);
  })()`);
  for (const s of [].concat(run('hideAmbientLight', []))) await h.js(s);
  await h.sleep(200);
  const shown = async (id) => h.js(`getComputedStyle(document.getElementById('${id}')).display !== 'none'`);
  check(!(await shown('named')), 'the named one shows');
  check(!(await shown('glow')), 'the unnamed one shows');
  check(await shown('small'), 'a small canvas was hidden');
  check(await shown('page'), 'a part of the page with links was hidden');
});

test('beside a square video is black, not the page scrolling past under it', {audioOnly: true}, async (h) => {
  const {run} = require('./scripts');
  await h.js(`(() => {
    history.replaceState(null, '', '/watch?v=abcdefghijk');
    const v = document.querySelector('video');
    const pane = document.createElement('div'), inner = document.createElement('div'), page = document.createElement('div');
    page.id = 'thePage'; pane.id = 'pane'; inner.id = 'inner';
    page.style.cssText = 'width:400px;height:2000px';
    pane.style.cssText = 'position:sticky;top:0;width:400px;height:225px';
    inner.style.cssText = 'width:400px;height:225px';
    v.style.cssText = 'display:block;margin:0 auto;width:225px;height:225px';
    v.parentElement.insertBefore(page, v); page.appendChild(pane); pane.appendChild(inner); inner.appendChild(v);
  })()`);
  for (const s of [].concat(run('hideAmbientLight', []))) await h.js(s);
  await h.sleep(200);
  const bg = async (id) => h.js(`getComputedStyle(document.getElementById('${id}')).backgroundColor`);
  check((await bg('pane')) === 'rgb(0, 0, 0)', 'pane is ' + await bg('pane'));
  check((await bg('inner')) === 'rgb(0, 0, 0)', 'inner is ' + await bg('inner'));
  check((await bg('thePage')) !== 'rgb(0, 0, 0)', 'the page itself was painted');
});

(async () => {
  const only = process.argv[2];
  const list = tests.filter((t) => !only || t.name.includes(only));
  const env = await start();
  let failed = 0;
  const next = async () => {
    for (let t; (t = list.shift());) {
      let h, note, err;
      // Once more before it counts: a busy computer can hold the page up.
      for (let i = 0; i < 2; i++) {
        err = null;
        try {
          h = await open(env, t.opts);
          note = await t.body(h);
          if (h.page.errors.length) throw new Error('page error ' + h.page.errors[0]);
        } catch (e) {
          err = e;
        }
        if (h) await h.close().catch(() => {});
        if (!err) break;
      }
      if (err) failed++;
      console.log((err ? 'FAILED  ' : 'ok      ') + t.name + (err ? '\n        ' + String(err.message).split('\n')[0] : note ? '\n        ' + note : ''));
    }
  };
  try {
    await Promise.all(Array.from({length: AT_ONCE}, next));
  } finally {
    await env.stop();
  }
  console.log(failed ? failed + ' failed' : 'all passed');
  process.exit(failed ? 1 : 0);
})();
