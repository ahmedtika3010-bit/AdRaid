// AdRaid strict mode (page world, only on piracy/streaming sites that open ad
// tabs): blocks pop-ups, pop-unders and invisible click-jacking overlays.
(() => {
  if (window.__adraidStrict) return;
  Object.defineProperty(window, '__adraidStrict', { value: true });

  const stat = () => { try { document.dispatchEvent(new CustomEvent('adraid-stat', { detail: 'popups' })); } catch {} };
  const TWO_PART_TLD = /\.(com|net|org|gov|edu|co|ac)\.[a-z]{2}$/;
  const siteOf = (h) => { h = h.replace(/^www\./, ''); return h.split('.').slice(TWO_PART_TLD.test(h) ? -3 : -2).join('.'); };
  let mySite = '';
  try { mySite = siteOf((window.top === window ? location : new URL(document.referrer || location.href)).hostname); } catch { mySite = siteOf(location.hostname); }

  // Last real (trusted) click on a link — the only cross-site navigation we trust.
  let lastLink = { href: '', t: 0 };
  const remember = (e) => {
    if (!e.isTrusted) return;
    const a = e.target && e.target.closest && e.target.closest('a[href]');
    lastLink = { href: a ? a.href : '', t: Date.now() };
  };
  window.addEventListener('pointerdown', remember, true);
  window.addEventListener('click', remember, true);

  // Real logins, payments and share dialogs. Keep in sync with TRUSTED_POPUPS in background.js.
  const TRUSTED = [
    'accounts.google.com', 'pay.google.com', 'appleid.apple.com', 'login.microsoftonline.com', 'login.live.com',
    'facebook.com', 'github.com', 'discord.com', 'twitter.com', 'x.com', 'linkedin.com', 'paypal.com',
    'stripe.com', 'checkout.stripe.com', 'oauth.telegram.org', 't.me', 'wa.me', 'whatsapp.com',
    'accounts.spotify.com', 'steamcommunity.com', 'id.twitch.tv', 'auth0.com', 'okta.com', 'pinterest.com',
    'reddit.com', 'vk.com', 'tiktok.com', 'instagram.com', 'zoom.us', 'teams.microsoft.com',
  ];
  const trusted = (h) => TRUSTED.some((d) => h === d || h.endsWith('.' + d));

  const allowed = (rawUrl) => {
    let u;
    try { u = new URL(rawUrl, location.href); } catch { return false; }
    if (!/^https?:$/.test(u.protocol)) return false; // about:blank, javascript:, data: pop-unders
    if (trusted(u.hostname)) return true;
    const fresh = Date.now() - lastLink.t < 3000;
    if (fresh && lastLink.href) {
      try { if (new URL(lastLink.href).hostname === u.hostname) return true; } catch {}
    }
    if (siteOf(u.hostname) !== mySite) return false;
    // Same-site clone of the current page = classic tab-under trick.
    const here = location.href.split('#')[0];
    return u.href.split('#')[0] !== here || (fresh && lastLink.href.split('#')[0] === here);
  };

  const fakeWindow = () => {
    const noop = () => {};
    const doc = { write: noop, writeln: noop, open: noop, close: noop, body: null, location: {} };
    return {
      closed: false, close() { this.closed = true; }, focus: noop, blur: noop, postMessage: noop,
      document: doc, location: { href: 'about:blank', replace: noop, assign: noop }, opener: null, moveTo: noop, resizeTo: noop,
    };
  };

  // 1. window.open
  const realOpen = window.open;
  const guardedOpen = function (url, ...rest) {
    if (url && allowed(String(url))) return realOpen.call(window, url, ...rest);
    stat();
    return fakeWindow();
  };
  try { Object.defineProperty(window, 'open', { value: guardedOpen, writable: false, configurable: false }); } catch { window.open = guardedOpen; }

  // Same guard for windows grabbed from fresh iframes (a known bypass).
  const cwDesc = Object.getOwnPropertyDescriptor(HTMLIFrameElement.prototype, 'contentWindow');
  if (cwDesc && cwDesc.get) {
    Object.defineProperty(HTMLIFrameElement.prototype, 'contentWindow', {
      ...cwDesc,
      get() {
        const w = cwDesc.get.call(this);
        try { if (w && w.open !== guardedOpen) Object.defineProperty(w, 'open', { value: guardedOpen, writable: false, configurable: false }); } catch {}
        return w;
      },
    });
  }

  // 2. Programmatic clicks on target=_blank links (a.click() / dispatchEvent)
  const badAnchor = (a) => a && a.tagName === 'A' && a.href && (a.target === '_blank' || a.target === '_new') && !allowed(a.href);
  const realClick = HTMLElement.prototype.click;
  HTMLElement.prototype.click = function () {
    if (badAnchor(this)) { stat(); return; }
    return realClick.apply(this, arguments);
  };
  const realDispatch = EventTarget.prototype.dispatchEvent;
  EventTarget.prototype.dispatchEvent = function (ev) {
    if (ev && ev.type === 'click' && !ev.isTrusted && this instanceof Element) {
      const a = this.closest && this.closest('a[href]');
      if (badAnchor(a)) { stat(); return false; }
    }
    return realDispatch.call(this, ev);
  };

  // 3. Invisible full-page overlays / hijacked links that eat your first click
  const isTrap = (el) => {
    for (let n = el, depth = 0; n && n !== document.body && depth < 4; n = n.parentElement, depth++) {
      if (!(n instanceof HTMLElement)) continue;
      const cs = getComputedStyle(n);
      if (cs.position !== 'fixed' && cs.position !== 'absolute') continue;
      const r = n.getBoundingClientRect();
      const big = r.width * r.height > innerWidth * innerHeight * 0.3;
      // Only fixed, high z-index see-through layers count: a player's own
      // (absolute) play overlay must keep working.
      const invisible = cs.position === 'fixed' && (parseInt(cs.zIndex, 10) || 0) >= 100 && (parseFloat(cs.opacity) < 0.15 ||
        (cs.backgroundColor === 'rgba(0, 0, 0, 0)' && cs.backgroundImage === 'none' && !(n.innerText || '').trim() && !n.querySelector('img, video, canvas, svg')));
      const a = n.closest('a[href]');
      const foreignLink = a && !allowed(a.href);
      if (big && (invisible || foreignLink) && !n.querySelector('video, iframe[src*="player"], iframe[src*="embed"]')) return n;
    }
    return null;
  };
  const shield = (e) => {
    if (!e.isTrusted) return;
    const trap = isTrap(e.target);
    if (!trap) return;
    e.preventDefault();
    e.stopImmediatePropagation();
    trap.remove();
    stat();
  };
  for (const type of ['pointerdown', 'mousedown', 'pointerup', 'mouseup', 'click']) window.addEventListener(type, shield, true);

  // 4. Hijacked real links: a site link rewritten to an ad host gets blocked by the
  // network rules anyway; here we only stop links whose target opens a foreign tab
  // that the user did not actually point at (href swapped on mousedown).
  document.addEventListener('click', (e) => {
    if (!e.isTrusted) return;
    const a = e.target.closest && e.target.closest('a[href]');
    if (a && lastLink.href && a.href !== lastLink.href && badAnchor(a)) { e.preventDefault(); stat(); }
  }, true);
})();
