// The scripts the app injects into YouTube's page, taken from the app's own sources, so the tests run what ships.
// YoutubeWebView builds most of them as Java string expressions: the methods asked for are turned into JavaScript
// (the two languages agree on literals, + and ?:) and run with stand-ins for loadUrl() / evaluateJavascript().
'use strict';
const fs = require('fs');
const path = require('path');
const ROOT = path.join(__dirname, '../..');
const YT = path.join(ROOT, 'modules/web/src/main/java/me/aap/fermata/addon/web/yt');
const read = (f) => fs.readFileSync(f, 'utf8');

const webView = read(path.join(YT, 'YoutubeWebView.java'));
const jsInterface = read(path.join(YT, 'YoutubeJsInterface.java'));
const baseInterface = read(path.join(YT, '../FermataJsInterface.java'));
const raw = (n) => read(path.join(ROOT, 'modules/web/src/main/res/raw', n));

/** JS_VIDEO_PLAYING etc. with their numbers, from the Java constants. */
const EVENTS = {JS_LAST: +/JS_LAST = (\d+)/.exec(baseInterface)[1], JS_ERR: +/JS_ERR = (\d+)/.exec(baseInterface)[1]};
for (const m of jsInterface.matchAll(/int (JS_\w+) = JS_LAST \+ (\d+)/g)) EVENTS[m[1]] = EVENTS.JS_LAST + +m[2];
const NAMES = Object.fromEntries(Object.entries(EVENTS).map(([k, v]) => [v, k]));

/** Splits Java into code and literal/comment pieces, so code can be rewritten without touching strings. */
function pieces(src) {
  const out = [];
  let i = 0, code = '';
  const flush = () => { if (code) out.push({code}); code = ''; };
  while (i < src.length) {
    if (src.startsWith('//', i)) { i = src.indexOf('\n', i); if (i < 0) break; continue; }
    if (src.startsWith('/*', i)) { i = src.indexOf('*/', i) + 2; continue; }
    if (src.startsWith('"""', i)) {
      let e = i + 3;
      while (!src.startsWith('"""', e)) e += (src[e] === '\\') ? 2 : 1;
      flush();
      out.push({text: block(src.slice(i + 3, e))});
      i = e + 3;
    } else if ((src[i] === '"') || (src[i] === "'")) {
      let e = i + 1;
      while (src[e] !== src[i]) e += (src[e] === '\\') ? 2 : 1;
      flush();
      out.push({text: unescape_(src.slice(i + 1, e))});
      i = e + 1;
    } else code += src[i++];
  }
  flush();
  return out;
}

const ESC = {n: '\n', t: '\t', r: '\r', s: ' ', '"': '"', "'": "'", '\\': '\\', '\n': ''};
const unescape_ = (s) => s.replace(/\\(.|\n)/g, (m, c) => (c in ESC) ? ESC[c] : m);

/** A Java text block: common indentation off (the closing delimiter's line counts), then the escapes. */
function block(s) {
  const lines = s.slice(s.indexOf('\n') + 1).split('\n');
  const last = lines.length - 1;
  const ind = Math.min(...lines.filter((l, i) => l.trim() || (i === last)).map((l) => /^\s*/.exec(l)[0].length));
  return unescape_(lines.map((l, i) => (i === last) ? l.slice(ind) : l.slice(ind).trimEnd()).join('\n'));
}

function format(f, args) {
  let n = 0;
  return f.replace(/%(?:(\d+)\$)?([sdb%])/g, (m, i, c) => (c === '%') ? '%' : String(args[i ? i - 1 : n++]));
}

/** The body of a method, its Java turned into JavaScript. */
function method(name, count) {
  const argsOf = (m) => /\(([^)]*)\)/.exec(m[0])[1].split(',').map((a) => a.trim().split(/\s+/).pop()).filter(Boolean);
  const m = [...webView.matchAll(new RegExp('\\n\\t(?:[\\w@<>]+ )*' + name + '\\([^;{]*\\{', 'g'))]
    .find((x) => argsOf(x).length === count);
  if (!m) throw new Error('No method ' + name + ' with ' + count + ' parameters in YoutubeWebView.java');
  const end = webView.indexOf('\n\t}\n', m.index);
  const args = argsOf(m);
  const body = pieces(webView.slice(m.index + m[0].length, end)).map((p) => (p.text !== undefined) ? JSON.stringify(p.text) :
    p.code.replace(/\b(?:final )?(?:String|boolean|int|long|float|double)(?= \w+ =)/g, 'let').replace(/->/g, '=>')
      .replace(/\bYoutubeJsInterface\./g, '')).join('');
  return {args, body};
}

