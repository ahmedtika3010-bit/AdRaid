// AdRaid anti-wall (page world, every site): makes the page believe ads loaded
// and kills "please disable your ad blocker" messages.
(() => {
  if (window.__adraidWall) return;
  Object.defineProperty(window, '__adraidWall', { value: true });

  const WALL = /ad\s?-?block|ad\s?blocker|ads?\s+blocker|block(ing)?\s+ads|disable\s+(your\s+)?ad|turn\s+off\s+(your\s+)?ad|whitelist\s+(this|our|us)|allow\s+ads|مانع\s*(ال)?[اإأ]علان|حاجب\s*(ال)?[اإأ]علان|مانع\s*الاعلانات|أداة\s*حظر\s*الإعلانات|حظر\s*(ال)?[اإأ]علان|منع\s*(ال)?[اإأ]علان/i;
  const stat = (key) => { try { document.dispatchEvent(new CustomEvent('adraid-stat', { detail: key })); } catch {} };
  const textOf = (v) => {
    if (v == null) return '';
    if (typeof v === 'string') return v;
    if (v instanceof Node) return v.textContent || '';
    if (typeof v === 'object') return ['title', 'text', 'html', 'footer', 'titleText', 'content', 'message'].map((k) => textOf(v[k])).join(' ');
    return '';
  };

  // ---- 1. "Ads are running" stubs for common detectors ----
  const noop = () => {};
  const define = (name, value) => {
    try { if (!(name in window)) Object.defineProperty(window, name, { value, writable: true, configurable: true }); } catch {}
  };
  define('canRunAds', true);
  define('canShowAds', true);
  define('isAdBlockActive', false);
  define('adblock', false);
  define('adBlockEnabled', false);
  const fakeDetector = () => {
    const d = {
      onDetected() { return d; }, onNotDetected(fn) { try { fn(); } catch {} return d; },
      on(detected, fn) { if (!detected) try { fn(); } catch {} return d; },
      check() { return false; }, emitEvent() { return d; }, clearEvent: noop, setOption() { return d; },
      options: {}, _var: { event: {} },
    };
    return d;
  };
  for (const n of ['fuckAdBlock', 'blockAdBlock', 'sniffAdBlock', 'FuckAdBlock', 'BlockAdBlock']) {
    define(n, n[0] === n[0].toUpperCase() ? function () { return fakeDetector(); } : fakeDetector());
  }
  define('adsbygoogle', Object.assign([], { loaded: true, push: noop }));
  // Minimal Google Publisher Tag so pages waiting on it don't hang or complain.
  if (!('googletag' in window)) {
    const slot = new Proxy({}, { get: (t, k) => (k === 'getSlotElementId' ? () => '' : () => slot) });
    const pubads = new Proxy({}, { get: (t, k) => (k === 'getSlots' ? () => [] : () => pubads) });
    define('googletag', {
      apiReady: true, pubadsReady: true,
      cmd: { push(...fns) { fns.forEach((f) => { try { f(); } catch {} }); return 1; } },
      pubads: () => pubads, defineSlot: () => slot, defineOutOfPageSlot: () => slot,
      enableServices: noop, display: noop, destroySlots: () => true, sizeMapping: () => ({ addSize() { return this; }, build: () => [] }),
      companionAds: () => pubads, content: () => pubads, setConfig: noop,
    });
  }

  // ---- 2. SweetAlert (used by cimanow & friends) ----
  const wrapSwal = (lib) => {
    if (!lib || lib.__adraid || typeof lib.fire !== 'function') return lib;
    const fire = lib.fire;
    try {
      lib.fire = function (...args) {
        if (WALL.test(args.map(textOf).join(' '))) {
          stat('walls');
          return Promise.resolve({ isConfirmed: false, isDenied: false, isDismissed: true, dismiss: 'close' });
        }
        return fire.apply(this, args);
      };
      Object.defineProperty(lib, '__adraid', { value: true });
    } catch {}
    return lib;
  };
  for (const name of ['Swal', 'swal', 'Sweetalert2', 'sweetAlert', 'SweetAlert']) {
    let current;
    try {
      Object.defineProperty(window, name, {
        configurable: true, enumerable: true,
        get: () => current,
        set: (v) => { current = typeof v === 'function' || typeof v === 'object' ? wrapSwal(v) : v; },
      });
    } catch {}
  }

  // ---- 3. alert()/confirm() walls ----
  for (const fn of ['alert', 'confirm']) {
    const orig = window[fn];
    window[fn] = function (msg) {
      if (WALL.test(String(msg))) { stat('walls'); return fn === 'confirm' ? false : undefined; }
      return orig.apply(this, arguments);
    };
  }

  // ---- 4. DOM wall killer ----
  const LOCK_CLASSES = ['swal2-shown', 'swal2-height-auto', 'modal-open', 'no-scroll', 'noscroll', 'overflow-hidden', 'adblock-detected', 'stop-scrolling'];
  const unlockPage = () => {
    for (const el of [document.documentElement, document.body]) {
      if (!el) continue;
      LOCK_CLASSES.forEach((c) => el.classList.remove(c));
      const cs = getComputedStyle(el);
      if (cs.overflow === 'hidden' || cs.overflowY === 'hidden') el.style.setProperty('overflow', 'auto', 'important');
      if (cs.position === 'fixed' && el === document.body) el.style.setProperty('position', 'static', 'important');
    }
    document.querySelectorAll('body > *').forEach((el) => {
      const f = el.style.filter || '';
      if (/blur/.test(f)) el.style.removeProperty('filter');
    });
  };
  const isOverlay = (el) => {
    if (!(el instanceof HTMLElement) || el === document.body || el === document.documentElement) return false;
    const cs = getComputedStyle(el);
    if (cs.display === 'none' || cs.visibility === 'hidden') return false;
    const z = parseInt(cs.zIndex, 10) || 0;
    return (cs.position === 'fixed' || (cs.position === 'absolute' && z >= 100)) && z >= 10 ||
      el.getAttribute('role') === 'dialog' || /swal2|modal|popup|overlay|adblock/i.test(el.className || '');
  };
  const coversScreen = (el) => {
    const r = el.getBoundingClientRect();
    return r.width >= innerWidth * 0.9 && r.height >= innerHeight * 0.9;
  };
  let pending = false;
  const scan = () => {
    pending = false;
    if (!document.body || !WALL.test(document.body.textContent || '')) return; // cheap gate
    let killed = false;
    const candidates = document.body.querySelectorAll('div, section, aside, dialog, [role="dialog"], [class*="swal2"]');
    for (const el of candidates) {
      if (!el.isConnected || !isOverlay(el)) continue;
      const txt = el.innerText || '';
      if (txt.length > 3000 || !WALL.test(txt)) continue;
      let top = el; // climb to the outermost overlay wrapper
      while (top.parentElement && top.parentElement !== document.body && isOverlay(top.parentElement) &&
        (top.parentElement.innerText || '').length < 3000) top = top.parentElement;
      top.remove();
      killed = true;
    }
    if (killed) {
      // remove empty full-screen backdrops left behind
      for (const el of document.body.querySelectorAll('div')) {
        if (isOverlay(el) && coversScreen(el) && !(el.innerText || '').trim() && !el.querySelector('video, iframe, img')) el.remove();
      }
      unlockPage();
      stat('walls');
    }
  };
  const schedule = () => { if (!pending) { pending = true; setTimeout(scan, 150); } };
  new MutationObserver(schedule).observe(document, { childList: true, subtree: true, attributes: true, attributeFilter: ['class', 'style'] });
  document.addEventListener('DOMContentLoaded', schedule);
})();
