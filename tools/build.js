// AdRaid build script: turns shared/ad-domains.txt into the extension's DNR
// ruleset and the Android asset, and draws the icons. Run: node tools/build.js
const fs = require('fs');
const path = require('path');
const zlib = require('zlib');

const ROOT = path.resolve(__dirname, '..');
const EXT = path.join(ROOT, 'extension');
const ANDROID_ASSETS = path.join(ROOT, 'android', 'app', 'assets');

// ---------- domains ----------
function readDomains() {
  const txt = fs.readFileSync(path.join(ROOT, 'shared', 'ad-domains.txt'), 'utf8');
  const set = new Set();
  for (let line of txt.split(/\r?\n/)) {
    line = line.replace(/#.*/, '').trim().toLowerCase();
    if (!line) continue;
    if (!/^[a-z0-9.-]+\.[a-z0-9-]+$/.test(line)) {
      console.warn('skipping invalid domain:', line);
      continue;
    }
    set.add(line);
  }
  return [...set].sort();
}

// Label patterns for brands that rotate numbered domains (shared/ad-patterns.txt).
function readPatterns() {
  const txt = fs.readFileSync(path.join(ROOT, 'shared', 'ad-patterns.txt'), 'utf8');
  const out = [];
  for (let line of txt.split(/\r?\n/)) {
    line = line.replace(/#.*/, '').trim().toLowerCase();
    if (!line) continue;
    new RegExp(line); // throws on a typo
    out.push(line);
  }
  return out;
}
// A label pattern as a full-host regex: the label, then the TLD (or a 2-part one like com.eg).
const hostRegex = (p) => `(^|\\.)(${p})\\.[a-z]{2,}(\\.[a-z]{2})?$`;
// ...and as a URL regex for declarativeNetRequest (RE2).
const urlRegex = (p) => `^[a-z]+://([^/?#:@]*\\.)?(${p})\\.[a-z]{2,}(\\.[a-z]{2})?([:/?#]|$)`;

// The same set of rules is reused for the remote list (see background.js).
function makeRules(domains, firstId, condition = { requestDomains: domains }) {
  const r = (id, types, action) => ({
    id: firstId + id,
    priority: 1,
    action,
    condition: { ...condition, resourceTypes: types },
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

// ---------- tiny PNG encoder + SDF painter for the icon ----------
const crcTable = new Int32Array(256).map((_, n) => {
  let c = n;
  for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
  return c;
});
function crc32(buf) {
  let c = -1;
  for (const b of buf) c = crcTable[(c ^ b) & 0xff] ^ (c >>> 8);
  return (c ^ -1) >>> 0;
}
function png(w, h, rgba) {
  const chunk = (type, data) => {
    const len = Buffer.alloc(4); len.writeUInt32BE(data.length);
    const td = Buffer.concat([Buffer.from(type), data]);
    const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(td));
    return Buffer.concat([len, td, crc]);
  };
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(w, 0); ihdr.writeUInt32BE(h, 4);
  ihdr[8] = 8; ihdr[9] = 6; ihdr[10] = 0; ihdr[11] = 0; ihdr[12] = 0;
  const raw = Buffer.alloc((w * 4 + 1) * h);
  for (let y = 0; y < h; y++) {
    raw[y * (w * 4 + 1)] = 0;
    rgba.copy(raw, y * (w * 4 + 1) + 1, y * w * 4, (y + 1) * w * 4);
  }
  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk('IHDR', ihdr),
    chunk('IDAT', zlib.deflateSync(raw, { level: 9 })),
    chunk('IEND', Buffer.alloc(0)),
  ]);
}
const segDist = (px, py, ax, ay, bx, by) => {
  const dx = bx - ax, dy = by - ay;
  const t = Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / (dx * dx + dy * dy)));
  return Math.hypot(px - (ax + t * dx), py - (ay + t * dy));
};
const ellipseIn = (px, py, cx, cy, rx, ry) => ((px - cx) / rx) ** 2 + ((py - cy) / ry) ** 2 <= 1;

