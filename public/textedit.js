// Vault PDF Studio: changes the text already on a page. The old letters are taken out of the page content, not covered,
// and the new ones are written with the font of the document. Used by engine.js.
//   An edit is { id, total, cut: [[op, from, to, count, skip]], put: [{ m, tr, lw, color, op, font, size, items }] }
//   op: number of the instruction that shows text, counted as the page is drawn (also inside form objects)
(function (root) {
  'use strict';
  const N = (s) => root.PDFLib.PDFName.of(s), bad = () => Object.assign(new Error('edit'), { code: 'edit' });
  const dictOf = (o) => (o instanceof root.PDFLib.PDFDict ? o : o && o.dict instanceof root.PDFLib.PDFDict ? o.dict : null);
  const latin = (b) => { let s = ''; for (let i = 0; i < b.length; i += 8192) s += String.fromCharCode(...b.subarray(i, i + 8192)); return s; };
  const raw = (s) => { const b = new Uint8Array(s.length); for (let i = 0; i < s.length; i++) b[i] = s.charCodeAt(i); return b; };
  const bytesOf = (o) => (o instanceof root.PDFLib.PDFRawStream ? root.PDFLib.decodePDFRawStream(o).decode() : o.getContents());
  const fix = (n) => { const s = (Math.round(n * 1e5) / 1e5).toString(); return s.includes('e') ? '0' : s; };

  // ---- reading the instructions of a page ----
  const WS = /[\x00\t\n\f\r ]/, END = /[\x00\t\n\f\r ()<>[\]{}/%]/;
  function* tokens(s) { // { k: kind, a, z, v }
    let i = 0; const n = s.length;
    while (i < n) {
      const c = s[i]; if (WS.test(c)) { i++; continue; }
      if (c === '%') { while (i < n && s[i] !== '\n' && s[i] !== '\r') i++; continue; }
      const a = i;
      if (c === '(') { let d = 1, v = ''; i++; while (i < n && d) { const x = s[i++]; if (x === '\\') { const y = s[i++]; const o = /^[0-7]{1,3}/.exec(s.slice(i - 1, i + 2)); if (o) { v += String.fromCharCode(parseInt(o[0], 8) & 255); i += o[0].length - 1; } else if (y === '\r') { if (s[i] === '\n') i++; } else if (y !== '\n') v += { n: '\n', r: '\r', t: '\t', b: '\b', f: '\f' }[y] || y; } else if (x === '(') { d++; v += x; } else if (x === ')') { if (--d) v += x; } else if (x === '\r') { if (s[i] === '\n') i++; v += '\n'; } else v += x; } yield { k: 'str', a, z: i, v }; continue; }
      if (c === '<' && s[i + 1] === '<') { i += 2; yield { k: '<<', a, z: i }; continue; }
      if (c === '>' && s[i + 1] === '>') { i += 2; yield { k: '>>', a, z: i }; continue; }
      if (c === '<') { const e = s.indexOf('>', i); i = e < 0 ? n : e + 1; let h = s.slice(a + 1, i - 1).replace(/[^\da-f]/gi, ''); if (h.length % 2) h += '0'; let v = ''; for (let j = 0; j < h.length; j += 2) v += String.fromCharCode(parseInt(h.slice(j, j + 2), 16)); yield { k: 'str', a, z: i, v }; continue; }
      if (c === '[' || c === ']') { i++; yield { k: c, a, z: i }; continue; }
      if (c === '/') { i++; while (i < n && !END.test(s[i])) i++; yield { k: 'name', a, z: i, v: s.slice(a + 1, i).replace(/#([\da-f]{2})/gi, (_, h) => String.fromCharCode(parseInt(h, 16))) }; continue; }
      if (/[)>{}]/.test(c)) { i++; continue; }
      while (i < n && !END.test(s[i])) i++; const w = s.slice(a, i);
      if (/^[+-]*\d*\.?\d*(-\d*)?$/.test(w) && /\d/.test(w)) { yield { k: 'num', a, z: i, v: parseFloat(w.replace(/^[+-]*(?=[+-])/, '')) || 0 }; continue; }
      if (w === 'ID') { // picture written inside the content: its bytes are not instructions
        const re = /[\x00\t\n\f\r ]EI(?=[\x00\t\n\f\r ]|$)/g; re.lastIndex = i; let m; do m = re.exec(s); while (m && /[^\x00\t\n\f\r\x20-\x7e]/.test(s.slice(m.index + 3, m.index + 13))); i = m ? m.index + 3 : n; yield { k: 'op', a, z: i, v: 'BI' }; continue;
      }
      yield { k: 'op', a, z: i, v: w };
    }
  }

  // Goes through a page as it is drawn. on(op) may return the text that replaces the instruction.
  function walk(ctx, page, on) {
    const P = root.PDFLib; let count = 0;
    const sub = (res, kind) => { const d = res && res.lookup(N(kind)); return dictOf(d); };
    function run(s, res, font, deep) { // -> { text, changed, res, open }
      const out = []; let last = 0, args = [], st = { font }, changed = false, own = res; const stack = [], marks = [];
      const swap = (a, z, t) => { out.push(s.slice(last, a), t); last = z; changed = true; };
      for (const t of tokens(s)) {
        if (t.k !== 'op') { args.push(t); if (args.length > 60000) args = []; continue; }
        const v = t.v, a = args.length ? args[0].a : t.a;
        if (v === 'q') stack.push({ ...st }); else if (v === 'Q') { if (stack.length) st = stack.pop(); }
        else if (v === 'Tf') { const nm = args.find((x) => x.k === 'name'), f = nm && sub(res, 'Font'); st.font = f ? f.get(N(nm.v)) || null : null; }
        else if (v === 'gs') { const nm = args.find((x) => x.k === 'name'), g = nm && sub(res, 'ExtGState'), d = g && dictOf(g.lookup(N(nm.v))), f = d && d.lookup(N('Font')); if (f instanceof P.PDFArray) st.font = f.get(0); }
        else if (v === 'BDC' || v === 'BMC') marks.push({ a, z: t.z, args: args.slice(), text: s.slice(a, t.z) }); else if (v === 'EMC') marks.pop();
        else if (v === 'Tj' || v === 'TJ' || v === "'" || v === '"') {
          const r = on({ k: count++, op: v, args, font: st.font });
          if (r != null) {
            for (const m of marks) if (!m.done) { m.done = true; const d = m.args.findIndex((x) => x.k === '<<'); if (d >= 0 && /ActualText|\/Alt\b|\/E\b/.test(m.text)) m.strip = true; else if (d < 0 && m.args[1]) { const pr = sub(res, 'Properties'), o = pr && dictOf(pr.lookup(N(m.args[1].v))); if (o) for (const k of ['ActualText', 'Alt', 'E']) o.delete(N(k)); } }
            swap(a, t.z, r); if (marks.some((m) => m.strip && !m.gone)) for (const m of marks) if (m.strip && !m.gone) { m.gone = true; strips.push([s, m]); }
          }
        } else if (v === 'Do' && deep < 12) {
          const nm = args.find((x) => x.k === 'name'), x = nm && sub(res, 'XObject'), o = x && x.lookup(N(nm.v)), d = o && dictOf(o);
          if (d && d !== o && String(d.lookup(N('Subtype'))) === '/Form') {
            const mine = dictOf(d.lookup(N('Resources'))), r = run(latin(bytesOf(o)), mine || res, st.font, deep + 1);
            if (r.changed) { // a copy, because the same object may be used elsewhere
              const nd = ctx.obj({}); for (const [k, w] of d.entries()) if (!['Filter', 'DecodeParms', 'Length', 'Metadata', 'PieceInfo', 'LastModified'].includes(k.decodeText())) nd.set(k, w); if (r.res !== (mine || res)) nd.set(N('Resources'), r.res);
              const z = ctx.flateStream(raw(r.text)); for (const [k, w] of nd.entries()) z.dict.set(k, w); const ref = ctx.register(z), name = 'VPx' + root.PdfCore.uid();
              if (own === res) own = copy(ctx, res); const xo = copy(ctx, sub(own, 'XObject')); xo.set(N(name), ref); own.set(N('XObject'), xo); swap(a, t.z, `/${name} Do`);
            }
          }
        }
        args = [];
      }
      out.push(s.slice(last)); let text = out.join('');
      for (const [src, m] of strips) if (src === s) { const clean = m.text.replace(/\/(ActualText|Alt|E)\s*(\((?:\\[\s\S]|[^\\()]|\((?:\\[\s\S]|[^\\()])*\))*\)|<[^<>]*>)/g, ''); text = text.split(m.text).join(clean); }
      return { text, changed, res: own, open: stack.length };
    }
    const strips = [], list = page.node.lookup(N('Contents')), parts = list instanceof P.PDFArray ? list.asArray().map((x) => ctx.lookup(x)) : list ? [list] : [];
    let res; for (let n = page.node, i = 0; n && i < 40 && !res; i++, n = dictOf(n.lookup(N('Parent')))) res = dictOf(n.lookup(N('Resources'))); res = res || ctx.obj({});
    const r = run(parts.map((x) => latin(bytesOf(x))).join('\n'), res, null, 0); return Object.assign(r, { count, was: res });
  }
  function copy(ctx, d) { const n = ctx.obj({}); if (d) for (const [k, v] of d.entries()) n.set(k, v); return n; }

  // ---- which letters a font can write ----
  const HIGH = { win: '€\u0081‚ƒ„…†‡ˆ‰Š‹Œ\u008dŽ\u008f\u0090‘’“”•–—˜™š›œ\u009džŸ', mac: 'ÄÅÇÉÑÖÜáàâäãåçéèêëíìîïñóòôöõúùûü†°¢£§•¶ß®©™´¨≠ÆØ∞±≤≥¥µ∂∑∏π∫ªºΩæø¿¡¬√ƒ≈∆«»…\u00a0ÀÃÕŒœ–—“”‘’÷◊ÿŸ⁄€‹›ﬁﬂ‡·‚„‰ÂÊÁËÈÍÎÏÌÓÔ\uf8ffÒÚÛÙıˆ˜¯˘˙˚¸˝˛ˇ' };
  const NAMES = 'space  exclam ! quotedbl " numbersign # dollar $ percent % ampersand & quotesingle \' parenleft ( parenright ) asterisk * plus + comma , hyphen - period . slash / colon : semicolon ; less < equal = greater > question ? at @ bracketleft [ backslash \\ bracketright ] asciicircum ^ underscore _ grave ` braceleft { bar | braceright } asciitilde ~ zero 0 one 1 two 2 three 3 four 4 five 5 six 6 seven 7 eight 8 nine 9 Euro € quoteleft ‘ quoteright ’ quotedblleft “ quotedblright ” quotesinglbase ‚ quotedblbase „ bullet • endash – emdash — ellipsis … trademark ™ fi fi fl fl ff ff ffi ffi ffl ffl degree ° section § copyright © registered ® guillemotleft « guillemotright » guilsinglleft ‹ guilsinglright › germandbls ß ae æ AE Æ oe œ OE Œ oslash ø Oslash Ø dotlessi ı sterling £ yen ¥ cent ¢ plusminus ± multiply × divide ÷ mu µ onesuperior ¹ twosuperior ² threesuperior ³ ordfeminine ª ordmasculine º periodcentered · exclamdown ¡ questiondown ¿ minus − paragraph ¶ dagger † daggerdbl ‡ onehalf ½ onequarter ¼ threequarters ¾ logicalnot ¬ macron ¯ acute ´ dieresis ¨ cedilla ¸'.split(' ');
  const NAME = {}; NAMES.splice(1, 1, ' '); for (let i = 0; i + 1 < NAMES.length; i += 2) NAME[NAMES[i]] = NAMES[i + 1];
  const MARK = { grave: '\u0300', acute: '\u0301', circumflex: '\u0302', tilde: '\u0303', dieresis: '\u0308', ring: '\u030a', caron: '\u030c', cedilla: '\u0327', ogonek: '\u0328', macron: '\u0304', breve: '\u0306', dotaccent: '\u0307', hungarumlaut: '\u030b' };
  const letter = (n) => { if (NAME[n]) return NAME[n]; if (/^[A-Za-z]$/.test(n)) return n; let m = /^uni([\dA-F]{4})$/.exec(n) || /^u([\dA-F]{4,6})$/.exec(n); if (m) return String.fromCodePoint(parseInt(m[1], 16)); m = /^([A-Za-z])([a-z]+)$/.exec(n); return m && MARK[m[2]] ? (m[1] + MARK[m[2]]).normalize('NFC') : ''; };
  const plain = (s) => s.replace(/[\ufb00-\ufb06]/g, (c) => c.normalize('NFKC')).replace(/\u00a0/g, ' ').replace(/\u00ad/g, '-');
  function charset(font) { // { unit: bytes for each letter, map: { letter: code } }
    const P = root.PDFLib, map = {}, type = String(font.lookup(N('Subtype'))), wide = type === '/Type0', add = (c, u) => { u = plain(u); if (u && !/[\u0000-\u001f\ufffd]/.test(u) && !(u in map)) map[u] = c; };
    let unit = wide ? 2 : 1; const tu = font.lookup(N('ToUnicode'));
    if (tu && dictOf(tu)) try {
      const s = latin(bytesOf(tu)), uni = (h) => { let r = ''; for (let i = 0; i + 3 < h.length; i += 4) r += String.fromCharCode(parseInt(h.slice(i, i + 4), 16)); return r; };
      for (const b of s.matchAll(/beginbfchar([\s\S]*?)endbfchar/g)) for (const m of b[1].matchAll(/<([\da-fA-F\s]+)>\s*<([\da-fA-F\s]*)>/g)) add(parseInt(m[1].replace(/\s/g, ''), 16), uni(m[2].replace(/\s/g, '')));
      for (const b of s.matchAll(/beginbfrange([\s\S]*?)endbfrange/g)) for (const m of b[1].matchAll(/<([\da-fA-F]+)>\s*<([\da-fA-F]+)>\s*(?:<([\da-fA-F]+)>|\[([^\]]*)\])/g)) { const a = parseInt(m[1], 16), z = Math.min(parseInt(m[2], 16), a + 65535); if (m[4] != null) [...m[4].matchAll(/<([\da-fA-F]*)>/g)].forEach((x, i) => add(a + i, uni(x[1]))); else { const u = uni(m[3]); for (let c = a; c <= z; c++) add(c, u.slice(0, -1) + String.fromCharCode(u.charCodeAt(u.length - 1) + c - a)); } }
    } catch { /* damaged table: the letters seen on the page are enough */ }
    if (!wide && type !== '/Type3') {
      const e = font.lookup(N('Encoding')), d = dictOf(e), base = String(d ? d.lookup(N('BaseEncoding')) || '' : e || ''), fd = dictOf(font.lookup(N('FontDescriptor'))), symbolic = fd && Number(String(fd.lookup(N('Flags')) || 0)) & 4, own = {};
      if (d) { const df = d.lookup(N('Differences')); let c = 0; if (df instanceof P.PDFArray) for (let i = 0; i < df.size(); i++) { const x = df.lookup(i); if (x instanceof P.PDFNumber) c = x.asNumber(); else if (x instanceof P.PDFName) { own[c] = letter(x.decodeText()); c++; } } }
      const type1 = String(font.lookup(N('BaseFont'))); if (base || !symbolic) if (!/Symbol|Dingbats/.test(type1)) { for (let c = 32; c < 127; c++) if (!(c in own)) own[c] = String.fromCharCode(c); if (/Mac/.test(base)) [...HIGH.mac].forEach((x, i) => { if (!(128 + i in own)) own[128 + i] = x; }); else if (/WinAnsi/.test(base)) { [...HIGH.win].forEach((x, i) => { if (!(128 + i in own)) own[128 + i] = x; }); for (let c = 161; c < 256; c++) if (!(c in own)) own[c] = String.fromCharCode(c); } }
      for (const [c, u] of Object.entries(own)) if (u) add(Number(c), u);
    } else if (wide && !/^\/Identity-H$/.test(String(font.lookup(N('Encoding')) || ''))) unit = 0; // other tables: only the letters already seen
    return { unit, map };
  }
  // what the page needs to know before changing its text: the font of every instruction and what it can write
  function look(doc, page) {
    const fonts = [], at = new Map(), ops = []; walk(doc.context, page, (o) => { const key = o.font ? String(o.font) : ''; if (!at.has(key)) { at.set(key, fonts.length); const d = o.font && dictOf(doc.context.lookup(o.font)); let c = null; try { c = d && charset(d); } catch { c = null; } fonts.push(c || { unit: 0, map: {} }); } ops.push(at.get(key)); return null; });
    return { ops, fonts };
  }

  const hex = (s) => { let h = ''; for (let i = 0; i < s.length; i++) h += s.charCodeAt(i).toString(16).padStart(2, '0'); return `<${h}>`; };
  // the letters go away, the space they took stays: what follows on the same line does not move
  function without(o, cuts) {
    const strs = o.args.filter((x) => x.k === 'str'), len = strs.reduce((n, x) => n + x.v.length, 0), count = cuts[0][3], unit = count ? len / count : 1; if (unit !== 1 && unit !== 2) throw bad();
    let n = 0; const body = []; let list = o.op === 'TJ' ? o.args.filter((x) => x.k === 'str' || x.k === 'num') : strs.slice(-1);
    for (const x of list) {
      if (x.k === 'num') { body.push(fix(x.v)); continue; } let keep = '';
      for (let i = 0; i < x.v.length; i += unit, n++) { const c = cuts.find((q) => n >= q[1] && n < q[2]); if (!c) { keep += x.v.slice(i, i + unit); continue; } if (keep) { body.push(hex(keep)); keep = ''; } if (n === c[1]) body.push(fix(c[4])); }
      if (keep) body.push(hex(keep));
    }
    const pre = o.op === "'" ? 'T* ' : o.op === '"' ? `${fix(o.args[0].v)} Tw ${fix(o.args[1].v)} Tc T* ` : ''; return `${pre}[${body.join(' ')}] TJ`;
  }
  async function apply(doc, page, edits) {
    const P = root.PDFLib, ctx = doc.context;
    for (const e of edits) {
      const cuts = new Map(); for (const c of e.cut) { if (!cuts.has(c[0])) cuts.set(c[0], []); cuts.get(c[0]).push(c); } const need = new Set(e.put.filter((p) => typeof p.font === 'number').map((p) => p.font)), fonts = {};
      const r = walk(ctx, page, (o) => { if (need.has(o.k)) fonts[o.k] = o.font; const c = cuts.get(o.k); return c ? without(o, c) : null; }); if (r.count !== e.total) throw bad();
      const res = copy(ctx, r.res), fd = copy(ctx, dictOf(res.lookup(N('Font')))), gs = copy(ctx, dictOf(res.lookup(N('ExtGState')))), names = new Map(), out = [];
      const name = (dict, ref, pre) => { const key = pre + String(ref); if (!names.has(key)) { const n = pre + root.PdfCore.uid(); names.set(key, n); dict.set(N(n), ref); } return names.get(key); };
      for (const p of e.put) {
        let f, body; if (typeof p.font === 'number') { f = fonts[p.font]; if (!f) throw bad(); body = p.items.map((x) => (typeof x === 'number' ? fix(x) : `<${x.replace(/[^\da-f]/gi, '')}>`)); } else { if (!Object.values(P.StandardFonts).includes(p.font)) throw bad(); const s = await doc.embedFont(p.font); f = s.ref; body = p.items.map((x) => (typeof x === 'number' ? fix(x) : s.encodeText(x).toString())); }
        const c = /^#([\da-f]{2})([\da-f]{2})([\da-f]{2})$/i.exec(p.color || '#000000') || [0, '00', '00', '00'], rgb = c.slice(1).map((x) => fix(parseInt(x, 16) / 255)).join(' '), op = p.op == null ? 1 : p.op;
        out.push(`${op < 1 ? `/${name(gs, ctx.register(ctx.obj({ Type: 'ExtGState', ca: op, CA: op })), 'VPg')} gs ` : ''}BT ${rgb} rg ${p.tr === 2 ? `${rgb} RG ${fix(p.lw || 0.3)} w 2 Tr ` : '0 Tr '}/${name(fd, f, 'VPf')} ${fix(p.size)} Tf ${p.m.map(fix).join(' ')} Tm [${body.join(' ')}] TJ ET`);
      }
      res.set(N('Font'), fd); res.set(N('ExtGState'), gs); page.node.set(N('Resources'), res);
      page.node.set(N('Contents'), ctx.register(ctx.flateStream(raw(`q\n${r.text}\n${'Q '.repeat(r.open)}Q\n${out.map((x) => `q ${x} Q`).join('\n')}\n`))));
    }
    await doc.flush();
    for (const [, x] of ctx.enumerateIndirectObjects()) { const d = dictOf(x); if (d && String(d.lookup(N('Type')) || '') === '/StructElem') for (const k of ['ActualText', 'Alt', 'E']) d.delete(N(k)); } // the spoken description could still tell the old words
  }
  root.PdfText = { look, apply, tokens };
}(globalThis));
