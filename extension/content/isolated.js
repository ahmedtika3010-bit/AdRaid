// AdRaid isolated-world helper: tells the background which link the user
// really clicked (so real new tabs survive) and relays kill counters.
(() => {
  const send = (msg) => { try { chrome.runtime.sendMessage(msg).catch(() => {}); } catch {} };
  const onClick = (e) => {
    if (!e.isTrusted) return;
    const a = e.target && e.target.closest && e.target.closest('a[href]');
    send({ type: 'click', href: a ? a.href : '' });
  };
  window.addEventListener('pointerdown', onClick, true);
  window.addEventListener('auxclick', onClick, true);
  document.addEventListener('adraid-stat', (e) => {
    if (e.detail === 'popups' || e.detail === 'walls') send({ type: 'stat', key: e.detail });
  });
})();