// Paint in a 128-unit coordinate space; returns [r,g,b,a] for one sample point.
function shade(x, y) {
  const BG = [24, 24, 28], BUG = [182, 255, 59], RED = [255, 59, 48];
  const d = Math.hypot(x - 64, y - 64);
  if (d > 62) return null; // transparent outside the disc
  let col = BG;
  // bug
  const legs = [
    [50, 58, 30, 46, 22, 30], [78, 58, 98, 46, 106, 30],
    [48, 72, 26, 72, 16, 80], [80, 72, 102, 72, 112, 80],
    [50, 86, 32, 98, 26, 112], [78, 86, 96, 98, 102, 112],
  ];
  let bug = ellipseIn(x, y, 64, 76, 17, 25) || ellipseIn(x, y, 64, 45, 11, 10);
  for (const [ax, ay, bx, by, cx, cy] of legs)
    if (segDist(x, y, ax, ay, bx, by) < 3.2 || segDist(x, y, bx, by, cx, cy) < 3.2) bug = true;
  if (segDist(x, y, 59, 37, 48, 20) < 2.4 || segDist(x, y, 69, 37, 80, 20) < 2.4) bug = true;
  if (bug && d <= 50) col = BUG;
  // prohibition ring + slash
  if (d > 50 && d <= 61) col = RED;
  if (d <= 51 && segDist(x, y, 28, 28, 100, 100) < 6) col = RED;
  return col;
}
function drawIcon(size) {
  const ss = 4, buf = Buffer.alloc(size * size * 4);
  for (let py = 0; py < size; py++)
    for (let px = 0; px < size; px++) {
      let r = 0, g = 0, b = 0, a = 0;
      for (let sy = 0; sy < ss; sy++)
        for (let sx = 0; sx < ss; sx++) {
          const c = shade(((px + (sx + 0.5) / ss) / size) * 128, ((py + (sy + 0.5) / ss) / size) * 128);
          if (c) { r += c[0]; g += c[1]; b += c[2]; a++; }
        }
      const i = (py * size + px) * 4;
      if (a) { buf[i] = r / a; buf[i + 1] = g / a; buf[i + 2] = b / a; }
      buf[i + 3] = Math.round((a / (ss * ss)) * 255);
    }
  return png(size, size, buf);
}

// ---------- main ----------
const domains = readDomains();
const patterns = readPatterns();
const rules = makeRules(domains, 1);
patterns.forEach((p, i) =>
  rules.push(...makeRules(null, 1000 + i * 10, { regexFilter: urlRegex(p), isUrlFilterCaseSensitive: false })));
fs.mkdirSync(path.join(EXT, 'rules'), { recursive: true });
fs.writeFileSync(path.join(EXT, 'rules', 'core.json'), JSON.stringify(rules, null, 1));
fs.writeFileSync(path.join(EXT, 'rules', 'domains.json'), JSON.stringify(domains));
fs.writeFileSync(path.join(EXT, 'rules', 'patterns.json'), JSON.stringify(patterns.map(hostRegex)));

// Stand-in for blocked scripts/fetches. Detectors (e.g. cimanow's) download
// gpt.js and call anything under 50 KB "blocked", so the stand-in is a
// harmless ~96 KB comment: does nothing, but weighs like the real thing.
const pad = ' * AdRaid neutral script. This file intentionally does nothing.\n'.repeat(1500);
fs.writeFileSync(path.join(EXT, 'res', 'noop.js'), `/*\n${pad} */\n`);

fs.mkdirSync(path.join(EXT, 'icons'), { recursive: true });
for (const s of [16, 32, 48, 128]) fs.writeFileSync(path.join(EXT, 'icons', `icon${s}.png`), drawIcon(s));

fs.mkdirSync(ANDROID_ASSETS, { recursive: true });
fs.writeFileSync(path.join(ANDROID_ASSETS, 'ad-domains.txt'), domains.join('\n') + '\n');
fs.writeFileSync(path.join(ANDROID_ASSETS, 'ad-patterns.txt'), patterns.map(hostRegex).join('\n') + '\n');
const androidRes = path.join(ROOT, 'android', 'app', 'res');
for (const [dir, s] of [['mipmap-mdpi', 48], ['mipmap-hdpi', 72], ['mipmap-xhdpi', 96], ['mipmap-xxhdpi', 144], ['mipmap-xxxhdpi', 192]]) {
  fs.mkdirSync(path.join(androidRes, dir), { recursive: true });
  fs.writeFileSync(path.join(androidRes, dir, 'ic_launcher.png'), drawIcon(s));
}
fs.mkdirSync(path.join(ROOT, 'docs'), { recursive: true });
fs.writeFileSync(path.join(ROOT, 'docs', 'icon.png'), drawIcon(256));

console.log(`AdRaid build: ${domains.length} domains + ${patterns.length} patterns -> rules, icons, android assets`);
