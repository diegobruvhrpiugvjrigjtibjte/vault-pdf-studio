// node --test _deploy/tests/pdf-studio.test.mjs   (engine of Vault PDF Studio: pages, removal, metadata, encryption)
import test from 'node:test'; import assert from 'node:assert/strict'; import fs from 'node:fs'; import vm from 'node:vm'; import { createRequire } from 'node:module'; import { fileURLToPath } from 'node:url';
const R = new URL('../public/', import.meta.url), at = (f) => fileURLToPath(new URL(f, R)), load = (f) => vm.runInThisContext(`(function(exports,module,define){${fs.readFileSync(at(f), 'utf8')}\n;return typeof Module!=='undefined'?Module:exports})`, { filename: at(f) });
globalThis.require ??= createRequire(import.meta.url); globalThis.__filename ??= at('vendor/qpdf.js'); globalThis.__dirname ??= at('vendor');
globalThis.PDFLib = load('vendor/pdf-lib.min.js')({}, {}, undefined); const qpdf = load('vendor/qpdf.js')(undefined, undefined, undefined), wasm = fs.readFileSync(at('vendor/qpdf.wasm'));
for (const f of ['core.js', 'textedit.js', 'engine.js', 'metrics.js', 'blocks.js']) vm.runInThisContext(fs.readFileSync(at(f), 'utf8'), { filename: f });
const E = PdfEngine, C = PdfCore, L = PDFLib; E.env.qpdf = (o) => qpdf({ ...o, wasmBinary: wasm });
const CLEAN = { info: true, js: true, files: true, exif: true, comments: false, links: false };
// an uncompressed copy, to look for words that must not be there any more
async function open(b, args = []) { const m = await E.env.qpdf({ noInitialRun: true, print() {}, printErr() {} }); m.FS.writeFile('/a.pdf', b); const code = m.callMain([...args, '--qdf', '--object-streams=disable', '/a.pdf', '/b.pdf']); if (code && code !== 3) return null; return Buffer.from(m.FS.readFile('/b.pdf')).toString('latin1'); }
const hex = (s) => [...s].map((c) => c.charCodeAt(0).toString(16).padStart(2, '0')).join(''), wide = (s) => [...s].map((c) => '00' + c.charCodeAt(0).toString(16).padStart(2, '0')).join('');
const has = (t, s) => t.includes(s) || t.toLowerCase().includes(hex(s)) || t.toLowerCase().includes(wide(s)) || t.includes([...s].map((c) => '\0' + c).join(''));
async function sample(n = 3, tag = 'PAGE', more) { const d = await L.PDFDocument.create(); for (let i = 1; i <= n; i++) d.addPage([300, 400]).drawText(tag + i, { x: 20, y: 300, size: 20 }); d.setAuthor('Mario Rossi'); d.setTitle('Titolo segreto'); d.setCreator('Programma X'); if (more) await more(d); return new Uint8Array(await d.save({ useObjectStreams: false })); }
const pg = (s, n, x = {}) => ({ s, n, rot: 0, items: [], w: 300, h: 400, ...x });
const run = async (sources, pages, opts = {}, more = {}) => E.build({ sources, pages, assets: more.assets || {}, counts: more.counts || sources.map(() => 3), opts: { clean: CLEAN, ...opts }, ...more });
const one = async (...a) => (await run(...a)).files[0].bytes;

