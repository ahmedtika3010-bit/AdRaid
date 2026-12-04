// AdRaid service worker: settings, content-script registration, allowlist,
// remote blocklist updates, and the pop-up / pop-under tab killer.

const DEFAULTS = {
  enabled: true,
  allowlist: [], // sites where AdRaid is off
  // The aggressive pop-up guard ("وضع الإبادة الشاملة") runs on every site;
  // these are the sites where the user switched it off.
  strictOff: [],
  // Stealth sites check for ad blockers in ways we can't fake (e.g. cimanow's
  // 10-second wait page stamps the verdict into the watch token). There AdRaid
  // lets ads load and leaves the page untouched, but still closes ad tabs.
  stealthSites: [],
  stats: { popups: 0, walls: 0 },
  remote: { updated: 0, count: 0 },
};

const REMOTE_LIST = 'https://pgl.yoyo.org/adservers/serverlist.php?hostformat=nohtml&showintro=0&mimetype=plaintext';
const REMOTE_FIRST_ID = 5000;
const ALLOW_FIRST_ID = 10000;
const STEALTH_FIRST_ID = 11000;

// Pop-ups to these are real logins, payments and share dialogs: never killed.
// Keep in sync with TRUSTED in content/strict.js.
const TRUSTED_POPUPS = [
  'accounts.google.com', 'pay.google.com', 'appleid.apple.com', 'login.microsoftonline.com', 'login.live.com',
  'facebook.com', 'github.com', 'discord.com', 'twitter.com', 'x.com', 'linkedin.com', 'paypal.com',
  'stripe.com', 'checkout.stripe.com', 'oauth.telegram.org', 't.me', 'wa.me', 'whatsapp.com',
  'accounts.spotify.com', 'steamcommunity.com', 'id.twitch.tv', 'auth0.com', 'okta.com', 'pinterest.com',
  'reddit.com', 'vk.com', 'tiktok.com', 'instagram.com', 'zoom.us', 'teams.microsoft.com',
];

let adHosts = new Set();
let adPatterns = [];
const lastClick = new Map(); // tabId -> {href, t}
const watched = new Map(); // new tab id -> {sourceTabId, t}

// ---------- helpers ----------
async function getState() {
  const s = await chrome.storage.local.get(DEFAULTS);
  s.stats = { ...DEFAULTS.stats, ...s.stats };
  s.stealthSites = DEFAULTS.stealthSites; // built-in only, never from storage
  return s;
}
function hostOf(url) {
  try { return new URL(url).hostname.toLowerCase().replace(/^www\./, ''); } catch { return ''; }
}
const TWO_PART_TLD = /\.(com|net|org|gov|edu|co|ac)\.[a-z]{2}$/;
function siteOf(urlOrHost) {
  const h = urlOrHost.includes('/') ? hostOf(urlOrHost) : urlOrHost.replace(/^www\./, '');
  const parts = h.split('.');
  return parts.slice(TWO_PART_TLD.test(h) ? -3 : -2).join('.');
}
function hostMatches(host, list) {
  for (const d of list) if (host === d || host.endsWith('.' + d)) return true;
  return false;
}
function isAdHost(host) {
  if (adPatterns.some((re) => re.test(host))) return true;
  const parts = host.split('.');
  for (let i = 0; i < parts.length - 1; i++) if (adHosts.has(parts.slice(i).join('.'))) return true;
  return false;
}
const patternsFor = (sites) => sites.flatMap((s) => [`*://${s}/*`, `*://*.${s}/*`]);

async function bumpStat(key) {
  const s = await getState();
  s.stats[key] = (s.stats[key] || 0) + 1;
  await chrome.storage.local.set({ stats: s.stats });
}

// ---------- ad host set (built-in + remote) ----------
async function loadAdHosts() {
  const builtIn = await (await fetch(chrome.runtime.getURL('rules/domains.json'))).json();
  const { remoteDomains = [] } = await chrome.storage.local.get('remoteDomains');
  adHosts = new Set([...builtIn, ...remoteDomains]);
  adPatterns = (await (await fetch(chrome.runtime.getURL('rules/patterns.json'))).json()).map((p) => new RegExp(p));
}

