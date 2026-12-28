// Vault PDF Studio: from the letters of a page to lines and paragraphs that can be changed, and back. No DOM.
// Positions are in the space of the PDF page: s goes along the line, t is the height of the baseline.
(function (root) {
  'use strict';
  const mul = (m, n) => [m[0] * n[0] + m[1] * n[2], m[0] * n[1] + m[1] * n[3], m[2] * n[0] + m[3] * n[2], m[2] * n[1] + m[3] * n[3], m[4] * n[0] + m[5] * n[2] + n[4], m[4] * n[1] + m[5] * n[3] + n[5]];
  const plain = (s) => String(s || '').normalize('NFC').replace(/[\ufb00-\ufb06]/g, (c) => c.normalize('NFKC')).replace(/\u00a0/g, ' ').replace(/\u00ad/g, '-');
  const M = root.PdfMetrics, STD = { sans: ['Helvetica', 'Helvetica-Bold', 'Helvetica-Oblique', 'Helvetica-BoldOblique'], serif: ['Times-Roman', 'Times-Bold', 'Times-Italic', 'Times-BoldItalic'], mono: ['Courier', 'Courier-Bold', 'Courier-Oblique', 'Courier-BoldOblique'] };
  const stdWidth = (fam, b, i, ch) => { const k = M.set.indexOf(ch); return k < 0 ? 0 : fam === 'mono' ? 600 : M.w[fam + (b ? 'B' : '') + (i && fam === 'serif' ? 'I' : '')][k]; };

  // Every letter with its place. list: operator list of pdf.js; info: { ops, fonts } from PdfText.look; font(name): font object of pdf.js
  function read(list, OPS, info, font) {
    const out = [], fonts = new Map(); let k = -1, st = { ctm: [1, 0, 0, 1, 0, 0], tc: 0, tw: 0, th: 1, lead: 0, rise: 0, tr: 0, fs: 0, f: null, color: '#000000', op: 1, lw: 1 }, tm = [1, 0, 0, 1, 0, 0], tl = tm; const stack = [], move = (x, y) => { tl = mul([1, 0, 0, 1, x, y], tl); tm = tl; };
    const setFont = (n, s) => { st.f = n; st.fs = s; };
    for (let i = 0; i < list.fnArray.length; i++) {
      const fn = list.fnArray[i], a = list.argsArray[i];
      if (fn === OPS.save) stack.push({ ...st }); else if (fn === OPS.restore || fn === OPS.paintFormXObjectEnd) { if (stack.length) st = stack.pop(); }
      else if (fn === OPS.paintFormXObjectBegin) { stack.push({ ...st }); if (a[0]) st.ctm = mul(a[0], st.ctm); } else if (fn === OPS.transform) st.ctm = mul(a, st.ctm);
      else if (fn === OPS.beginText) { tm = tl = [1, 0, 0, 1, 0, 0]; } else if (fn === OPS.setTextMatrix) { tm = tl = [...(a[0].length ? a[0] : a)]; } else if (fn === OPS.moveText) move(a[0], a[1]); else if (fn === OPS.setLeadingMoveText) { st.lead = -a[1]; move(a[0], a[1]); } else if (fn === OPS.nextLine) move(0, -st.lead); else if (fn === OPS.setLeading) st.lead = a[0];
      else if (fn === OPS.setCharSpacing) st.tc = a[0]; else if (fn === OPS.setWordSpacing) st.tw = a[0]; else if (fn === OPS.setHScale) st.th = a[0] / 100; else if (fn === OPS.setTextRise) st.rise = a[0]; else if (fn === OPS.setTextRenderingMode) st.tr = a[0]; else if (fn === OPS.setLineWidth) st.lw = a[0];
      else if (fn === OPS.setFont) setFont(a[0], a[1]); else if (fn === OPS.setFillRGBColor) st.color = typeof a[0] === 'string' ? a[0] : '#' + [...a].slice(0, 3).map((x) => Math.round(x).toString(16).padStart(2, '0')).join(''); else if (fn === OPS.setFillColorN) st.color = '#000000';
      else if (fn === OPS.setGState) { for (const [n, v] of a[0]) if (n === 'ca') st.op = v; else if (n === 'Font') setFont(v[0], v[1]); }
      else if (fn === OPS.showText) {
        k++; const F = st.f && font(st.f); if (!F) continue; const el = a[0], m = mul(tm, st.ctm), trm = mul([st.fs * st.th, 0, 0, st.fs, 0, st.rise], m), size = Math.hypot(trm[2], trm[3]); let x = 0, n = 0; const count = el.reduce((q, g) => q + (g && typeof g === 'object' ? 1 : 0), 0);
        if (!fonts.has(st.f)) fonts.set(st.f, face(F, st.f)); const fc = fonts.get(st.f), can = info && info.fonts[info.ops[k]]; if (can) { fc.unit = can.unit; fc.map = can.map; if (fc.op == null) fc.op = k; }
        const scale = Math.hypot(st.ctm[2], st.ctm[3]), unit = Math.hypot(trm[0], trm[1]) || 1, style = { f: fc, op: k, size, mat: trm.slice(0, 4).map((q) => q / (size || 1)), hs: unit / (size || 1), color: st.color, al: st.op, tr: st.tr === 2 ? 2 : 0, lw: st.lw * scale, tc: st.tc * st.th * Math.hypot(m[0], m[1]), tw: st.tw * st.th * Math.hypot(m[0], m[1]) };
        for (const g of el) {
          if (typeof g === 'number') { x -= g / 1000 * st.fs * st.th; continue; } if (!g) continue;
          const w = g.width || 0, gap = st.tc + (g.isSpace ? st.tw : 0), adv = (w / 1000 * st.fs + gap) * st.th, u = plain(g.unicode), p = [m[0] * x + m[2] * st.rise + m[4], m[1] * x + m[3] * st.rise + m[5]];
          if (u && !fc.seen.has(u)) fc.seen.set(u, [g.originalCharCode, w]); out.push({ k, i: n++, count, u, code: g.originalCharCode, w, skip: w + (st.fs ? gap / st.fs * 1000 : 0), x: p[0], y: p[1], adv: adv * Math.hypot(m[0], m[1]) * Math.sign(st.fs * st.th || 1), body: w / 1000 * unit, st: style, dead: st.tr === 3 || st.tr === 7 || F.isType3Font || F.vertical || !size }); x += adv;
        }
        tm = mul([1, 0, 0, 1, x, 0], tm);
      }
    }
    return { glyphs: out, total: k + 1 };
  }
  function face(F, id) {
    const n = String(F.name || '').replace(/^[A-Z]{6}\+/, ''), fam = /cour|mono|consol|code|typewriter/i.test(n) || F.isMonospace ? 'mono' : /sans|arial|helv|calibri|verdana|segoe|tahoma/i.test(n) ? 'sans' : F.isSerifFont || /times|serif|roman|georgia|garamond|cambria|book|palat|minion|^cm[rbt]|^lm/i.test(n) ? 'serif' : 'sans';
    return { id, data: F.data || null, name: n.replace(/[-,](Regular|Roman|Normal)$/i, '').replace(/(PS)?MT\b/, '').replace(/[-,]/g, ' ') || '?', fam, bold: !!(F.bold || F.black || /bold|black|heavy|semib/i.test(n)), italic: !!(F.italic || /ital|obli/i.test(n)), missing: !!F.missingFile, has: F.toFontChar instanceof Map ? F.toFontChar : null, widths: F.widths || {}, def: F.defaultWidth || 0, seen: new Map(), unit: 0, map: {}, op: null };
  }

  // ---- lines and paragraphs ----
  const styleKey = (s) => [s.f.id, s.size.toFixed(2), s.color, s.tr, s.al, s.mat.map((x) => x.toFixed(3))].join();
  const most = (list, f) => { const n = new Map(); for (const x of list) { const k = f(x); n.set(k, (n.get(k) || 0) + 1); } return [...n].sort((a, b) => b[1] - a[1])[0][0]; };
  function blocks(page, view) { // view: [x0, y0, x1, y1] of the page
    const groups = new Map(); let scan = 0; for (const g of page.glyphs) { if (g.dead) { if (g.u.trim()) scan++; continue; } if (!g.u && !g.w) continue; const a = Math.round(Math.atan2(g.st.mat[1], g.st.mat[0]) * 360 / Math.PI) / 2; if (!groups.has(a)) groups.set(a, []); groups.get(a).push(g); }
    const res = [];
    for (const [deg, gl] of groups) {
      const th = deg * Math.PI / 180, c = Math.cos(th), q = Math.sin(th); for (const g of gl) { g.s = g.x * c + g.y * q; g.t = -g.x * q + g.y * c; }
      const rows = []; for (const g of [...gl].sort((a, b) => b.t - a.t)) { const r = rows[rows.length - 1]; if (r && r.t - g.t < 0.12 * Math.max(4, g.st.size)) r.l.push(g); else rows.push({ t: g.t, l: [g] }); }
      const segs = []; for (const r of rows) {
        r.l.sort((a, b) => a.s - b.s || a.k - b.k || a.i - b.i); let cur = null, end = 0, blanks = 0; const flush = () => { if (cur) { while (cur.g.length && !cur.g[cur.g.length - 1].u.trim()) cur.g.pop(); if (cur.g.length) segs.push(cur); } cur = null; };
        for (const g of r.l) {
          const z = g.st.size, blank = !g.u.trim(); if (cur) { const p = cur.g[cur.g.length - 1]; if (!blank && p.u === g.u && g.s - p.s < 0.12 * z && g.s - p.s >= 0) { cur.twin.push(g); continue; } } // the same letter drawn twice to look bold
          const gap = g.s - end; if (cur && (gap > 1.05 * z || (gap > 0.35 * z && !blank && /^\s*([^\p{L}\p{N}\s]|\(?[\p{L}\p{N}]{1,3}[.)])\s*$/u.test(cur.g.map((x) => x.u).join(''))) || gap < -0.9 * z || (blank && ++blanks > 3) || Math.abs(z / cur.g[0].st.size - 1) > 0.6)) flush(); if (!blank) blanks = 0; if (!cur) { if (blank) continue; cur = { g: [], twin: [], t: g.t }; }
          else if (gap > 0.17 * z && !blank && cur.g[cur.g.length - 1].u.trim()) cur.g.push({ u: ' ', v: true, s: end, body: gap, st: cur.g[cur.g.length - 1].st }); cur.g.push(g); end = Math.max(g.s + g.body, g.s + g.adv);
        } flush();
      }
      for (const l of segs) { const real = l.g.filter((g) => !g.v), last = l.g[l.g.length - 1]; l.s0 = l.g[0].s; l.s1 = last.s + last.body; l.main = most(real, (g) => styleKey(g.st)); const s = real.find((g) => styleKey(g.st) === l.main).st; l.size = s.size; l.face = s.f.id; l.color = s.color; l.text = l.g.map((g) => g.u).join(''); const w = l.g.findIndex((g) => !g.u.trim()); l.word = (w < 0 ? last.s + last.body : l.g[w].s) - l.s0; }
      const pars = []; segs.sort((a, b) => b.t - a.t || a.s0 - b.s0);
      for (const l of segs) {
        let best = null; for (let i = pars.length - 1; i >= 0 && !best; i--) {
          const p = pars[i], z = p[p.length - 1], d = z.t - l.t; if (d > 2.2 * l.size + 40) break; if (/^[•▪◦‣●■–—]/.test(l.text) || Math.abs(z.size / l.size - 1) > 0.04 || z.face !== l.face || z.color !== l.color || d < 0.85 * l.size || d > 1.9 * l.size || z.text.length < 30) continue; if (p.length > 1 && Math.abs((p[p.length - 2].t - z.t) / d - 1) > 0.07) continue;
          const left = p.length > 1 ? p[1].s0 : null, near = 0.4 * l.size, lined = left == null ? Math.abs(z.s0 - l.s0) < 3.5 * l.size : Math.abs(left - l.s0) < near, middle = Math.abs((z.s0 + z.s1) / 2 - (l.s0 + l.s1) / 2) < near; if (!lined && !middle) continue;
          const right = Math.max(...segs.filter((x) => Math.abs(x.s0 - l.s0) < 3 * l.size && Math.abs(x.t - l.t) < 40 * l.size).map((x) => x.s1), z.s1); if (z.s1 + 0.2 * l.size + l.word < right - 0.3 * l.size) continue; if (segs.some((x) => x !== l && x !== z && x.t < z.t - 0.2 * l.size && x.t > l.t + 0.2 * l.size && x.s0 < l.s1 && x.s1 > l.s0)) continue; best = p;
        } if (best) best.push(l); else pars.push([l]);
      }
      for (const p of pars) res.push(block(p, th, view, segs));
    }
    return { list: res, total: page.total, scan };
  }
  function block(lines, th, view, segs) {
    const c = Math.cos(th), q = Math.sin(th), b = { lines, th, size: lines[0].size, styles: [] }, n = lines.length, mid = (l) => (l.s0 + l.s1) / 2, z = b.size, same = (f, l = lines) => l.every((x) => Math.abs(f(x) - f(l[0])) < 0.35 * z + 0.4);
    b.lead = n > 1 ? (lines[0].t - lines[n - 1].t) / (n - 1) : z * 1.2; b.left = Math.min(...(n > 1 ? lines.slice(1) : lines).map((l) => l.s0)); b.right = Math.max(...lines.map((l) => l.s1)); b.indent = lines[0].s0 - b.left;
    const corners = [[view[0], view[1]], [view[2], view[1]], [view[0], view[3]], [view[2], view[3]]].map(([x, y]) => x * c + y * q), lo = Math.min(...corners), hi = Math.max(...corners);
    if (n > 1) b.align = !same((l) => l.s0, lines.slice(1)) && same(mid) ? 'center' : !same((l) => l.s0, lines.slice(1)) && same((l) => l.s1) ? 'right' : (n > 2 ? same((l) => l.s1, lines.slice(0, -1)) : segs.filter((l) => Math.abs(l.s1 - lines[0].s1) < 0.5).length > 2) ? 'justify' : 'left';
    else { b.align = Math.abs(mid(lines[0]) - (lo + hi) / 2) < 1.5 && lines[0].s0 - lo > 0.14 * (hi - lo) ? 'center' : 'left'; b.indent = 0; }
    if (b.align === 'center' || b.align === 'right') { b.left = Math.min(...lines.map((l) => l.s0)); b.indent = 0; }
    const pad = Math.min(36, Math.max(6, b.left - lo)), next = Math.min(hi - pad, ...segs.filter((x) => !lines.includes(x) && x.s0 >= b.right && lines.some((l) => Math.abs(x.t - l.t) < z * 0.8)).map((x) => x.s0 - 0.6 * z)); b.limit = n > 1 ? b.right : Math.max(b.right, next); if (n === 1 && b.align === 'center') { const m = mid(lines[0]), h = Math.max(b.right - m, Math.min(m - lo, hi - m) - pad); b.left = m - h; b.limit = m + h; }
    const keys = new Map(); b.chars = []; b.starts = []; lines.forEach((l, i) => {
      b.starts.push(b.chars.length); let g = l.g; const last = g[g.length - 1], nx = lines[i + 1], soft = nx && last.u === '-' && g.length > 2 && /\p{L}/u.test(g[g.length - 2].u) && /^\p{Ll}/u.test(nx.g[0].u); if (soft) g = g.slice(0, -1);
      for (const x of g) { const k = styleKey(x.st); if (!keys.has(k)) { keys.set(k, b.styles.length); b.styles.push(x.st); } x.sk = keys.get(k); for (const ch of x.u) b.chars.push([ch, x.sk]); } const sk = (g[g.length - 1] || last).sk || 0; if (soft) b.chars.push(['\u00ad', sk]); else if (nx) b.chars.push([' ', sk]);
    });
    b.text = b.chars.map((x) => x[0]).join(''); b.main = Math.max(0, b.styles.findIndex((s) => styleKey(s) === lines[0].main)); b.locked = b.styles.some((s) => s.f.op == null);
    const top = lines[0].t + 0.95 * z, low = lines[n - 1].t - 0.28 * z, s0 = Math.min(...lines.map((l) => l.s0)), w = b.right - s0, sm = s0 + w / 2, tm = (top + low) / 2; b.box = { x: sm * c - tm * q - view[0], y: view[3] - (sm * q + tm * c), w, h: top - low, a: -th * 180 / Math.PI };
    const gaps = lines.flatMap((l) => l.g.filter((g) => g.u === ' ').map((g) => g.body)).sort((x, y) => x - y); b.gap = gaps.length ? gaps[gaps.length >> 1] : 0.27 * z; return b;
  }
  const runs = (b) => { const out = []; for (const [ch, s] of b.chars) { const l = out[out.length - 1]; if (l && l.s === s) l.text += ch; else out.push({ s, text: ch }); } return out; };

  // ---- writing ----
  function letter(st, text, i, o, std) { // the longest piece that the font can write, or the same letter from a standard font
    const f = st.f; if (!o.font && !std) for (const n of [3, 2, 1]) {
      const u = text.substr(i, n); if (u.length < n || (n > 1 && !/^f[fil]+$/.test(u) && !f.seen.has(u))) continue; const seen = f.seen.get(u), code = seen ? seen[0] : f.unit ? f.map[u] : undefined; if (code == null) continue;
      if (!seen && u !== ' ' && !f.missing && f.has && f.has.size && !f.has.has(code)) continue; const w = seen ? seen[1] : f.widths[code] ?? f.def; if (!w && u !== ' ') continue; if (!w) break; return { u, n, w, hex: code.toString(16).padStart(f.unit === 1 || (!f.unit && code < 256) ? 2 : 4, '0') };
    }
    const u = std || String.fromCodePoint(text.codePointAt(i)), fam = o.font || f.fam, bold = o.font ? !!o.bold : f.bold, it = o.font ? !!o.italic : f.italic; if (u === ' ') return { u, n: 1, w: 0, gap: true };
    const w = stdWidth(fam, bold, it, u); return w ? { u, n: u.length, w, std: STD[fam][(bold ? 1 : 0) + (it ? 2 : 0)] } : { u, n: u.length, none: true };
  }
  const cutsOf = (glyphs) => { // [op, from, to, letters of that op, space to leave]
    const by = new Map(), out = []; for (const g of glyphs) if (!g.v) { if (!by.has(g.k)) by.set(g.k, []); by.get(g.k).push(g); } for (const [k, l] of by) { l.sort((a, b) => a.i - b.i); let c = null; for (const g of l) { if (c && c[2] === g.i) { c[2]++; c[4] -= g.skip; } else out.push(c = [k, g.i, g.i + 1, g.count, -g.skip]); } } return out; };
  function emit(list, b, o) { // letters with their place -> pieces that share the look
    const c = Math.cos(b.th), q = Math.sin(b.th), k = o.scale || 1, out = []; let cur = null, at = 0;
    for (const g of list) {
      if (g.gap) continue; const st = g.st, size = st.size * k, font = g.std || st.f.op, color = o.color || st.color, key = [font, size.toFixed(3), color, st.tr, st.al, st.mat].join(), x = g.s + (o.dx || 0), t = g.t + (o.dy || 0);
      if (!cur || cur.key !== key || Math.abs(cur.t - t) > 0.01) { cur = { key, t, put: { m: [...st.mat, x * c - t * q, x * q + t * c], tr: st.tr, lw: st.lw * k, color, op: st.al, font, size, items: [] } }; out.push(cur.put); at = x; }
      const d = x - at, it = cur.put.items; if (Math.abs(d) > 0.003 * size) { it.push(-d / (size * st.hs) * 1000); at = x; } const v = g.std ? g.u : g.hex; if (typeof it[it.length - 1] === 'string') it[it.length - 1] += v; else it.push(v); at += g.w / 1000 * size * st.hs;
    } return out;
  }
  const own = (g) => ({ st: g.st, s: g.s, t: g.t, w: g.w, u: g.u, gap: g.v, hex: g.v ? '' : g.code.toString(16).padStart(g.st.f.unit === 1 || (!g.st.f.unit && g.code < 256) ? 2 : 4, '0') });

  // new: [{ s: style, text }]; o: { size, color, align, font, bold, italic } only what changes. -> { cut, put, other: letters from a standard font, none: letters left out, more: extra lines }
  function change(b, list, o = {}) {
    const chars = []; for (const r of list) for (let i = 0; i < r.text.length; i++) chars.push([r.text[i], b.styles[r.s] ? r.s : b.main]); while (chars.length && /\s/.test(chars[chars.length - 1][0])) chars.pop(); const text = chars.map((x) => x[0]).join('').replace(/\u00a0/g, ' '), k = o.size ? o.size / b.styles[b.main].size : 1, align = o.align || b.align, restyle = Math.abs(k - 1) > 1e-3 || o.color || (o.align && o.align !== b.align) || o.font, look = Object.assign({}, o, { scale: k });
    let from = 0; if (!restyle) { let same = 0; while (same < text.length && same < b.chars.length && text[same] === b.chars[same][0] && chars[same][1] === b.chars[same][1]) same++; if (same === text.length && same === b.chars.length) return null; while (from + 1 < b.lines.length) { const s = b.starts[from + 1], w = /[\s\u00ad]/.exec(b.text.slice(s)); if (same < (w ? s + w.index + 1 : b.chars.length + 1)) break; from++; } }
    const other = new Set(), none = new Set(), words = []; let w = null; const add = (x) => { if (!w) words.push(w = { l: [], w: 0 }); w.l.push(x); w.w += x.a; }, whole = () => { for (const y of words) if (y.l && y.l.some((g) => g.std) && y.l.some((g) => !g.std)) { const l = y.l.flatMap((g) => (g.std ? [g] : [...g.u].map((u) => { const h = letter(g.st, u, 0, o, u); return h.none ? null : { ...h, st: g.st, a: wide(h, g.st) }; }))); if (l.includes(null)) continue; y.l = l; y.w = l.reduce((n, g) => n + g.a, 0); } }; // a word is never half in one font and half in another
    const wide = (g, st) => (g.gap ? b.gap * k : g.w / 1000 * st.size * k * st.hs + (align === 'justify' ? 0 : st.tc * k + (g.u === ' ' ? st.tw * k : 0)));
    for (let i = b.starts[from] || 0; i < text.length;) {
      const st = b.styles[chars[i][1]], ch = text[i]; if (ch === '\n') { words.push({ nl: true }); w = null; i++; continue; } if (ch === '\u00ad') { if (w) { const h = letter(st, '-', 0, o); w.soft = h.none ? null : { ...h, st, a: wide(h, st) }; } w = null; i++; continue; }
      let g = letter(st, text, i, o); if (g.none) { const alt = { '\t': ' ', '′': "'", '‐': '-', '‑': '-', '−': '-' }[g.u]; if (alt) g = Object.assign(letter(st, alt, 0, o), { n: 1 }); else { none.add(g.u); i += g.n; continue; } } if (g.std && !o.font) other.add(g.u); const x = { ...g, st, a: wide(g, st) }; i += g.n;
      if (g.u === ' ') { words.push({ sp: x }); w = null; } else { add(x); if (ch === '-' && w.l.length > 1) w = null; }
    }
    whole(); const lines = []; let line = { l: [], w: 0 }, sp = []; const room = (i) => (b.limit - b.left - (i === 0 && align !== 'center' && align !== 'right' ? b.indent : 0)) * 1.002 + 0.05, close = (hard) => { line.hard = hard; lines.push(line); line = { l: [], w: 0 }; sp = []; };
    for (const x of words) { if (x.nl) { close(true); continue; } if (x.sp) { sp.push(x.sp); continue; } const gap = sp.reduce((n, y) => n + y.a, 0), tail = x.soft ? 0 : 0; if (line.l.length && line.w + gap + x.w + tail > room(from + lines.length)) { if (!sp.length && line.soft) { line.l.push(line.soft); line.w += line.soft.a; } close(false); } else if (line.l.length || line.first) { line.l.push(...sp); line.w += gap; } else if (sp.length && !lines.length && from === 0) { line.l.push(...sp); line.w += gap; } line.l.push(...x.l); line.w += x.w; line.soft = x.soft; sp = []; }
    close(true); while (lines.length && !lines[lines.length - 1].l.length) lines.pop();
    const done = [], base = (i) => (k === 1 && b.lines[i] ? b.lines[i].t : k === 1 ? b.lines[b.lines.length - 1].t - (i - b.lines.length + 1) * b.lead : b.lines[0].t - i * b.lead * k);
    lines.forEach((l, j) => { const i = from + j, full = b.limit - b.left, ind = i === 0 && (align === 'left' || align === 'justify') ? b.indent : 0; let s = align === 'center' ? b.left + (full - l.w) / 2 : align === 'right' ? b.limit - l.w : b.left + ind, extra = 0; if (align === 'justify' && !l.hard) { const n = l.l.filter((g) => g.u === ' ').length, d = (full - ind - l.w) / n; if (n && d < 1.5 * b.size * k && d > -0.1 * b.size) extra = d; } for (const g of l.l) { done.push({ ...g, s, t: base(i) }); s += g.a + (g.u === ' ' ? extra : 0); } });
    const old = b.lines.slice(from); return { cut: cutsOf(old.flatMap((l) => [...l.g, ...l.twin])), put: emit(done, b, look), other: [...other], none: [...none], more: from + lines.length - b.lines.length };
  }
  const shift = (b, dx, dy) => { const c = Math.cos(b.th), q = Math.sin(b.th), all = b.lines.flatMap((l) => [...l.g, ...l.twin]); return { cut: cutsOf(all), put: emit(b.lines.flatMap((l) => l.g.map(own)), b, { dx: dx * c + dy * q, dy: -dx * q + dy * c }), other: [], none: [], more: 0 }; };
  const gone = (b) => ({ cut: cutsOf(b.lines.flatMap((l) => [...l.g, ...l.twin])), put: [], other: [], none: [], more: 0 });
  const edit = (page, list) => ({ id: root.PdfCore.uid(), total: page.total, cut: list.flatMap((x) => x.cut), put: list.flatMap((x) => x.put) });

  function swap(b, word, by, whole, exact) { // find and replace inside a paragraph -> the new pieces, or null
    const esc = word.replace(/[.*+?^${}()|[\]\\]/g, '\\$&').replace(/\s+/g, '\\s+'), re = new RegExp(whole ? `(?<![\\p{L}\\p{N}_])${esc}(?![\\p{L}\\p{N}_])` : esc, exact ? 'gu' : 'giu'), flat = [], at = []; b.chars.forEach(([c], i) => { if (c !== '\u00ad') { flat.push(c); at.push(i); } });
    const s = flat.join(''), out = []; let from = 0, n = 0; for (const m of s.matchAll(re)) { const a = at[m.index], z = at[m.index + m[0].length - 1] + 1; for (let i = from; i < a; i++) out.push({ s: b.chars[i][1], text: b.chars[i][0] }); out.push({ s: b.chars[a][1], text: by }); from = z; n++; } if (!n) return null; for (let i = from; i < b.chars.length; i++) out.push({ s: b.chars[i][1], text: b.chars[i][0] }); return { n, runs: out };
  }
  // A copy of an embedded font whose table of letters says exactly what the font can write: pdf.js moves the letters elsewhere.
  function retable(data, f) {
    const v = new DataView(data.buffer, data.byteOffset, data.byteLength), n = v.getUint16(4), at = {}; for (let i = 0; i < n; i++) { const o = 12 + i * 16; at[String.fromCharCode(...data.subarray(o, o + 4))] = [v.getUint32(o + 8), v.getUint32(o + 12), o]; } if (!at.cmap || !f.has) return null;
    const c = at.cmap[0], glyph = new Map(); for (let i = 0; i < v.getUint16(c + 2); i++) { const s = c + v.getUint32(c + 4 + i * 8 + 4), k = v.getUint16(s); if (k === 12) { for (let g = 0; g < v.getUint32(s + 12); g++) { const o = s + 16 + g * 12, a = v.getUint32(o), z = v.getUint32(o + 4), d = v.getUint32(o + 8); for (let u = a; u <= z && u - a < 70000; u++) glyph.set(u, d + u - a); } } else if (k === 4) { const m = v.getUint16(s + 6) / 2; for (let g = 0; g < m; g++) { const z = v.getUint16(s + 14 + g * 2), a = v.getUint16(s + 16 + m * 2 + g * 2), d = v.getUint16(s + 16 + m * 4 + g * 2), ro = s + 16 + m * 6 + g * 2, r = v.getUint16(ro); for (let u = a; u <= z && u < 0xffff; u++) { const id = r ? v.getUint16(ro + r + (u - a) * 2) : u; if (id || !r) glyph.set(u, (id + d) & 0xffff); } } } }
    const list = []; for (const [u, code] of [...Object.entries(f.map), ...[...f.seen].map(([k, x]) => [k, x[0]])]) { if ([...u].length !== 1) continue; const ch = f.has.get(code), g = ch && glyph.get(typeof ch === 'number' ? ch : ch.codePointAt(0)); if (g) list.push([u.codePointAt(0), g]); } const uniq = [...new Map(list)].sort((a, b) => a[0] - b[0]); if (!uniq.length) return null; if (!uniq.some((x) => x[0] === 32) && glyph.has(32)) uniq.unshift([32, glyph.get(32)]);
    const size = 12 + 16 + uniq.length * 12, start = (data.length + 3) & ~3, out = new Uint8Array(start + ((size + 3) & ~3)); out.set(data); const w = new DataView(out.buffer); w.setUint16(start + 2, 1); w.setUint16(start + 4, 3); w.setUint16(start + 6, 10); w.setUint32(start + 8, 12); const t = start + 12; w.setUint16(t, 12); w.setUint32(t + 4, 16 + uniq.length * 12); w.setUint32(t + 12, uniq.length); uniq.forEach(([u, g], i) => { const o = t + 16 + i * 12; w.setUint32(o, u); w.setUint32(o + 4, u); w.setUint32(o + 8, g); });
    let sum = 0; for (let i = start; i < out.length; i += 4) sum = (sum + w.getUint32(i)) >>> 0; const e = at.cmap[2]; w.setUint32(e + 4, sum); w.setUint32(e + 8, start); w.setUint32(e + 12, size); return out;
  }
  root.PdfBlocks = { retable, read, blocks, runs, change, shift, gone, edit, swap };
}(globalThis));