test('page ranges', () => { assert.deepEqual(C.ranges('1-3, 5; 8-', 9), [[0, 1, 2], [4], [7, 8]]); assert.deepEqual(C.ranges('3-1', 3), [[2, 1, 0]]); assert.deepEqual(C.ranges('-2', 3), [[0, 1]]); for (const s of ['', '0', '10', '1-10', 'a', '1--2', '-']) assert.equal(C.ranges(s, 9), null, s); assert.equal(C.spell([4, 0, 1, 2, 7]), '1-3, 5, 8'); });
test('points go to the rotated page and back', () => { for (const r of [0, 90, 180, 270]) { const p = C.fromView(C.toView([10, 20], r, 300, 400), r, 300, 400); assert.deepEqual(p, [10, 20]); } assert.deepEqual(C.toView([0, 0], 90, 300, 400), [400, 0]); });
test('merge, order, rotation, blank page', async () => {
  const b = await one([await sample(3, 'AAA'), await sample(2, 'BBB')], [pg(1, 1), pg(0, 2, { rot: 90 }), pg(-1, 0, { w: 200, h: 100 }), pg(0, 0)], {}, { counts: [3, 2] }), d = await L.PDFDocument.load(b), t = await open(b);
  assert.deepEqual(d.getPages().map((p) => [p.getWidth(), p.getHeight(), p.getRotation().angle]), [[300, 400, 0], [300, 400, 90], [200, 100, 0], [300, 400, 0]]);
  for (const s of ['BBB2', 'AAA3', 'AAA1']) assert.ok(has(t, s), s); for (const s of ['AAA2', 'BBB1']) assert.ok(!has(t, s), s);
});
test('removed pages leave nothing behind: text, fields, bookmarks', async () => {
  const src = await sample(3, 'PAGE', async (d) => { const f = d.getForm(), ctx = d.context; d.getPages().forEach((p, i) => { const x = f.createTextField('field' + (i + 1)); x.setText('VALUE' + (i + 1)); x.addToPage(p, { x: 20, y: 100 }); }); const o = ctx.nextRef(), it = ctx.register(ctx.obj({ Title: L.PDFString.of('BOOKMARK2'), Parent: o, Dest: [d.getPages()[1].ref, 'Fit'] })); ctx.assign(o, ctx.obj({ Type: 'Outlines', First: it, Last: it, Count: 1 })); d.catalog.set(L.PDFName.of('Outlines'), o); });
  const t = await open(await one([src], [pg(0, 0), pg(0, 2)])); for (const s of ['PAGE1', 'PAGE3', 'VALUE1']) assert.ok(has(t, s), s); for (const s of ['PAGE2', 'VALUE2', 'field2', 'BOOKMARK2']) assert.ok(!has(t, s), s);
  assert.ok(has(await open(await one([src], [pg(0, 0), pg(0, 1), pg(0, 2)])), 'BOOKMARK2'), 'bookmarks stay when every page stays');
});
test('metadata, scripts, attachments, comments and links', async () => {
  const P = L.PDFName, src = await sample(2, 'PAGE', async (d) => {
    await d.attach(new TextEncoder().encode('ATTACHED'), 'nota-riservata.txt', { mimeType: 'text/plain' }); d.addJavaScript('x', 'app.alert("SCRIPT")'); const ctx = d.context;
    d.catalog.set(P.of('Metadata'), ctx.register(ctx.stream('<x:xmpmeta><xmp:CreatorTool>TOOLXMP</xmp:CreatorTool></x:xmpmeta>', { Type: 'Metadata', Subtype: 'XML' })));
    d.catalog.set(P.of('OpenAction'), ctx.obj({ S: 'JavaScript', JS: L.PDFString.of('OPENSCRIPT') }));
    d.getPages()[0].node.set(P.of('Annots'), ctx.obj([ctx.register(ctx.obj({ Type: 'Annot', Subtype: 'Text', Rect: [1, 1, 9, 9], T: L.PDFString.of('Luigi Autore'), Contents: L.PDFString.of('COMMENTO'), NM: L.PDFString.of('ID-NOTA') })), ctx.register(ctx.obj({ Type: 'Annot', Subtype: 'Link', Rect: [1, 1, 9, 9], A: { S: 'URI', URI: L.PDFString.of('https://tracker.example/x') } }))]));
  });
  const r = await E.inspect(src); assert.equal(r.info.Author, 'Mario Rossi'); assert.deepEqual(r.authors, ['Luigi Autore']); assert.deepEqual(r.files, ['nota-riservata.txt']); assert.ok(r.scripts >= 2); assert.deepEqual(r.links, ['https://tracker.example/x']); assert.ok(r.xmp.some((x) => x[1] === 'TOOLXMP'));
  const all = [pg(0, 0), pg(0, 1)], c = { counts: [2] }, a = await one([src], all, {}, c), t = await open(a);
  for (const s of ['Mario Rossi', 'Titolo segreto', 'Programma X', 'TOOLXMP', 'SCRIPT', 'ATTACHED', 'nota-riservata', 'ID-NOTA', 'pdf-lib', 'qpdf']) assert.ok(!has(t, s), s + ' ' + (t.indexOf(s) < 0 ? '(hex)' : t.slice(t.indexOf(s) - 200, t.indexOf(s) + 60))); for (const s of ['COMMENTO', 'tracker.example', 'PAGE2']) assert.ok(has(t, s), s);
  const z = await E.inspect(a); assert.deepEqual([z.info, z.xmp, z.files, z.scripts, z.actions], [{}, [], [], 0, 0]);
  const u = await open(await one([src], all, { clean: { ...CLEAN, comments: true, links: true } }, c)); for (const s of ['COMMENTO', 'Luigi', 'tracker.example']) assert.ok(!has(u, s), s);
  const k = await open(await one([src], all, { clean: {} }, c)); for (const s of ['Mario Rossi', 'nota-riservata']) assert.ok(has(k, s), 'kept when asked: ' + s);
});
test('password: AES-256, refused without it, restrictions', async () => {
  const src = [await sample()], all = [pg(0, 0), pg(0, 1), pg(0, 2)], pw = 'pàss wörd è lunga'; const b = await one(src, all, { lock: { open: pw, print: false, copy: false, edit: false } });
  assert.equal(await open(b), null); assert.equal(await open(b, ['--password=wrong']), null); assert.ok(has(await open(b, ['--password=' + pw, '--decrypt']), 'PAGE2')); assert.match(Buffer.from(b).toString('latin1'), /\/AESV3/); assert.ok(!has(Buffer.from(b).toString('latin1'), 'PAGE'));
  const p = await E.prepare(b, pw); assert.ok(p.locked); assert.ok(has(await open(p.bytes), 'PAGE1')); await assert.rejects(E.prepare(b), { code: 'password' }); await assert.rejects(E.prepare(b, 'no'), { code: 'password' }); await assert.rejects(E.prepare(new TextEncoder().encode('not a pdf')), { code: 'damaged' });
});
test('texts, marks and pages turned', async () => {
  const all = [0, 1, 2].map((n) => pg(0, n, { rot: n * 90, items: [{ t: 'text', text: 'Città è\nROW', x: 150, y: 200, w: 200, h: 48, a: -n * 90, size: 20, font: 'sans', color: '#112233', align: 'center' }, { t: 'mark', x: 50, y: 50, w: 40, h: 10, a: 0 }, { t: 'rect', x: 50, y: 50, w: 40, h: 10, a: 0, color: '#ff0000' }] }));
  const t = await open(await one([await sample()], all, { marks: { num: { on: true, style: 'of', pos: 'bc', size: 10, from: 2, start: 1, color: '#000000' }, head: { on: true, text: 'Atto {n}/{N} {file}', pos: 'tr', size: 9, color: '#000000' }, water: { on: true, text: 'Copia per Rossi', op: 0.2, color: '#888888', tile: true } } }, { vars: { file: 'contratto' } }));
  for (const s of ['ROW', '1 / 2', '2 / 2', 'Atto 3/3 contratto', 'Copia per Rossi']) assert.ok(has(t, s), s); assert.ok(!has(t, '3 / 3'));
});
test('split: groups, size limit, layout', async () => {
  const src = [await sample(5)], all = [0, 1, 2, 3, 4].map((n) => pg(0, n)), c = { counts: [5] };
  const r = await run(src, all, {}, { ...c, groups: [{ name: 'a', list: [0, 1] }, { name: 'b', list: [4] }] }); assert.deepEqual(r.files.map((f) => f.name), ['a', 'b']); assert.ok(!has(await open(r.files[0].bytes), 'PAGE5')); assert.ok(has(await open(r.files[1].bytes), 'PAGE5'));
  const size = r.files[1].bytes.length, m = await run(src, all, {}, { ...c, maxBytes: size * 2.4 }); assert.ok(m.files.length >= 2 && m.files.length < 5); assert.deepEqual(m.files.flatMap((f) => f.pages), [0, 1, 2, 3, 4]); for (const f of m.files) assert.ok(f.bytes.length <= size * 2.4);
  const u = await L.PDFDocument.load(await one(src, all, { layout: { up: 4, paper: 'a4' } }, c)); assert.equal(u.getPageCount(), 2); const s = await L.PDFDocument.load(await one(src, all, { layout: { up: 2, paper: 'a4' } }, c)); assert.equal(s.getPageCount(), 3); assert.ok(s.getPage(0).getWidth() > s.getPage(0).getHeight());
});
test('forms become plain page content', async () => { const src = await sample(1, 'PAGE', async (d) => { const x = d.getForm().createTextField('nome'); x.setText('COMPILATO'); x.addToPage(d.getPage(0), { x: 20, y: 100 }); }); const b = await one([src], [pg(0, 0)], { flatten: true }, { counts: [1] }), t = await open(b); assert.ok(has(t, 'COMPILATO')); assert.ok(!t.includes('/Widget') && !t.includes('/AcroForm')); });
test('older versions kept inside a file are seen and removed', async () => { const a = await sample(1), d = await L.PDFDocument.load(a), s = Buffer.from(a).toString('latin1'), at0 = Number(s.match(/startxref\s+(\d+)/)[1]); void d; const obj = '\n99 0 obj\n<</X(NUOVO)>>\nendobj\n', add = Buffer.from(`${obj}xref\n99 1\n${String(s.length + 1).padStart(10, '0')} 00000 n \ntrailer\n<</Size 100/Prev ${at0}/Root ${s.match(/\/Root (\d+ 0 R)/)[1]}>>\nstartxref\n${s.length + obj.length}\n%%EOF`, 'latin1'), b = new Uint8Array(Buffer.concat([Buffer.from(a), add])); assert.equal((await E.prepare(b)).old, 1); assert.equal((await E.prepare(await one([b], [pg(0, 0)], {}, { counts: [1] }))).old, 0); });
test('hidden data of photos', async () => {
  const tiff = Buffer.concat([Buffer.from('MM\0*\0\0\0\x08', 'latin1'), Buffer.from([0, 2, 1, 0x0f, 0, 2, 0, 0, 0, 4, 65, 67, 77, 0, 0x88, 0x25, 0, 4, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0])]), app = Buffer.concat([Buffer.from('Exif\0\0', 'latin1'), tiff]), seg = (m, b) => Buffer.concat([Buffer.from([0xff, m, (b.length + 2) >> 8, (b.length + 2) & 255]), b]);
  const j = new Uint8Array(Buffer.concat([Buffer.from([0xff, 0xd8]), seg(0xe0, Buffer.from('JFIF\0')), seg(0xe1, app), seg(0xfe, Buffer.from('nota')), seg(0xdb, Buffer.alloc(65)), Buffer.from([0xff, 0xda, 0, 2, 1, 2, 3, 0xff, 0xd9])]));
  assert.deepEqual(C.exif(j), { any: true, make: 'ACM', gps: true }); const c = C.cleanJpeg(j); assert.deepEqual(C.exif(c), {}); assert.ok(!Buffer.from(c).includes('nota')); assert.deepEqual([...c.slice(-9)], [...j.slice(-9)]); assert.equal(C.cleanJpeg(c), c);
});
test('personal data in a text', () => {
  const g = (s, k) => C.find(s, [k]).map(([a, b]) => s.slice(a, b)); assert.deepEqual(g('scrivi a anna.rossi@posta.it, grazie', 'email'), ['anna.rossi@posta.it']); assert.deepEqual(g('IBAN IT60 X054 2811 1010 0000 0123 456 intestato', 'iban'), ['IT60 X054 2811 1010 0000 0123 456']); assert.deepEqual(g('IBAN IT61 X054 2811 1010 0000 0123 456', 'iban'), []); assert.deepEqual(g('CF RSSMRA85T10A562S.', 'cf'), ['RSSMRA85T10A562S']); assert.deepEqual(g('carta 4111 1111 1111 1111 ok', 'card'), ['4111 1111 1111 1111']); assert.deepEqual(g('tel. +39 333 123 4567 o 06 1234567', 'phone'), ['+39 333 123 4567', '06 1234567']); assert.deepEqual(g('nato il 10/12/1985', 'date'), ['10/12/1985']); assert.deepEqual(C.find('Mario e mario', [], 'MARIO'), [[0, 5], [8, 13]]);
});
test('names and ZIP', () => { assert.equal(C.fileName('a/b:c?.pdf'), 'a b c'); const z = Buffer.concat(C.zip([{ name: 'a.pdf', data: new Uint8Array([1, 2]) }, { name: 'a.pdf', data: new Uint8Array([3]) }]).map((x) => Buffer.from(x))); assert.ok(z.includes('a (2).pdf')); });
test('merged files: the author of a comment does not survive in its window', async () => {
  const src = await sample(1, 'PAGE', async (d) => { const c = d.context, a = c.nextRef(), w = c.nextRef(), S = L.PDFString, p = d.getPages()[0]; c.assign(a, c.obj({ Type: 'Annot', Subtype: 'Text', Rect: [10, 10, 30, 30], Contents: S.of('NOTA'), T: S.of('Paolo Prova'), M: S.of('D:20260101'), Popup: w })); c.assign(w, c.obj({ Type: 'Annot', Subtype: 'Popup', Rect: [40, 40, 90, 90], Parent: a })); p.node.set(L.PDFName.of('Annots'), c.obj([a, w])); });
  for (const list of [[src], [src, await sample(1, 'BBB')]]) { const t = await open(await one(list, list.map((_, i) => pg(i, 0)), {}, { counts: list.map(() => 1) })); assert.ok(has(t, 'NOTA')); assert.ok(!has(t, 'Paolo')); assert.ok(!t.includes('D:20260101')); }
});
test('letters that the fonts do not have become a picture, never a question mark', async () => {
  let drawn = 0; const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==', 'base64'), old = E.env.canvas; E.env.canvas = () => ({ getContext: () => ({ scale() {}, fillText() { drawn++; } }), convertToBlob: async () => new Blob([png]) });
  const text = (s) => ({ t: 'text', text: s, size: 12, font: 'sans', color: '#000000', align: 'left', x: 100, y: 100, w: 90, h: 14, a: 0, op: 1 }), src = await sample(1);
  try { for (const [s, n] of [['Città “prova” € è', 0], ['Letto ✓', 1], ['Привет', 1], ['日本', 1]]) { drawn = 0; await one([src], [pg(0, 0, { items: [text(s)] })], {}, { counts: [1] }); assert.equal(drawn, n, s); } } finally { E.env.canvas = old; }
});

