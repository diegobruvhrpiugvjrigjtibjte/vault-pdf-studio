// Vault PDF Studio engine: everything that reads or writes a PDF. Runs in worker.js, one worker for each job.
//   qpdf    pages, encryption, lossless compression, repair       pdf-lib    drawing, metadata, pictures
(function (root) {
  'use strict';
  const C = root.PdfCore, N = (s) => root.PDFLib.PDFName.of(s);
  const fail = (code) => Object.assign(new Error(code), { code });
  const env = { qpdf: null, canvas: null }; // set by worker.js (and by the tests)

  // ---- qpdf ----
  async function open() {
    let n = 0; const m = await env.qpdf({ noInitialRun: true, print() {}, printErr() {} });
    const run = (args, soft) => { let code; try { code = m.callMain(args); } catch (e) { code = e && e.status != null ? e.status : 99; } if (soft) return code; if (code !== 0 && code !== 3) throw fail('damaged'); return code; };
    const put = (b) => { const f = `/f${++n}.pdf`; m.FS.writeFile(f, b); return f; }, take = (f) => { const b = m.FS.readFile(f); m.FS.unlink(f); return b; };
    return { run, put, take, fresh: () => `/f${++n}.pdf`, drop: (f) => { try { m.FS.unlink(f); } catch { /* already gone */ } } };
  }
  const load = (b) => root.PDFLib.PDFDocument.load(b, { updateMetadata: false, throwOnInvalidObject: false }).catch(() => { throw fail('damaged'); });
  const store = (d) => d.save({ useObjectStreams: true, updateFieldAppearances: false, addDefaultPage: false });

  // ---- opening: repairs what can be repaired and removes the password that the person typed ----
  async function prepare(bytes, password) {
    const raw = new TextDecoder('latin1').decode(bytes), old = Math.max(0, (raw.match(/startxref/g) || []).length - 1 - (/\/Linearized/.test(raw.slice(0, 2048)) ? 1 : 0)); // how many earlier versions are still inside
    const q = await open(), a = q.put(bytes), b = q.fresh(), pw = password ? ['--password=' + password] : [];
    const locked = /\/Encrypt\b/.test(raw); // the file always says in clear whether it is encrypted
    try { q.run([...pw, '--decrypt', a, b]); } catch (e) { throw locked ? fail('password') : e; }
    return { bytes: q.take(b), locked, old };
  }

  // ---- drawing ----
  const FACES = { sans: ['Helvetica', 'HelveticaBold'], serif: ['TimesRoman', 'TimesRomanBold'], mono: ['Courier', 'CourierBold'] };
  const LATIN = /^[\x20-\x7e\xa1-\xac\xae-\xff€‚ƒ„…†‡ˆ‰Š‹ŒŽ‘’“”•–—˜™š›œžŸ]*$/; // what the standard fonts can write: the library turns the rest into “?” without saying it
  const CSS = { sans: 'Helvetica, Arial, sans-serif', serif: '"Times New Roman", Times, serif', mono: '"Courier New", Courier, monospace' };
  const color = (h) => { const m = /^#([0-9a-f]{6})$/i.exec(h || ''), n = m ? parseInt(m[1], 16) : 0; return root.PDFLib.rgb((n >> 16) / 255, ((n >> 8) & 255) / 255, (n & 255) / 255); };
  async function painter(doc, assets) {
    const P = root.PDFLib, fonts = {}, pics = {};
    const font = async (it) => { const k = (FACES[it.font] || FACES.sans)[it.bold ? 1 : 0]; return fonts[k] || (fonts[k] = await doc.embedFont(P.StandardFonts[k])); };
    const pic = async (k, make) => pics[k] || (pics[k] = await make());
    const bytesPic = (b) => (b[0] === 0xff ? doc.embedJpg(C.cleanJpeg(b)) : doc.embedPng(b));
    async function draw(page, it) {
      const box = area(page), rad = -it.a * Math.PI / 180, cos = Math.cos(rad), sin = Math.sin(rad), cx = box.x + it.x, cy = box.y + box.h - it.y, op = it.op == null ? 1 : it.op;
      const at = (lx, ly) => ({ x: cx + lx * cos + ly * sin, y: cy + lx * sin - ly * cos }), rotate = P.degrees(-it.a); // local point: right, down from the centre
      if (it.t === 'text') {
        const f = await font(it), rows = String(it.text).split('\n'), lh = it.size * 1.2, plain = rows.every((r) => LATIN.test(r));
        if (!plain) { // letters outside the standard fonts: drawn as a sharp picture
          const key = JSON.stringify([it.text, it.size, it.font, it.bold, it.color, it.align, it.w]), im = await pic(key, async () => doc.embedPng(await textPicture(it))); page.drawImage(im, Object.assign(at(-it.w / 2, it.h / 2), { width: it.w, height: it.h, rotate, opacity: op })); return;
        }
        rows.forEach((r, k) => { if (!r) return; const w = f.widthOfTextAtSize(r, it.size), x = it.align === 'right' ? it.w / 2 - w : it.align === 'center' ? -w / 2 : -it.w / 2; page.drawText(r, Object.assign(at(x, -it.h / 2 + k * lh + it.size * 0.95), { size: it.size, font: f, color: color(it.color), rotate, opacity: op })); });
      } else if (it.t === 'image') { const b = assets[it.img]; if (!b) return; const im = await pic('i' + it.img, () => bytesPic(b)); page.drawImage(im, Object.assign(at(-it.w / 2, it.h / 2), { width: it.w, height: it.h, rotate, opacity: op })); }
      else if (it.t === 'mark') page.drawRectangle(Object.assign(at(-it.w / 2, it.h / 2), { width: it.w, height: it.h, rotate, color: color(it.color || '#ffe04d'), opacity: 1, blendMode: P.BlendMode.Multiply }));
      else if (it.t === 'link') { const url = C.link(it.url); if (!url) return; const c = [[-1, -1], [1, -1], [1, 1], [-1, 1]].map(([a, b]) => at(a * it.w / 2, b * it.h / 2)), xs = c.map((v) => v.x), ys = c.map((v) => v.y); page.node.addAnnot(doc.context.register(doc.context.obj({ Type: 'Annot', Subtype: 'Link', Rect: [Math.min(...xs), Math.min(...ys), Math.max(...xs), Math.max(...ys)], Border: [0, 0, 0], F: 4, A: { Type: 'Action', S: 'URI', URI: P.PDFString.of(url) } }))); }
      else if (['rect', 'oval', 'line', 'arrow', 'pen'].includes(it.t)) {
        const pt = (l) => { const o = []; for (let i = 0; i < l.length; i += 2) { const v = at(l[i], l[i + 1]); o.push(v.x, v.y); } return o; }, OP = { M: P.moveTo, L: P.lineTo, Q: P.appendQuadraticCurve, C: P.appendBezierCurve, Z: P.closePath };
        page.pushOperators(P.pushGraphicsState(), P.setStrokingColor(color(it.color)), P.setLineWidth(it.line || 2), P.setLineCap(it.t === 'rect' || it.t === 'oval' ? 0 : 1), P.setLineJoin(it.t === 'rect' ? 0 : 1), ...C.shape(it).map(([k, ...l]) => OP[k](...pt(l))), P.stroke(), P.popGraphicsState());
      }
    }
    return { draw, bytesPic };
  }
  async function textPicture(it) {
    const k = Math.min(6, Math.max(2, 1800 / Math.max(it.w, it.h))), cv = env.canvas(Math.ceil(it.w * k), Math.ceil(it.h * k)), x = cv.getContext('2d'); x.scale(k, k); x.font = `${it.bold ? 'bold ' : ''}${it.size}px ${CSS[it.font] || CSS.sans}`; x.fillStyle = it.color || '#000'; x.textAlign = it.align || 'left';
    String(it.text).split('\n').forEach((r, i) => x.fillText(r, it.align === 'right' ? it.w : it.align === 'center' ? it.w / 2 : 0, i * it.size * 1.2 + it.size * 0.95));
    return new Uint8Array(await (await cv.convertToBlob({ type: 'image/png' })).arrayBuffer());
  }
  function area(page) { // the visible part of the page
    const m = page.getMediaBox(), c = page.getCropBox(), x = Math.max(m.x, c.x), y = Math.max(m.y, c.y), w = Math.min(m.x + m.width, c.x + c.width) - x, h = Math.min(m.y + m.height, c.y + c.height) - y;
    return w > 0 && h > 0 ? { x, y, w, h } : { x: m.x, y: m.y, w: m.width, h: m.height };
  }

  // ---- what is hidden inside a PDF ----
  const str = (o) => { const P = root.PDFLib; try { return o instanceof P.PDFString || o instanceof P.PDFHexString ? o.decodeText() : o instanceof P.PDFName ? o.decodeText() : ''; } catch { return ''; } };
  const get = (d, k) => { try { return d.lookup(N(k)); } catch { return undefined; } };
  const dictOf = (o) => (o instanceof root.PDFLib.PDFDict ? o : o && o.dict instanceof root.PDFLib.PDFDict ? o.dict : null);
  function every(ctx, fn) { // every dictionary of the file, also those written inside another one
    const P = root.PDFLib, walk = (o, own, deep) => { const d = dictOf(o); if (d) { fn(d, own); if (deep < 30) for (const [, v] of d.entries()) if (v instanceof P.PDFDict || v instanceof P.PDFArray) walk(v, null, deep + 1); } else if (o instanceof P.PDFArray && deep < 30) for (let i = 0; i < o.size(); i++) { const v = o.get(i); if (v instanceof P.PDFDict || v instanceof P.PDFArray) walk(v, null, deep + 1); } };
    for (const [, o] of [...ctx.enumerateIndirectObjects()]) walk(o, o, 0);
  }
  const isJpeg = (d) => { const f = get(d, 'Filter'); return str(f) === 'DCTDecode' || (f instanceof root.PDFLib.PDFArray && f.size() === 1 && str(f.lookup(0)) === 'DCTDecode'); };
  const RISKY = ['JavaScript', 'Launch', 'SubmitForm', 'ImportData', 'GoToR', 'GoToE', 'Rendition', 'RichMediaExecute'];
  const deep = (d, k) => { for (let i = 0; d && i < 40; i++) { const v = get(d, k); if (v !== undefined) return v; d = dictOf(get(d, 'Parent')); } return undefined; }; // values that a form field takes from its parent

  async function inspect(bytes) {
    const P = root.PDFLib, doc = await load(bytes), cat = doc.catalog, r = { info: {}, xmp: [], authors: [], links: [], files: [], scripts: 0, actions: 0, photos: { all: 0, exif: 0, gps: 0, cameras: [] }, comments: 0, fields: 0, filled: 0, layers: 0, hiddenLayers: 0, signatures: 0, bookmarks: 0, id: !!doc.context.trailerInfo.ID };
    const info = dictOf(doc.context.lookup(doc.context.trailerInfo.Info)); if (info) for (const [k, v] of info.entries()) { const s = str(doc.context.lookup(v)); if (s.trim()) r.info[k.decodeText()] = s.slice(0, 200); }
    const seen = new Set();
    every(doc.context, (d, o) => {
      const type = str(get(d, 'Type')), sub = str(get(d, 'Subtype')), S = str(get(d, 'S'));
      if (type === 'Metadata' && o && o.contents) { try { const x = new TextDecoder().decode(P.decodePDFRawStream(o).decode()); for (const m of x.matchAll(/<(xmp:CreatorTool|pdf:Producer|xmpMM:DocumentID|xmpMM:InstanceID|photoshop:\w+|stEvt:softwareAgent|xmp:MetadataDate)>([^<]{1,160})</g)) if (r.xmp.length < 30 && !seen.has(m[1] + m[2])) { seen.add(m[1] + m[2]); r.xmp.push([m[1], m[2]]); } if (/<x:xmpmeta|<rdf:RDF/.test(x)) r.hasXmp = true; } catch { r.hasXmp = true; } }
      if (type === 'Filespec' || (d.has(N('EF')) && !type)) r.files.push(str(get(d, 'UF')) || str(get(d, 'F')) || '?');
      if (S === 'JavaScript') r.scripts++; else if (RISKY.includes(S)) r.actions++;
      if (S === 'URI') { const u = str(get(d, 'URI')); if (u && !r.links.includes(u) && r.links.length < 200) r.links.push(u.slice(0, 300)); }
      if (type === 'OCG') r.layers++;
      if (d.has(N('ByteRange'))) r.signatures++;
      if (sub === 'Image' && o && o.contents) { r.photos.all++; if (isJpeg(d)) { const e = C.exif(o.contents); if (e.any) r.photos.exif++; if (e.gps) r.photos.gps++; const c = [e.make, e.model].filter(Boolean).join(' '); if (c && !r.photos.cameras.includes(c)) r.photos.cameras.push(c); } }
    });
    for (const page of doc.getPages()) {
      const an = get(page.node, 'Annots'); if (!(an instanceof P.PDFArray)) continue;
      for (let i = 0; i < an.size(); i++) { let d; try { d = dictOf(an.lookup(i)); } catch { d = null; } if (!d) continue; const sub = str(get(d, 'Subtype'));
        if (sub === 'Link') { const a = dictOf(get(d, 'A')), u = a && str(get(a, 'URI')); if (u && !r.links.includes(u) && r.links.length < 200) r.links.push(u.slice(0, 300)); } else if (sub === 'Widget') { r.fields++; const v = deep(d, 'V'); if (str(v) && !['Off', ''].includes(str(v))) r.filled++; } else if (sub !== 'Popup') { r.comments++; const who = str(get(d, 'T')); if (who && !r.authors.includes(who)) r.authors.push(who); } }
    }
    const oc = dictOf(get(cat, 'OCProperties')), D = oc && dictOf(get(oc, 'D')), off = D && get(D, 'OFF'); if (off instanceof P.PDFArray) r.hiddenLayers = off.size();
    if (cat.has(N('Outlines'))) r.bookmarks = 1; r.files = [...new Set(r.files)]; r.pages = doc.getPageCount(); return r;
  }

  function clean(doc, o) {
    const P = root.PDFLib, cat = doc.catalog, ctx = doc.context, bad = (a) => { const d = dictOf(a); if (!d) return false; if (RISKY.includes(str(get(d, 'S')))) return true; const nx = get(d, 'Next'); if (nx) d.delete(N('Next')); return false; };
    if (o.info) {
      ctx.trailerInfo.Info = undefined; ctx.trailerInfo.ID = undefined; cat.delete(N('Metadata')); cat.delete(N('PieceInfo')); cat.delete(N('SpiderInfo'));
      for (const [ref, x] of [...ctx.enumerateIndirectObjects()]) { const d = dictOf(x); if (!d) continue; if (str(get(d, 'Type')) === 'Metadata') { ctx.delete(ref); continue; } if (d.has(N('Metadata'))) d.delete(N('Metadata')); if (d.has(N('PieceInfo'))) { d.delete(N('PieceInfo')); d.delete(N('LastModified')); } }
    }
    const names = dictOf(get(cat, 'Names'));
    if (o.js) { if (names) names.delete(N('JavaScript')); cat.delete(N('AA')); const oa = get(cat, 'OpenAction'); if (bad(oa)) cat.delete(N('OpenAction')); const af = dictOf(get(cat, 'AcroForm')); if (af) { af.delete(N('XFA')); af.delete(N('CO')); } every(ctx, (d) => { if (d.has(N('AA'))) d.delete(N('AA')); if (d.has(N('A')) && bad(get(d, 'A'))) d.delete(N('A')); }); }
    if (o.files) { if (names) names.delete(N('EmbeddedFiles')); cat.delete(N('AF')); cat.delete(N('Collection')); every(ctx, (d) => { if (d.has(N('AF'))) d.delete(N('AF')); }); }
    if (o.exif) for (const [ref, x] of [...ctx.enumerateIndirectObjects()]) { const d = dictOf(x); if (d && x.contents && isJpeg(d)) { const c = C.cleanJpeg(x.contents); if (c !== x.contents) { d.delete(N('Length')); ctx.assign(ref, P.PDFRawStream.of(d, c)); } } }
    for (const page of doc.getPages()) {
      if (o.info) page.node.delete(N('Thumb')); if (o.js) page.node.delete(N('AA'));
      const an = get(page.node, 'Annots'); if (!(an instanceof P.PDFArray)) continue; const keep = [];
      for (let i = 0; i < an.size(); i++) {
        let d; try { d = dictOf(an.lookup(i)); } catch { d = null; } if (!d) continue; const sub = str(get(d, 'Subtype')), web = sub === 'Link' && dictOf(get(d, 'A')) && str(get(dictOf(get(d, 'A')), 'S')) === 'URI';
        d.delete(N('Popup')); if (sub === 'Popup') continue; // in a merged file these windows still point to the original comment, with its author; readers make their own
        if (o.files && sub === 'FileAttachment') continue; if (o.links && web) continue; if (o.comments && sub !== 'Link' && sub !== 'Widget') continue; if (o.info) for (const k of sub === 'Widget' ? ['M'] : ['T', 'M', 'CreationDate', 'NM']) d.delete(N(k)); // who wrote a comment and when
        if (o.info) for (const k of ['M', 'CreationDate', 'NM']) d.delete(N(k)); if (o.js && d.has(N('A')) && bad(get(d, 'A'))) d.delete(N('A')); keep.push(an.get(i));
      }
      if (keep.length) page.node.set(N('Annots'), ctx.obj(keep)); else page.node.delete(N('Annots'));
    }
  }

  // ---- pictures inside the PDF made smaller; a picture is replaced only when the new one is lighter ----
  function pixels(o, d) { // RGB or grey pictures that are not JPEG
    const P = root.PDFLib, f = get(d, 'Filter'), one = f instanceof P.PDFArray ? (f.size() === 1 ? f.lookup(0) : null) : f; if (str(one) !== 'FlateDecode' || Number(get(d, 'BitsPerComponent')) !== 8) return null;
    let cs = get(d, 'ColorSpace'), n = { DeviceRGB: 3, DeviceGray: 1 }[str(cs)]; if (cs instanceof P.PDFArray) { const k = str(cs.lookup(0)); if (k === 'ICCBased') n = Number(get(dictOf(cs.lookup(1)), 'N')); else if (k === 'CalRGB') n = 3; else if (k === 'CalGray') n = 1; } if (n !== 3 && n !== 1) return null;
    const w = Number(get(d, 'Width')), h = Number(get(d, 'Height')); let dp = get(d, 'DecodeParms'); if (dp instanceof P.PDFArray) dp = dp.lookup(0); dp = dictOf(dp); const pred = dp ? Number(get(dp, 'Predictor') || 1) : 1; if (pred > 1 && pred < 10) return null; if (pred > 1 && (Number(get(dp, 'Columns') || 1) !== w || Number(get(dp, 'Colors') || 1) !== n)) return null;
    const line = w * n; let b = P.decodePDFRawStream({ dict: { lookup: (k) => (k === N('Filter') ? N('FlateDecode') : undefined) }, contents: o.contents }).decode();
    if (pred >= 10) { if (b.length < (line + 1) * h) return null; const out = new Uint8Array(line * h); for (let y = 0; y < h; y++) { const t = b[y * (line + 1)], src = y * (line + 1) + 1, at = y * line; for (let i = 0; i < line; i++) { const A = i >= n ? out[at + i - n] : 0, B = y ? out[at + i - line] : 0, Q = i >= n && y ? out[at + i - line - n] : 0; let p = 0; if (t === 1) p = A; else if (t === 2) p = B; else if (t === 3) p = (A + B) >> 1; else if (t === 4) { const e = A + B - Q, pa = Math.abs(e - A), pb = Math.abs(e - B), pc = Math.abs(e - Q); p = pa <= pb && pa <= pc ? A : pb <= pc ? B : Q; } out[at + i] = b[src + i] + p; } } b = out; }
    if (b.length < line * h) return null; const px = new Uint8ClampedArray(w * h * 4); for (let i = 0, j = 0; i < w * h; i++, j += 4) { px[j] = b[i * n]; px[j + 1] = b[i * n + (n === 3 ? 1 : 0)]; px[j + 2] = b[i * n + (n === 3 ? 2 : 0)]; px[j + 3] = 255; }
    return { w, h, px, n };
  }
  async function shrink(doc, o, tell) {
    const P = root.PDFLib, ctx = doc.context, long = Math.max(...doc.getPages().map((p) => Math.max(area(p).w, area(p).h))) / 72, cap = Math.max(200, Math.round(Math.min(long, 40) * o.dpi)), list = [...ctx.enumerateIndirectObjects()].filter(([, x]) => x.contents && dictOf(x) && str(get(x.dict, 'Subtype')) === 'Image'), used = new Set(list.map(([, x]) => x.dict.get(N('SMask'))).filter(Boolean).map(String)); let done = 0;
    for (const [ref, x] of list) {
      if (tell) tell(done++, list.length); const d = x.dict; if (used.has(String(ref)) || x.contents.length < 8000 || d.has(N('Mask')) || d.has(N('Decode')) || String(get(d, 'ImageMask')) === 'true') continue;
      let src = null, w, h, cs = d.get(N('ColorSpace')), three = true;
      try {
        if (isJpeg(d)) { const k = str(get(d, 'ColorSpace')), a = get(d, 'ColorSpace'), n = k === 'DeviceRGB' ? 3 : k === 'DeviceGray' ? 1 : a instanceof P.PDFArray && str(a.lookup(0)) === 'ICCBased' ? Number(get(dictOf(a.lookup(1)), 'N')) : a instanceof P.PDFArray && str(a.lookup(0)) === 'CalRGB' ? 3 : 0; if (n !== 3 && n !== 1) continue; three = n === 3; src = await createImageBitmap(new Blob([C.cleanJpeg(x.contents)], { type: 'image/jpeg' }), { colorSpaceConversion: 'none' }); w = src.width; h = src.height; }
        else { const p = pixels(x, d); if (!p) continue; w = p.w; h = p.h; three = p.n === 3; src = env.canvas(w, h); src.getContext('2d').putImageData(new ImageData(p.px, w, h), 0, 0); }
      } catch { continue; }
      const k = Math.min(1, cap / Math.max(w, h)), W = Math.max(1, Math.round(w * k)), H = Math.max(1, Math.round(h * k)), cv = env.canvas(W, H), g = cv.getContext('2d'); g.imageSmoothingQuality = 'high'; g.drawImage(src, 0, 0, W, H); if (src.close) src.close();
      const b = new Uint8Array(await (await cv.convertToBlob({ type: 'image/jpeg', quality: o.q })).arrayBuffer()); if (b.length > x.contents.length * 0.92) continue;
      const nd = ctx.obj({}); for (const [key, v] of d.entries()) if (!['Filter', 'DecodeParms', 'Length', 'Width', 'Height', 'BitsPerComponent', 'ColorSpace', 'Metadata'].includes(key.decodeText())) nd.set(key, v);
      nd.set(N('Filter'), N('DCTDecode')); nd.set(N('Width'), P.PDFNumber.of(W)); nd.set(N('Height'), P.PDFNumber.of(H)); nd.set(N('BitsPerComponent'), P.PDFNumber.of(8)); nd.set(N('ColorSpace'), three && cs ? cs : N('DeviceRGB')); ctx.assign(ref, P.PDFRawStream.of(nd, b));
    }
  }

  // ---- same paper for all the pages, or several pages on one sheet ----
  const PAPER = { a4: [595.28, 841.89], a5: [419.53, 595.28], a3: [841.89, 1190.55], letter: [612, 792], legal: [612, 1008] };
  async function layout(bytes, o) {
    const P = root.PDFLib, src = await load(bytes), out = await P.PDFDocument.create({ updateMetadata: false }), pages = src.getPages(), n = o.up || 1, [pw, ph] = PAPER[o.paper] || PAPER.a4, cols = n === 2 ? 2 : Math.round(Math.sqrt(n)), rows = n / cols;
    for (let i = 0; i < pages.length; i += n) {
      const set = pages.slice(i, i + n), dim = set.map((p) => { const a = area(p), r = C.turn(p.getRotation().angle); return { a, r, w: C.flat(r) ? a.h : a.w, h: C.flat(r) ? a.w : a.h }; }), wide = n === 2 ? dim[0].w <= dim[0].h : dim[0].w > dim[0].h, W = wide ? ph : pw, H = wide ? pw : ph, c = n === 2 && !wide ? 1 : cols, l = n === 2 && !wide ? 2 : rows, page = out.addPage([W, H]), gap = n > 1 ? 10 : (o.margin || 0), cw = (W - gap * (c + 1)) / c, ch = (H - gap * (l + 1)) / l;
      for (let k = 0; k < set.length; k++) {
        const { a, r, w, h } = dim[k], s = Math.min(cw / w, ch / h), x = gap + (k % c) * (cw + gap) + (cw - w * s) / 2, y = H - gap - Math.floor(k / c) * (ch + gap) - (ch + h * s) / 2; let e; try { e = await out.embedPage(set[k], { left: a.x, bottom: a.y, right: a.x + a.w, top: a.y + a.h }); } catch { continue; } // an empty page has nothing to copy
        const p = r === 90 ? [x, y + h * s] : r === 180 ? [x + w * s, y + h * s] : r === 270 ? [x + w * s, y] : [x, y]; page.drawPage(e, { x: p[0], y: p[1], width: a.w * s, height: a.h * s, rotate: P.degrees(-r) });
      }
    }
    return store(out);
  }

  // ---- the whole job ----
  // sources: [bytes]; pages: [{ s, n, rot, items, img?, w, h }] (s -1: blank or picture); opts: see app.js; groups: [{ name, list }] or null
  async function build(job, tell) {
    const P = root.PDFLib, { sources, pages, assets } = job, o = job.opts, q = await open(), say = (step, a, b) => tell && tell({ step, a, b }); say('pages');
    const extra = await P.PDFDocument.create({ updateMetadata: false }), own = await painter(extra, assets), used = new Map(); let nx = 0; const refs = [];
    for (const p of pages) {
      if (p.s < 0 || p.img) { const pg = extra.addPage([p.w, p.h]); if (p.img) pg.drawImage(await own.bytesPic(p.img), { x: 0, y: 0, width: p.w, height: p.h }); refs.push(['x', ++nx]); } else { if (!used.has(p.s)) used.set(p.s, q.put(sources[p.s])); refs.push([used.get(p.s), p.n + 1]); }
    }
    const xf = nx ? q.put(await store(extra)) : null, one = used.size === 1 ? [...used.values()][0] : null, list = []; let last = null;
    for (const [f, n] of refs) { const file = f === 'x' ? xf : f; if (last && last[0] === file) last[1].push(n); else { last = [file, [n]]; list.push(last); } }
    const args = [one || '--empty', '--pages']; for (const [f, n] of list) args.push(f, n.join(',')); args.push('--');
    for (const r of [90, 180, 270]) { const l = pages.map((p, i) => (C.turn(p.rot) === r ? i + 1 : 0)).filter(Boolean); if (l.length) args.push(`--rotate=+${r}:${l.join(',')}`); }
    // the text that describes a page to screen readers and the bookmarks may still tell what was removed
    const lost = pages.some((p) => p.img && p.s >= 0) || (one && new Set(pages.filter((p) => p.s >= 0 && !p.img).map((p) => p.n)).size < job.counts[[...used.keys()][0]]); if (lost) args.push('--remove-structure');
    let mid = q.fresh(); q.run([...args, mid]); used.forEach((f) => q.drop(f)); if (xf) q.drop(xf);
    if (pages.some((p) => p.edits && p.edits.length && !p.img)) { const d = await load(q.take(mid)), l = d.getPages(); for (let i = 0; i < l.length; i++) if (!pages[i].img && pages[i].edits && pages[i].edits.length) await root.PdfText.apply(d, l[i], pages[i].edits); mid = q.put(await store(d)); }
    if (o.flatten) { const f = q.fresh(); q.run(['--generate-appearances', '--flatten-annotations=all', mid, f]); q.drop(mid); mid = f; }

    say('write'); const doc = await load(q.take(mid)), paint = await painter(doc, assets), all = doc.getPages(), total = all.length; if (total !== pages.length) throw fail('damaged');
    if (lost) { doc.catalog.delete(N('Outlines')); const nm = dictOf(get(doc.catalog, 'Names')); if (nm) nm.delete(N('Dests')); doc.catalog.delete(N('Dests')); }
    if (o.flatten) doc.catalog.delete(N('AcroForm'));
    clean(doc, o.clean);
    for (let i = 0; i < total; i++) { const pg = all[i], a = area(pg); for (const it of [...(pages[i].items || []).filter((x) => x.t !== 'hide'), ...C.marks(o.marks || {}, i, total, a.w, a.h, C.turn(pg.getRotation().angle), job.vars || {})]) await paint.draw(pg, it); }
    if (o.shrink) await shrink(doc, o.shrink, (a, b) => say('pictures', a, b));
    const whole = q.put(await store(doc)), out = [], groups = job.groups || [{ name: '', list: all.map((_, i) => i) }];

    // "at most so many MB": sizes of the single pages, then groups that surely stay below
    let sets = groups; if (job.maxBytes) { const sizes = all.map((_, i) => { const f = q.fresh(); q.run([whole, '--pages', '.', String(i + 1), '--', '--object-streams=generate', f]); return q.take(f).length; }); sets = []; let cur = null, sum = 0; sizes.forEach((s, i) => { if (!cur || sum + s > job.maxBytes * 0.98) { cur = { name: '', list: [] }; sets.push(cur); sum = 0; } cur.list.push(i); sum += s; }); }
    for (let g = 0; g < sets.length; g++) {
      say('save', g, sets.length); const set = sets[g], full = set.list.length === total && set.list.every((v, i) => v === i); let f = whole;
      if (!full) { f = q.fresh(); q.run(['--empty', '--pages', whole, set.list.map((i) => i + 1).join(','), '--', '--remove-structure', f]); }
      if (o.layout) { const b = await layout(f === whole ? (() => { const c = q.fresh(); q.run([whole, c]); return q.take(c); })() : q.take(f), o.layout); f = q.put(b); }
      const z = q.fresh(), end = ['--object-streams=generate', '--compress-streams=y']; if (o.pack) end.push('--compression-level=9', '--recompress-flate'); if (o.clean.info) end.push('--remove-info', '--remove-metadata');
      if (o.lock) { const k = o.lock, limited = !k.print || !k.copy || !k.edit, owner = k.owner || (limited ? C.uid() + C.uid() : k.open); end.push('--encrypt', '--user-password=' + k.open, '--owner-password=' + owner, '--bits=256', '--print=' + (k.print ? 'full' : 'none'), '--extract=' + (k.copy ? 'y' : 'n'), '--modify=' + (k.edit ? 'all' : 'none'), '--'); }
      q.run([f, ...end, z]);
      if (o.lock) { const t = q.fresh(); q.run(['--password=' + o.lock.open, '--decrypt', z, t]); q.drop(t); if (q.run(['--decrypt', z, t], true) !== 2) throw fail('lock'); } // opened again with the password, refused without it
      if (f !== whole) q.drop(f); out.push({ name: set.name, pages: set.list, bytes: q.take(z) });
    }
    return { files: out, lost: !!lost };
  }

  // one page on its own, with the changes made to its text, and what is needed to change it again
  async function single(bytes, n, edits, bare) {
    const q = await open(), a = q.put(bytes), b = q.fresh(); q.run([a, '--pages', '.', String(n + 1), '--', b]); q.drop(a); const doc = await load(q.take(b)), page = doc.getPages()[0]; if (edits.length) await root.PdfText.apply(doc, page, edits);
    let info = null; if (!bare) try { info = root.PdfText.look(doc, page); } catch { info = null; } return { bytes: await store(doc), info };
  }

  // pictures dropped by the person become one page each
  async function pictures(list) {
    const P = root.PDFLib, d = await P.PDFDocument.create({ updateMetadata: false }), own = await painter(d, {});
    for (const b of list) { const im = await own.bytesPic(b), k = Math.min(1, 1190 / Math.max(im.width, im.height)) * (Math.max(im.width, im.height) < 400 ? 1 : 0.75), w = Math.max(20, im.width * k), h = Math.max(20, im.height * k); d.addPage([w, h]).drawImage(im, { x: 0, y: 0, width: w, height: h }); }
    return store(d);
  }

  root.PdfEngine = { env, prepare, inspect, build, pictures, single };
}(globalThis));