function makeRules(domains, firstId) {
  const r = (id, types, action) => ({
    id: firstId + id, priority: 1, action,
    condition: { requestDomains: domains, resourceTypes: types },
  });
  const redirect = (p) => ({ type: 'redirect', redirect: { extensionPath: p } });
  return [
    r(0, ['main_frame'], redirect('/blocked.html')),
    r(1, ['script'], redirect('/res/noop.js')),
    r(2, ['image'], redirect('/res/1x1.gif')),
    r(3, ['sub_frame'], redirect('/res/noop.html')),
    r(4, ['xmlhttprequest'], redirect('/res/noop.js')),
    r(5, ['stylesheet'], redirect('/res/noop.css')),
    r(6, ['ping', 'media', 'websocket', 'font', 'object', 'other', 'csp_report'], { type: 'block' }),
  ];
}

async function updateRemoteList() {
  try {
    const txt = await (await fetch(REMOTE_LIST, { cache: 'no-store' })).text();
    const domains = [...new Set(
      txt.split(/\r?\n/).map((l) => l.trim().toLowerCase())
        .filter((l) => /^[a-z0-9.-]+\.[a-z0-9-]+$/.test(l)),
    )];
    if (domains.length < 100) throw new Error('list looks broken');
    await chrome.storage.local.set({ remoteDomains: domains, remote: { updated: Date.now(), count: domains.length } });
    await applyDynamicRules();
    await loadAdHosts();
    return { ok: true, count: domains.length };
  } catch (e) {
    return { ok: false, error: String(e) };
  }
}

// ---------- rules + scripts ----------
async function applyDynamicRules() {
  const s = await getState();
  const { remoteDomains = [] } = await chrome.storage.local.get('remoteDomains');
  const existing = await chrome.declarativeNetRequest.getDynamicRules();
  const addRules = [];
  if (remoteDomains.length) addRules.push(...makeRules(remoteDomains, REMOTE_FIRST_ID));
  const allowAll = (id, site) => ({
    id, priority: 100, action: { type: 'allowAllRequests' },
    condition: { requestDomains: [site], resourceTypes: ['main_frame', 'sub_frame'] },
  });
  s.allowlist.forEach((site, i) => addRules.push(allowAll(ALLOW_FIRST_ID + i, site)));
  s.stealthSites.forEach((site, i) => addRules.push(allowAll(STEALTH_FIRST_ID + i, site)));
  await chrome.declarativeNetRequest.updateDynamicRules({
    removeRuleIds: existing.map((r) => r.id),
    addRules: s.enabled ? addRules : [],
  });
  await chrome.declarativeNetRequest.updateEnabledRulesets(
    s.enabled ? { enableRulesetIds: ['adraid_core'] } : { disableRulesetIds: ['adraid_core'] },
  );
}

async function registerScripts() {
  const s = await getState();
  const old = await chrome.scripting.getRegisteredContentScripts();
  if (old.length) await chrome.scripting.unregisterContentScripts({ ids: old.map((c) => c.id) });
  if (!s.enabled) return;
  const excludeMatches = patternsFor([...s.allowlist, ...s.stealthSites]);
  const base = {
    matches: ['<all_urls>'], excludeMatches, allFrames: true, runAt: 'document_start',
    matchOriginAsFallback: true, persistAcrossSessions: true,
  };
  const scripts = [
    { ...base, id: 'adraid-antiwall', js: ['content/antiwall.js'], world: 'MAIN' },
    { ...base, id: 'adraid-isolated', js: ['content/isolated.js'], css: ['content/cosmetic.css'], world: 'ISOLATED' },
  ];
  scripts.push({
    ...base, id: 'adraid-strict', js: ['content/strict.js'], world: 'MAIN',
    excludeMatches: [...excludeMatches, ...patternsFor(s.strictOff)],
  });
  await chrome.scripting.registerContentScripts(scripts);
}

async function applyAll() {
  await applyDynamicRules();
  await registerScripts();
  const s = await getState();
  await chrome.action.setBadgeBackgroundColor({ color: '#ff3b30' });
  await chrome.action.setTitle({ title: s.enabled ? 'AdRaid — شغال' : 'AdRaid — متوقف' });
}