// ---- changing the text of a page ----
const V = at('vendor/pdfjs/'), quiet = console.log; console.log = () => {}; const pdfjs = await import(new URL('vendor/pdfjs/pdf.min.mjs', R)); console.log = quiet; pdfjs.GlobalWorkerOptions.workerSrc = new URL('vendor/pdfjs/pdf.worker.min.mjs', R).href;
const reader = (b) => pdfjs.getDocument({ data: b.slice(), verbosity: 0, fontExtraProperties: true, standardFontDataUrl: V + 'standard_fonts/', cMapUrl: V + 'cmaps/', cMapPacked: true }).promise;
async function texts(o) { const g = await (await reader(o.bytes)).getPage(1), l = await g.getOperatorList({ annotationMode: 0 }), F = new Map(); l.fnArray.forEach((f, i) => { if (f === pdfjs.OPS.setFont) F.set(l.argsArray[i][0], 0); }); for (const k of F.keys()) F.set(k, await new Promise((r) => g.commonObjs.get(k, r))); return PdfBlocks.blocks(PdfBlocks.read(l, pdfjs.OPS, o.info, (k) => F.get(k)), g.view); }
const LONG = ['The customer Mario Finto asked for an estimate and will call back', 'before the end of the month. The delivery to Mario Finto is planned for', 'the first week of April.'];
const letter = (n = 1) => sample(0, '', async (d) => { const f = await d.embedFont(L.StandardFonts.TimesRoman); for (let k = 0; k < n; k++) { const p = d.addPage([500, 400]); p.drawText('Heading', { x: 50, y: 340, size: 20 }); LONG.forEach((s, i) => p.drawText(s, { x: 50, y: 300 - i * 15, size: 12, font: f })); } });
test('text: paragraphs are found, changed with the same font and really taken out', async () => {
  const src = await letter(), one = await E.single(src, 0, []), a = await texts(one); assert.equal(a.list.length, 2); const b = a.list[1]; assert.equal(b.lines.length, 3); assert.equal(b.styles[0].f.fam, 'serif');
  const s = PdfBlocks.swap(b, 'mario finto', 'Luisa Nuova Dal Nome Lungo', true, false); assert.equal(s.n, 2); const c = PdfBlocks.change(b, s.runs); assert.deepEqual([c.other, c.none], [[], []]); assert.ok(c.put.every((x) => typeof x.font === 'number'), 'the font is the one of the document');
  const e = PdfBlocks.edit(a, [c]), two = await E.single(one.bytes, 0, [e]), z = await texts(two); assert.match(z.list[1].text, /Luisa Nuova Dal Nome Lungo asked/); assert.ok(z.list[1].right <= b.limit + 3); assert.equal(z.list[0].text, 'Heading');
  const f = (await run([src], [{ ...pg(0, 0, { w: 500, h: 400 }), edits: [e] }])).files[0].bytes, raw = await open(f); assert.ok(!has(raw, 'Mario')); assert.ok(!has(raw, 'Finto')); assert.match((await texts({ bytes: f, info: null })).list[1].text, /Luisa/);
});
test('text: a second change, moving and deleting', async () => {
  const one = await E.single(await letter(), 0, []), a = await texts(one), e1 = PdfBlocks.edit(a, [PdfBlocks.shift(a.list[0], 30, -200)]), two = await E.single(one.bytes, 0, [e1]), b = await texts(two), h = b.list.find((x) => x.text === 'Heading'); assert.ok(Math.abs(h.lines[0].s0 - a.list[0].lines[0].s0 - 30) < 0.1 && Math.abs(h.lines[0].t - 140) < 0.1);
  const e2 = PdfBlocks.edit(b, [PdfBlocks.gone(b.list.find((x) => x !== h))]), z = await texts(await E.single(one.bytes, 0, [e1, e2])); assert.deepEqual(z.list.map((x) => x.text), ['Heading']); assert.equal(PdfBlocks.change(h, PdfBlocks.runs(h)), null, 'nothing written, nothing changed');
  await assert.rejects(E.single(one.bytes, 0, [{ ...e1, total: 99 }]), (x) => x.code === 'edit');
});
test('text: letters that no font has are reported, not replaced by “?”', async () => { const a = await texts(await E.single(await letter(), 0, [])), c = PdfBlocks.change(a.list[0], [{ s: 0, text: 'Heading 漢 ok' }]); assert.deepEqual(c.none, ['漢']); });
test('drawings and links; dangerous addresses are refused', async () => {
  assert.equal(C.link('vaultsemplice.com/qr'), 'https://vaultsemplice.com/qr'); assert.equal(C.link('a@b.it'), 'mailto:a@b.it'); assert.equal(C.link('+39 000 111 222'), 'tel:+39000111222'); for (const s of ['javascript:alert(1)', 'file:///c:/x', 'data:text/html,x', '', 'abc']) assert.equal(C.link(s), '', s);
  const base = { x: 100, y: 100, w: 80, h: 40, a: 0, color: '#d11a2a', line: 2 }, items = [...['line', 'arrow', 'oval', 'rect'].map((t) => ({ ...base, t })), { ...base, t: 'pen', pts: [[-0.5, -0.5], [0, 0.5], [0.5, 0]] }, { ...base, t: 'link', url: 'example.com/a(b)' }, { ...base, t: 'link', url: 'javascript:alert(1)' }];
  const raw = await open((await run([await sample(1)], [pg(0, 0, { items })])).files[0].bytes); assert.ok(raw.includes('https://example.com/a%28b%29')); assert.ok(!raw.includes('javascript')); assert.equal((raw.match(/\/Subtype \/Link/g) || []).length, 1); assert.ok((raw.match(/^S$/gm) || []).length >= 5);
});
