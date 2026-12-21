(function() {
  if (window.FermataFill) return;

  // Stretches YouTube's player over a part of the page (all of it: the app's own fullscreen; the top or the left of it: the
  // native YouTube screens' picture) without the browser's Fullscreen API, which a WebView may refuse when the app asks and
  // not the user's finger. Only styles: the player and its video element stay where they are in the page, nothing is
  // reloaded. Everything else on the page is hidden meanwhile, and comes back as it was with off().
  const ATTR = 'data-fermata-fill';
  const ON = 'data-fermata-fill-on';
  const CHECK_MS = 500;
  // How many checks in a row the page may be away from a video before that is reported (a navigation takes a moment).
  const GONE_CHECKS = 8;
  let box = null;
  let player = null;
  let marked = [];
  let timer = 0;
  let gone = 0;

  function style() {
    if (document.getElementById('__fermataFillCss')) return;
    const on = 'html[' + ON + '] ';
    const st = document.createElement('style');
    st.id = '__fermataFillCss';
    st.textContent =
      on + 'body { visibility: hidden !important; background: #000 !important; }' +
      // Any of these on an element around the player would make "fixed" mean "within that element", or clip it.
      on + '[' + ATTR + '] { transform: none !important; translate: none !important; scale: none !important;' +
      ' filter: none !important; backdrop-filter: none !important; perspective: none !important; contain: none !important;' +
      ' content-visibility: visible !important; container-type: normal !important; will-change: auto !important;' +
      ' clip-path: none !important; mask: none !important; opacity: 1 !important; animation: none !important;' +
      ' transition: none !important; z-index: 2147483000 !important; }' +
      on + '[' + ATTR + '="player"] { visibility: visible !important; position: fixed !important;' +
      ' left: var(--fermata-l) !important; top: var(--fermata-t) !important; right: auto !important; bottom: auto !important;' +
      ' width: var(--fermata-w) !important; height: var(--fermata-h) !important; min-width: 0 !important;' +
      ' min-height: 0 !important; max-width: none !important; max-height: none !important; margin: 0 !important;' +
      ' padding: 0 !important; border-radius: 0 !important; overflow: hidden !important; background: #000 !important;' +
      ' z-index: 2147483647 !important; }' +
      on + '[' + ATTR + '="player"] .html5-video-container { position: absolute !important; left: 0 !important;' +
      ' top: 0 !important; width: 100% !important; height: 100% !important; }' +
      on + '[' + ATTR + '="player"] video { left: 0 !important; top: 0 !important; width: 100% !important;' +
      ' height: 100% !important; max-width: none !important; max-height: none !important; margin: 0 !important;' +
      ' transform: none !important; }';
    (document.head || document.documentElement).appendChild(st);
  }

  function find() {
    const p = document.querySelector('#movie_player');
    if (p && p.querySelector('video')) return p;
    const v = document.querySelector('video');
    return v ? (v.closest('.html5-video-player') || v.parentElement) : null;
  }

  function unmark() {
    marked.forEach(function(e) { e.removeAttribute(ATTR); });
    marked = [];
    player = null;
  }

  function mark(p) {
    unmark();
    player = p;
    p.setAttribute(ATTR, 'player');
    marked.push(p);
    for (let e = p.parentElement; e && (e !== document.documentElement); e = e.parentElement) {
      e.setAttribute(ATTR, 'up');
      marked.push(e);
    }
  }

  // YouTube rebuilds or moves its player when it goes from one video to the next.
  function isMarked() {
    if (!player || !player.isConnected || !player.querySelector('video')) return false;
    let n = 0;
    for (let e = player; e && (e !== document.documentElement); e = e.parentElement, n++) {
      if (e !== marked[n] || !e.hasAttribute(ATTR)) return false;
    }
    return n === marked.length;
  }

  function relayout() {
    // The player sizes its captions and picks its quality by its own size, looked at when the window is resized.
    requestAnimationFrame(function() { window.dispatchEvent(new Event('resize')); });
  }

  function apply() {
    // Run at a document's very start, it has no element yet.
    if (!document.documentElement) { setTimeout(function() { if (box) apply(); }, 0); return false; }
    style();
    const s = document.documentElement.style;
    s.setProperty('--fermata-l', (box[0] * 100) + 'vw');
    s.setProperty('--fermata-t', (box[1] * 100) + 'vh');
    s.setProperty('--fermata-w', (box[2] * 100) + 'vw');
    s.setProperty('--fermata-h', (box[3] * 100) + 'vh');
    document.documentElement.setAttribute(ON, '');
    if (isMarked()) return true;
    const p = find();
    if (!p) return false;
    mark(p);
    relayout();
    return true;
  }

  function hasVideo() {
    return /^\/(watch|shorts|live|embed)/.test(location.pathname);
  }

  function check() {
    if (!box) return;
    apply();
    if (hasVideo()) { gone = 0; return; }
    if (++gone === GONE_CHECKS) window.FermataFill.lost();
  }

  window.FermataFill = {
    // Set by the app: the page has had no video for a while.
    lost: function() {},
    // l, t, w, h: the player's place, as fractions of the page's window.
    on: function(l, t, w, h) {
      const b = [l, t, w, h];
      const same = !!box && (box.join() === b.join());
      box = b;
      gone = 0;
      const found = apply();
      if (!same) relayout();
      if (!timer) timer = setInterval(check, CHECK_MS);
      return found;
    },
    off: function() {
      if (!box) return;
      box = null;
      clearInterval(timer);
      timer = 0;
      unmark();
      document.documentElement.removeAttribute(ON);
      relayout();
    }
  };
})();