// ---------- pop-up / pop-under killer ----------
async function judgeNewTab(tabId, sourceTabId, url) {
  if (!url || url === 'about:blank' || url.startsWith('chrome') || url.startsWith('edge')) return;
  const s = await getState();
  if (!s.enabled) return;
  let source;
  try { source = await chrome.tabs.get(sourceTabId); } catch { return; }
  const sourceSite = siteOf(source.url || source.pendingUrl || '');
  if (!sourceSite || s.allowlist.includes(sourceSite)) return;

  const host = hostOf(url);
  const blockedPage = url.startsWith(chrome.runtime.getURL('blocked.html'));
  let kill = blockedPage || isAdHost(host);

  const strictHere = hostMatches(sourceSite, s.stealthSites) || !hostMatches(sourceSite, s.strictOff);
  if (!kill && strictHere && !hostMatches(host, TRUSTED_POPUPS)) {
    // A link the user really clicked (incl. middle-click / "open in new tab") survives;
    // the host must match, so an ad tab riding on that click still dies.
    const click = lastClick.get(sourceTabId);
    const fromRealLink = click && Date.now() - click.t < 15000 && click.href && hostOf(click.href) === host;
    kill = !fromRealLink && siteOf(host) !== sourceSite;
  }
  if (!kill) return;

  try { await chrome.tabs.remove(tabId); } catch { return; }
  watched.delete(tabId);
  try { await chrome.tabs.update(sourceTabId, { active: true }); } catch {}
  await bumpStat('popups');
}

chrome.webNavigation.onCreatedNavigationTarget.addListener(({ sourceTabId, tabId, url }) => {
  watched.set(tabId, { sourceTabId, t: Date.now() });
  judgeNewTab(tabId, sourceTabId, url);
});
// Pop-unders often open about:blank first and set the address a moment later.
chrome.tabs.onUpdated.addListener((tabId, info) => {
  const w = watched.get(tabId);
  if (!w || !info.url) return;
  if (Date.now() - w.t > 8000) { watched.delete(tabId); return; }
  judgeNewTab(tabId, w.sourceTabId, info.url);
});
chrome.tabs.onCreated.addListener((tab) => {
  if (tab.openerTabId != null && !watched.has(tab.id)) watched.set(tab.id, { sourceTabId: tab.openerTabId, t: Date.now() });
});
chrome.tabs.onRemoved.addListener((tabId) => { lastClick.delete(tabId); watched.delete(tabId); });

// ---------- messages ----------
chrome.runtime.onMessage.addListener((msg, sender, reply) => {
  (async () => {
    const s = await getState();
    switch (msg.type) {
      case 'click':
        if (sender.tab) lastClick.set(sender.tab.id, { href: msg.href, t: Date.now() });
        return reply(true);
      case 'stat':
        if (msg.key === 'popups' || msg.key === 'walls') await bumpStat(msg.key);
        return reply(true);
      case 'getState':
        return reply(s);
      case 'setEnabled':
        await chrome.storage.local.set({ enabled: !!msg.value });
        await applyAll();
        return reply(true);
      case 'setSiteAllowed': { // value=true means AdRaid is OFF for the site
        const list = new Set(s.allowlist);
        msg.value ? list.add(msg.site) : list.delete(msg.site);
        await chrome.storage.local.set({ allowlist: [...list] });
        await applyAll();
        return reply(true);
      }
      case 'setSiteStrict': { // value=true means strict mode ON for the site
        const list = new Set(s.strictOff);
        msg.value ? list.delete(msg.site) : list.add(msg.site);
        await chrome.storage.local.set({ strictOff: [...list] });
        await registerScripts();
        return reply(true);
      }
      case 'updateList':
        return reply(await updateRemoteList());
      case 'siteOf':
        return reply(siteOf(msg.url));
    }
    reply(null);
  })();
  return true;
});

// ---------- lifecycle ----------
chrome.runtime.onInstalled.addListener(async () => {
  await chrome.storage.local.remove('strictSites'); // replaced by strictOff in 1.1
  await chrome.storage.local.set(await getState());
  await chrome.declarativeNetRequest.setExtensionActionOptions({ displayActionCountAsBadgeText: true });
  await applyAll();
  await loadAdHosts();
  chrome.alarms.create('adraid-update', { periodInMinutes: 24 * 60, delayInMinutes: 1 });
});
chrome.runtime.onStartup.addListener(async () => { await loadAdHosts(); });
chrome.alarms.onAlarm.addListener((a) => { if (a.name === 'adraid-update') updateRemoteList(); });
loadAdHosts();
