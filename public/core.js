// Vault PDF Studio: small pieces shared by the page and by the worker (no DOM, no network).
(function (root) {
  'use strict';
  const MAX = { pages: 3000, bytes: 300e6, items: 300, text: 4000 };
  const uid = () => Array.from(crypto.getRandomValues(new Uint8Array(8)), (b) => b.toString(16).padStart(2, '0')).join('');

  // "1-3, 5, 8-" -> [[0,1,2],[4],[7,...]] ; null when something is wrong
  function ranges(text, n) {
    const out = [];
    for (const raw of String(text).split(/[,;\n]+/)) {
      const s = raw.replace(/\s+/g, ''); if (!s) continue;
      const m = s.match(/^(\d*)(?:([-–])(\d*))?$/); if (!m || (!m[1] && !m[3])) return null;
      const a = m[1] ? Number(m[1]) : 1, b = m[2] ? (m[3] ? Number(m[3]) : n) : a;
      if (a < 1 || b < 1 || a > n || b > n) return null;
      const g = []; if (a <= b) for (let i = a; i <= b; i++) g.push(i - 1); else for (let i = a; i >= b; i--) g.push(i - 1);
      out.push(g);
    }
    return out.length ? out : null;
  }
  // 0,1,2,4 -> "1-3, 5"
  function spell(list) {
    const l = [...list].sort((a, b) => a - b), out = [];
    for (let i = 0; i < l.length; i++) { const a = l[i]; while (l[i + 1] === l[i] + 1) i++; out.push(l[i] === a ? String(a + 1) : `${a + 1}-${l[i] + 1}`); }
    return out.join(', ');
  }
  const chunks = (list, n) => { const out = []; for (let i = 0; i < list.length; i += n) out.push(list.slice(i, i + n)); return out; };

  // Points: x to the right and y down from the top left corner of the page as it was before being rotated.
  const turn = (r) => ((r % 360) + 360) % 360;
  function toView([x, y], r, w, h) { return r === 90 ? [h - y, x] : r === 180 ? [w - x, h - y] : r === 270 ? [y, w - x] : [x, y]; }
  function fromView([x, y], r, w, h) { return r === 90 ? [y, h - x] : r === 180 ? [w - x, h - y] : r === 270 ? [w - y, x] : [x, y]; }
  const flat = (r) => r === 90 || r === 270;

  // ---- things written on every page ----
  const fill = (s, v) => String(s).replace(/\{(n|N|date|file)\}/g, (_, k) => v[k]);
  // w, h: the unrotated page, r: how much it is rotated when seen
  function marks(o, i, total, w, h, r, vars) {
    const W = flat(r) ? h : w, H = flat(r) ? w : h, out = [];
    const put = (x, y, bw, bh, ang, more) => { const [cx, cy] = fromView([x, y], r, w, h); out.push(Object.assign({ id: 'm' + out.length, x: cx, y: cy, w: bw, h: bh, a: ang - r }, more)); };
    const v = Object.assign({ n: i + 1, N: total }, vars), line = (text, pos, size, color) => {
      if (!text) return; const m = Math.max(14, Math.min(W, H) * 0.045), lh = size * 1.2;
      put(W / 2, pos[0] === 't' ? m + lh / 2 : H - m - lh / 2, W - 2 * m, lh, 0, { t: 'text', text, size, color, font: 'sans', align: { l: 'left', c: 'center', r: 'right' }[pos[1]] });
    };
    if (o.num && o.num.on && i + 1 >= o.num.from) {
      const n = i + 1 - o.num.from + o.num.start, N = total - o.num.from + o.num.start;
      line({ plain: `${n}`, of: `${n} / ${N}`, dash: `- ${n} -`, zero: String(n).padStart(6, '0') }[o.num.style] || String(n), o.num.pos, o.num.size, o.num.color);
    }
    if (o.head && o.head.on) line(fill(o.head.text, v), o.head.pos, o.head.size, o.head.color);
    if (o.water && o.water.on && o.water.text.trim()) {
      const text = fill(o.water.text.trim(), v).slice(0, 300), longest = Math.max(...text.split('\n').map((x) => x.length), 4), rows = text.split('\n').length, look = { t: 'text', text, color: o.water.color, op: o.water.op, font: 'sans', bold: true, align: 'center' };
      if (o.water.tile) {
        const size = Math.max(8, Math.min(W, H) * 0.034), bw = size * 0.62 * longest + size * 3, bh = size * 1.2 * rows + size * 4, D = Math.hypot(W, H), c = Math.cos(Math.PI / 6), s = Math.sin(Math.PI / 6);
        let row = 0; for (let y = -D / 2; y < D / 2 && out.length < 400; y += bh, row++) for (let x = -D / 2 + (row % 2) * bw / 2; x < D / 2; x += bw) { const px = W / 2 + x * c + y * s, py = H / 2 - x * s + y * c; if (px > -bw / 2 && px < W + bw / 2 && py > -bw / 2 && py < H + bw / 2) put(px, py, bw, size * 1.2 * rows, -30, Object.assign({ size }, look)); }
      } else { const size = Math.max(10, Math.min(Math.hypot(W, H) * 0.72 / (longest * 0.6), H * 0.16)); put(W / 2, H / 2, Math.hypot(W, H), size * 1.2 * rows, -Math.atan2(H, W) * 180 / Math.PI, Object.assign({ size }, look)); }
    }
    return out;
  }

  // ---- JPEG: look at, and drop, the hidden data (place, camera, author) without touching the picture ----
  function segments(b) {
    if (b[0] !== 0xff || b[1] !== 0xd8) return null; const out = []; let i = 2;
    while (i + 4 <= b.length) {
      if (b[i] !== 0xff) return null; while (b[i + 1] === 0xff) i++;
      const m = b[i + 1]; if (m === 0xda || m === 0xd9) { out.push({ m, a: i, z: b.length }); return out; }
      const n = (b[i + 2] << 8) | b[i + 3]; if (n < 2 || i + 2 + n > b.length) return null; out.push({ m, a: i, z: i + 2 + n }); i += 2 + n;
    }
    return null;
  }
  const secret = (s) => s.m === 0xe1 || s.m === 0xfe || (s.m >= 0xe3 && s.m <= 0xef && s.m !== 0xee); // APP1 (EXIF, XMP), comments, APP3-15; ICC (APP2) and Adobe (APP14) are needed for the colours
  function cleanJpeg(b) {
    const s = segments(b); if (!s || !s.some(secret)) return b;
    const keep = s.filter((x) => !secret(x)), out = new Uint8Array(2 + keep.reduce((n, x) => n + x.z - x.a, 0)); out.set([0xff, 0xd8]); let at = 2;
    for (const x of keep) { out.set(b.subarray(x.a, x.z), at); at += x.z - x.a; } return out;
  }
  function exif(b) {
    const s = segments(b), r = {}; if (!s) return r; const e = s.find((x) => x.m === 0xe1 && String.fromCharCode(...b.subarray(x.a + 4, x.a + 8)) === 'Exif');
    if (s.some((x) => x.m === 0xe1)) r.any = true; if (!e) return r;
    try {
      const v = new DataView(b.buffer, b.byteOffset + e.a + 10, e.z - e.a - 10), le = v.getUint16(0) === 0x4949, o = v.getUint32(4, le);
      for (let i = 0, n = Math.min(100, v.getUint16(o, le)); i < n; i++) {
        const p = o + 2 + i * 12, tag = v.getUint16(p, le), len = v.getUint32(p + 4, le), at = len > 4 ? v.getUint32(p + 8, le) : p + 8;
        const text = () => { let t = ''; for (let k = 0; k < Math.min(len, 80); k++) { const c = v.getUint8(at + k); if (!c) break; t += String.fromCharCode(c); } return t.trim(); };
        if (tag === 0x112) r.orientation = v.getUint16(p + 8, le); else if (tag === 0x10f) r.make = text(); else if (tag === 0x110) r.model = text(); else if (tag === 0x132) r.date = text(); else if (tag === 0x13b) r.artist = text(); else if (tag === 0x8825) r.gps = true;
      }
    } catch { /* broken data: what was found is enough */ }
    return r;
  }

  // ---- ZIP without compression ----
  let table = null;
  function crc32(b) { if (!table) { table = new Uint32Array(256); for (let n = 0; n < 256; n++) { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; table[n] = c >>> 0; } } let c = 0xffffffff; for (let i = 0; i < b.length; i++) c = table[(c ^ b[i]) & 255] ^ (c >>> 8); return (c ^ 0xffffffff) >>> 0; }
  function zip(files) { // the date is always the same: a ZIP must not tell when it was made
    const enc = new TextEncoder(), out = [], dir = [], date = (46 << 9) | (1 << 5) | 1; let at = 0, len = 0; const used = new Set();
    for (const f of files) {
      let name = f.name; for (let k = 2; used.has(name.toLowerCase()); k++) name = f.name.replace(/(\.[^.]*)?$/, ` (${k})$1`); used.add(name.toLowerCase());
      const nm = enc.encode(name), crc = crc32(f.data), n = f.data.length, head = (sig, size, central) => { const v = new DataView(new ArrayBuffer(size)); let o = 0; const a = (x) => { v.setUint16(o, x, true); o += 2; }, b = (x) => { v.setUint32(o, x >>> 0, true); o += 4; }; b(sig); if (central) a(20); a(20); a(0x0800); a(0); a(0); a(date); b(crc); b(n); b(n); a(nm.length); a(0); if (central) { a(0); a(0); a(0); b(0); b(at); } return new Uint8Array(v.buffer); };
      const c = head(0x02014b50, 46, true), l = head(0x04034b50, 30, false); out.push(l, nm, f.data); dir.push(c, nm); at += 30 + nm.length + n; len += 46 + nm.length;
    }
    const e = new DataView(new ArrayBuffer(22)); e.setUint32(0, 0x06054b50, true); e.setUint16(8, files.length, true); e.setUint16(10, files.length, true); e.setUint32(12, len, true); e.setUint32(16, at, true);
    return [...out, ...dir, new Uint8Array(e.buffer)];
  }

  // ---- personal data that can be recognised by its shape ----
  const luhn = (s) => { const d = s.replace(/\D/g, ''); let t = 0; for (let i = 0; i < d.length; i++) { let x = Number(d[d.length - 1 - i]); if (i % 2) { x *= 2; if (x > 9) x -= 9; } t += x; } return d.length >= 13 && t % 10 === 0; };
  const iban = (s) => { const x = s.replace(/\s/g, '').toUpperCase(); if (x.length < 15 || x.length > 34) return false; let m = 0; for (const c of (x.slice(4) + x.slice(0, 4)).replace(/[A-Z]/g, (c) => String(c.charCodeAt(0) - 55))) m = (m * 10 + Number(c)) % 97; return m === 1; };
  const FIND = {
    email: { re: /[\p{L}\d._%+-]+@[\p{L}\d.-]+\.\p{L}{2,}/gu },
    phone: { re: /(?<![\p{L}\d])(?:(?:\+|00)\d{1,3}[ .\-/]?)?(?:\(\d{1,4}\)[ .\-/]?)?\d(?:[ .\-/]?\d){7,12}(?![\p{L}\d])/gu, ok: (s) => /^(\+|00|3|0|\()/.test(s) && !/^\d{1,2}[./-]\d{1,2}[./-]\d{4}$/.test(s) },
    iban: { re: /(?<![A-Za-z\d])[A-Z]{2}\d{2}(?: ?[A-Z\d]){11,30}(?![A-Za-z\d])/g, ok: iban, trim: true },
    card: { re: /(?<!\d)\d(?:[ -]?\d){12,18}(?!\d)/g, ok: luhn },
    cf: { re: /(?<![A-Za-z\d])[A-Z]{6}[\dLMNPQRSTUV]{2}[ABCDEHLMPRST][\dLMNPQRSTUV]{2}[A-Z][\dLMNPQRSTUV]{3}[A-Z](?![A-Za-z\d])/gi },
    date: { re: /(?<!\d)(?:0?[1-9]|[12]\d|3[01])[./-](?:0?[1-9]|1[0-2])[./-](?:19|20)\d{2}(?!\d)/g },
  };
  function find(text, kinds, word) { // [start, end] of every match
    const out = [];
    for (const k of kinds) { const f = FIND[k]; if (!f) continue; for (const m of text.matchAll(f.re)) { let s = m[0]; if (f.trim) while (s.length > 14 && !f.ok(s)) s = s.slice(0, -1).trimEnd(); if (!f.ok || f.ok(s)) out.push([m.index, m.index + s.length]); } }
    if (word && word.trim()) { const w = word.trim().toLowerCase(), t = text.toLowerCase(); if (t.length === text.length) for (let i = t.indexOf(w); i >= 0; i = t.indexOf(w, i + w.length)) out.push([i, i + w.length]); }
    out.sort((a, b) => a[0] - b[0]); const res = []; for (const r of out) { const l = res[res.length - 1]; if (l && r[0] <= l[1]) l[1] = Math.max(l[1], r[1]); else res.push([...r]); } return res;
  }

  const fileName = (s) => String(s).replace(/\.(pdf|jpe?g|png|webp)$/i, '').replace(/[\u0000-\u001f<>:"/\\|?*]+/g, ' ').replace(/\s+/g, ' ').replace(/^[. ]+|[. ]+$/g, '').slice(0, 100);
  const size = (n, it) => { const u = n < 1000 ? [n, 'B'] : n < 1e6 ? [n / 1e3, 'KB'] : [n / 1e6, 'MB']; const s = u[0] >= 100 || u[1] === 'B' ? String(Math.round(u[0])) : u[0].toFixed(1); return (it ? s.replace('.', ',') : s) + ' ' + u[1]; };

  // lines, arrows, frames, ovals and strokes of the pen: pieces around the centre of the item, the same for the screen and for the file
  function shape(it) {
    const w = it.w / 2, h = it.h / 2, k = 0.5523; if (it.t === 'rect') return [['M', -w, -h], ['L', w, -h], ['L', w, h], ['L', -w, h], ['Z']];
    if (it.t === 'oval') return [['M', w, 0], ['C', w, h * k, w * k, h, 0, h], ['C', -w * k, h, -w, h * k, -w, 0], ['C', -w, -h * k, -w * k, -h, 0, -h], ['C', w * k, -h, w, -h * k, w, 0], ['Z']];
    if (it.t === 'line' || it.t === 'arrow') { const l = Math.min(it.w, 6 + (it.line || 2) * 3); return [['M', -w, 0], ['L', w, 0], ...(it.t === 'arrow' ? [['M', w - l * 0.88, -l * 0.48], ['L', w, 0], ['L', w - l * 0.88, l * 0.48]] : [])]; }
    const p = (it.pts || []).map(([x, y]) => [x * it.w, y * it.h]); if (!p.length) return []; const o = [['M', ...p[0]]]; for (let i = 1; i < p.length - 1; i++) o.push(['Q', ...p[i], (p[i][0] + p[i + 1][0]) / 2, (p[i][1] + p[i + 1][1]) / 2]); o.push(['L', ...p[p.length - 1]]); return o;
  }
  const path = (it) => shape(it).map((s) => s[0] + s.slice(1).map((x) => Math.round(x * 1000) / 1000).join(' ')).join('');
  function link(s) { // an address that can safely be put in a file, or nothing
    s = String(s || '').trim(); if (!s) return ''; if (/^[^\s@/:]+@[^\s@/]+\.[^\s@/]+$/.test(s)) s = 'mailto:' + s; else if (/^\+?\d[\d\s().-]{5,}$/.test(s)) s = 'tel:' + s.replace(/[^\d+]/g, ''); else if (!/^(https?|mailto|tel):/i.test(s)) s = 'https://' + s;
    try { const u = new URL(s); if (!['http:', 'https:', 'mailto:', 'tel:'].includes(u.protocol) || (/^http/.test(u.protocol) && !/\.|^localhost$|^\[/.test(u.hostname))) return ''; return u.href.replace(/[()\\]/g, (c) => '%' + c.charCodeAt(0).toString(16)).slice(0, 2000); } catch { return ''; }
  }

  root.PdfCore = { shape, path, link, MAX, uid, ranges, spell, chunks, turn, toView, fromView, flat, marks, cleanJpeg, exif, zip, crc32, find, fileName, size };
}(globalThis));