/** Runs a YoutubeWebView method and returns the scripts it hands to the page (or the string it returns). */
function run(name, args = [], opts = {}) {
  const out = [];
  const consts = {};
  for (const m of webView.matchAll(/static final (?:int|String) (\w+) =\s*([^;]+(?:;\\n"[^;]*)*);/g)) consts[m[1]] = m[2];
  const env = {
    ...EVENTS, JS_EVENT: 'window.Fermata.event', BuildConfig: {D: false},
    JS_FIND_VIDEO: "var v = document.querySelector('video');\n",
    NAVIGATION_FALLBACK_MS: +consts.NAVIGATION_FALLBACK_MS, NAVIGATION_RECHECK_MS: +consts.NAVIGATION_RECHECK_MS,
    NAVIGATION_STARTED_WAIT_MS: +consts.NAVIGATION_STARTED_WAIT_MS,
    getAddon: () => ({getScale: () => ({prefName: () => 'contain'}), skipAd: () => opts.skipAd !== false,
      fullscreenTap: () => true, preloadNext: () => !!opts.preload}),
    fullScreenNeedsTap: false,
    loadUrl: (u) => out.push(u.replace(/^javascript:/, '')),
    evaluateJavascript: (s) => out.push(s),
  };
  for (const m of ['CLEAR_HIGHEST_VIDEO_QUALITY_JS', 'USER_QUALITY_JS']) {
    const at = webView.indexOf('String ' + m);
    let expr = pieces(webView.slice(webView.indexOf('=', at) + 1, webView.indexOf('"}\\n";', at) + 6))
      .map((p) => (p.text !== undefined) ? JSON.stringify(p.text) : p.code).join('');
    env[m] = Function('return ' + expr.trim().replace(/;$/, ''))();
  }
  for (const h of ['traceMediaJs', 'interceptEndedJs', 'interceptNativeSkipButtonsJs', 'interceptLinkClicksJs',
    'interceptUserNavigationJs', 'hideFullscreenControlsJs']) env[h] = () => (h === name) ? '' : run(h, [], opts);
  if (name !== 'calmJs') env.calmJs = (fn) => run('calmJs', [fn], opts);
  const m = method(name, args.length);
  const names = Object.keys(env).filter((k) => !m.args.includes(k));
  const f = Function(...names, ...m.args, m.body);
  // Java's String methods these expressions use.
  String.prototype.formatted = function(...a) { return format(this, a); };
  String.prototype.equals = function(o) { return String(this) === o; };
  const all = String.prototype.replaceAll;
  String.prototype.replaceAll = function(a, b) { return all.call(this, (typeof a === 'string') ? new RegExp(a, 'g') : a, b); };
  let r;
  try {
    r = f(...names.map((k) => env[k]), ...args);
  } finally {
    String.prototype.replaceAll = all;
  }
  return (r !== undefined) ? r : out.join('\n;\n');
}

/** Everything pageLoaded() injects that has to do with playback, in its order. */
function pageScripts(opts = {}) {
  const fadeCfg = `window.FermataFade.configure(${JSON.stringify({endingEvent: EVENTS.JS_VIDEO_ENDING,
    warmup: opts.warmup !== false, audioOnly: !!opts.audioOnly, gapless: !!opts.gapless, normalize: !!opts.normalize})});`;
  return [raw('youtube_fade.js') + '\n' + fadeCfg, run('attachListeners', [], opts), raw('youtube_equalizer.js'),
    run('hideAppPromoBanners', [], opts), run('attachAdObserver', [], opts), run('disableAutoplay', [], opts),
    run('disableVideoPreviews', [], opts)];
}

module.exports = {EVENTS, NAMES, run, raw, pageScripts};

if (require.main === module) {
  // node scripts.js [method]: prints what a method injects.
  console.log(process.argv[2] ? run(process.argv[2], process.argv.slice(3)) : pageScripts().map((s) => s.length));
}
