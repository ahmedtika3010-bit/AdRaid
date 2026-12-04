const $ = (id) => document.getElementById(id);
const send = (msg) => chrome.runtime.sendMessage(msg);

let site = '';
let tab;

async function render() {
  const s = await send({ type: 'getState' });
  $('enabled').checked = s.enabled;
  document.body.classList.toggle('off', !s.enabled);
  $('popups').textContent = s.stats.popups;
  $('walls').textContent = s.stats.walls;
  $('listInfo').textContent = s.remote.updated
    ? `القائمة الإضافية: ${s.remote.count} دومين — آخر تحديث ${new Date(s.remote.updated).toLocaleString('ar-EG')}`
    : 'القائمة الأساسية بس (اضغط تحديث لإضافة آلاف الدومينات)';
  const web = tab && /^https?:/.test(tab.url || '');
  $('siteOn').disabled = $('strict').disabled = !web;
  if (web) {
    const stealth = s.stealthSites.some((x) => site === x || site.endsWith('.' + x));
    $('host').textContent = stealth ? `${site} — وضع التخفي 🥷 (الإعلانات بتتحمل عشان الموقع ما يكشفش، والتابات الإعلانية بتتقفل)` : site;
    $('siteOn').checked = !s.allowlist.includes(site);
    $('strict').checked = !s.strictOff.some((x) => site === x || site.endsWith('.' + x));
  }
  if (web) {
    try {
      const { rulesMatchedInfo } = await chrome.declarativeNetRequest.getMatchedRules({ tabId: tab.id });
      $('page').textContent = rulesMatchedInfo.length;
    } catch {
      $('page').textContent = '—';
    }
  }
}

function needReload() { $('reload').hidden = false; }

async function init() {
  [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
  if (tab && /^https?:/.test(tab.url || '')) {
    site = await send({ type: 'siteOf', url: tab.url });
    $('host').textContent = site;
  } else {
    $('host').textContent = 'الصفحة دي مش موقع';
  }
  await render();

  $('enabled').onchange = async (e) => { await send({ type: 'setEnabled', value: e.target.checked }); needReload(); render(); };
  $('siteOn').onchange = async (e) => { await send({ type: 'setSiteAllowed', site, value: !e.target.checked }); needReload(); render(); };
  $('strict').onchange = async (e) => { await send({ type: 'setSiteStrict', site, value: e.target.checked }); needReload(); render(); };
  $('reloadBtn').onclick = () => { chrome.tabs.reload(tab.id); window.close(); };
  $('update').onclick = async (e) => {
    e.target.disabled = true;
    e.target.textContent = 'بيحدّث...';
    const r = await send({ type: 'updateList' });
    e.target.disabled = false;
    e.target.textContent = r && r.ok ? `اتحدّث ✓ (${r.count})` : 'فشل التحديث — جرّب تاني';
    render();
  };
}
init();
