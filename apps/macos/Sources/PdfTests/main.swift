import CoreGraphics
import CoreText
import Foundation
@testable import PdfCore

// PdfTests <samples>             the same checks of the other editions, with the documents in ../samples
// PdfTests --real <file.pdf>…    opens, writes and draws real documents, and compares every page before and after
var good = 0, bad = 0
func ok(_ x: Bool, _ what: String) { if x { good += 1 } else { bad += 1; print("  NO  " + what) } }
func test(_ name: String, _ f: () throws -> Void) { let b = bad; do { try f() } catch { bad += 1; print("  ERR \(error)") }; print((bad == b ? "ok   " : "FAIL ") + name) }
func read(_ p: String) throws -> Bytes { Bytes(try Data(contentsOf: URL(fileURLWithPath: p))) }
func differ(_ a: CGImage?, _ b: CGImage?) -> Double {
    guard let a, let b, a.width == b.width, a.height == b.height, let x = Sys.pixels(a, a.width, a.height), let y = Sys.pixels(b, b.width, b.height) else { return 100 }
    var s = 0; for i in 0..<x.rgba.count where abs(Int(x.rgba[i]) - Int(y.rgba[i])) > 24 { s += 1 }; return 100 * Double(s) / Double(x.rgba.count)
}
func real(_ f: String) {
    let name = (f as NSString).lastPathComponent
    do {
        let t0 = Date(), file = try read(f), d = try Doc.load(file), t1 = Date(), pages = d.pageList(), r = Engine.inspect(d); var j = Job(); j.sources = [d]; j.pages = pages.indices.map { PageJob(s: 0, n: $0) }; j.opts.clean = .none
        let out = try Engine.build(j)[0].bytes, t2 = Date(); guard let a = Paper(file), let b = Paper(out) else { ok(false, name + ": not drawn"); return }; ok(a.count == b.count, name + ": pages"); var worst = 0.0, blocks = 0, redo = 0, off = 0
        for i in 0..<min(pages.count, 40) {
            let s = d.area(pages[i].p), flat = Core.flat(d.turn(pages[i].p)), pw = flat ? s.h : s.w, ph = flat ? s.w : s.h, k = 700 / max(pw, ph), w = max(1, Int(pw * k)), h = max(1, Int(ph * k)), x = a.draw(i, w, h); worst = max(worst, differ(x, b.draw(i, w, h)))
            let l = Blocks.find(d, pages[i].p); blocks += l.list.count // every paragraph is taken away and written again in the same place: the page must look the same
            do { let e = Blocks.edit(l, l.list.filter { !$0.locked }.map { Blocks.shift($0, 0, 0) }), again = try Engine.single(d, i, [e]).save(), df = differ(x, Paper(again)?.draw(0, w, h)); redo += 1; if df > 0.6 { off += 1; print("    page \(i + 1): rewritten text differs \(String(format: "%.2f", df))%") } } catch { off += 1; print("    page \(i + 1): \(error)") }
        }
        func ms(_ a: Date, _ b: Date) -> Int { Int(b.timeIntervalSince(a) * 1000) }
        ok(worst < 0.05, "\(name): pages differ \(worst)%"); ok(off == 0, name + ": text"); print("\(name): \(pages.count) pages, \(file.count / 1024) -> \(out.count / 1024) KB, load \(ms(t0, t1)) build \(ms(t1, t2)) pages \(ms(t2, Date())) ms, worst \(String(format: "%.3f", worst))%, \(blocks) blocks, rewritten \(redo - off)/\(redo), photos \(r.photos), fields \(r.fields)")
    } catch { bad += 1; print("\(name): \(error)") }
}
let args = Array(CommandLine.arguments.dropFirst())
if args.first == "--real" { for f in args.dropFirst() { autoreleasepool { real(f) } }; print(bad == 0 ? "ALL OK" : "\(bad) problems"); exit(bad == 0 ? 0 : 1) }

let dir = args.first ?? "../samples", tmp = NSTemporaryDirectory(); func B(_ n: String) throws -> Bytes { try read(dir + "/" + n) }; func D(_ n: String) throws -> Doc { try Doc.load(try B(n)) }
/// Everything that is written in the file, without compression.
func plain(_ b: Bytes, _ pw: String = "") throws -> String {
    let d = try Doc.load(b, pw); var o = Bytes(); for n in d.objs.keys.sorted() { let v = d.objs[n]!; if v.isNull { continue }; Put.value(&o, v); if let s = v.stream { o += try d.data(s) ?? [] }; o.append(10) }; Put.dict(&o, d.trailer); var t = latin(o)
    d.every { x, _ in for q in x.values { if let s = d.of(q).str { t += "\n" + s.text } } }; for p in d.pageList() { t += "\n" + Blocks.text(PageText.read(d, p.p).glyphs).map(\.text).joined(separator: "\n") }; return t
}
func has(_ t: String, _ s: String) -> Bool { t.contains(s) || t.contains(hex(latinBytes(s))) || t.contains(hex(latinBytes(s)).uppercased()) }
func yes(_ t: String, _ l: String...) { for s in l { ok(has(t, s), "missing " + s) } }
func not(_ t: String, _ l: String...) { for s in l { ok(!has(t, s), "still there: " + s) } }
func pg(_ s: Int, _ n: Int, _ rot: Int = 0, _ w: Double = 300, _ h: Double = 400) -> PageJob { PageJob(s: s, n: n, rot: rot, w: w, h: h) }
func run(_ src: [Doc], _ p: [PageJob], _ more: (inout Job) -> Void = { _ in }) throws -> [OutFile] { var j = Job(); j.sources = src; j.pages = p; more(&j); return try Engine.build(j) }
func one(_ src: [Doc], _ p: [PageJob], _ more: (inout Job) -> Void = { _ in }) throws -> Bytes { try run(src, p, more)[0].bytes }
func fails(_ code: String, _ what: String, _ f: () throws -> Void) { do { try f(); ok(false, what) } catch { ok((error as? PdfFail)?.code == code, "\(what): \(error)") } }
func look(_ d: Doc) -> PageBlocks { Blocks.find(d, 0) }

test("page ranges") {
    ok(Core.ranges("1-3, 5; 8-", 9) == [[0, 1, 2], [4], [7, 8]], "list"); ok(Core.ranges("3-1", 3) == [[2, 1, 0]], "reverse"); for s in ["", "0", "10", "1-10", "a", "1--2", "-"] { ok(Core.ranges(s, 9) == nil, "refused " + s) }; ok(Core.spell([4, 0, 1, 2, 7]) == "1-3, 5, 8", "spell")
}
test("points go to the rotated page and back") { for r in [0, 90, 180, 270] { let v = Core.toView(10, 20, r, 300, 400); ok(Core.fromView(v.x, v.y, r, 300, 400) == Pt(10, 20), "turn \(r)") }; ok(Core.toView(0, 0, 90, 300, 400) == Pt(400, 0), "corner") }
test("numbers") { for (n, s) in [(0.5, "0.5"), (-0.00001, "-0.00001"), (12.0, "12"), (1.23456789, "1.23457"), (-3.1, "-3.1"), (0.000001, "0"), (100.01, "100.01")] { ok(Put.num(n) == s, "\(n) \(Put.num(n))") } }
test("merge, order, rotation, blank page, same page twice") {
    let b = try one([try D("three.pdf"), try D("two.pdf")], [pg(1, 1), pg(0, 2, 90), pg(-1, 0, 0, 200, 100), pg(0, 0), pg(0, 0)]), d = try Doc.load(b); ok(Engine.sizes(d).map { "\(Int($0.w))x\(Int($0.h))/\($0.rot)" }.joined(separator: " ") == "300x400/0 300x400/90 200x100/0 300x400/0 300x400/0", "sizes")
    let t = try plain(b); yes(t, "BBB2", "PAGE3", "PAGE1"); not(t, "PAGE2", "BBB1"); ok(Paper(b)?.count == 5, "drawn by the system")
}
test("removed pages leave nothing behind: text, fields, bookmarks") { let s = try D("form.pdf"); var t = try plain(try one([s], [pg(0, 0), pg(0, 2)])); yes(t, "PAGE1", "PAGE3", "VALUE1", "VALUE3"); not(t, "PAGE2", "VALUE2", "field2", "BOOKMARK2"); t = try plain(try one([s], [pg(0, 0), pg(0, 1), pg(0, 2)])); yes(t, "BOOKMARK2", "VALUE2", "field2") }
test("two documents with the same form: every field keeps its own value") { let d = try Doc.load(try one([try D("form.pdf"), try D("form.pdf")], [pg(0, 0), pg(1, 0), pg(1, 0)])), n = d.arr(d.sub(d.root, "AcroForm"), "Fields")!.l.map { d.text(d.dict($0), "T") }; ok(n == ["field1", "field1+2"], "names \(n)") }
test("metadata, scripts, attachments, comments and links") {
    let s = try D("hidden.pdf"), r = Engine.inspect(s), all = [pg(0, 0), pg(0, 1)]; ok(r.info.first { $0.k == "Author" }?.v == "Mario Rossi" && r.authors == ["Luigi Autore"] && r.files == ["nota-riservata.txt"] && r.scripts >= 2 && r.links == ["https://tracker.example/x"] && r.xmp.contains { $0.v == "TOOLXMP" } && r.comments == 1, "seen \(r)")
    let a = try one([s], all), t = try plain(a); not(t, "Mario Rossi", "Titolo segreto", "Programma X", "TOOLXMP", "SCRIPT", "ATTACHED", "nota-riservata", "ID-NOTA", "Luigi", "D:20260101", "pdf-lib"); yes(t, "COMMENTO", "tracker.example", "PAGE2"); let z = Engine.inspect(try Doc.load(a)); ok(z.info.count + z.xmp.count + z.files.count + z.scripts + z.actions == 0, "clean")
    not(try plain(try one([s], all) { $0.opts.clean.comments = true; $0.opts.clean.links = true }), "COMMENTO", "Luigi", "tracker.example"); yes(try plain(try one([s], all) { $0.opts.clean = .none }), "Mario Rossi", "nota-riservata", "ATTACHED"); not(try plain(try one([s, try D("two.pdf")], [pg(0, 0), pg(1, 0)])), "Luigi", "Mario Rossi")
}
test("password: AES-256, refused without it, restrictions") {
    let pw = "pàss wörd è lunga"
    for k in [LockOpts(open: pw, print: false, copy: false, edit: false), LockOpts(open: pw)] {
        let b = try one([try D("three.pdf")], [pg(0, 0), pg(0, 1), pg(0, 2)]) { $0.opts.lock = k }, raw = latin(b); ok(raw.contains("/AESV3") && !has(raw, "PAGE"), "encrypted"); for w in ["", "no"] { fails("password", "opened with " + w) { _ = try Doc.load(b, w) } }
        let d = try Doc.load(b, pw); ok(d.locked, "locked"); yes(try plain(b, pw), "PAGE2"); ok(Paper(b) == nil && Paper(b, pw)?.count == 3, "the system asks for it too")
    }
    fails("damaged", "junk") { _ = try Doc.load(Bytes("not a pdf".utf8)) }
}
test("texts, marks and pages turned") {
    let all = (0..<3).map { n -> PageJob in
        var p = pg(0, n, n * 90), t = Item(text: "Città è\nROW", size: 20, color: "#112233", align: "center", w: 200, h: 48), m = Item("mark"), r = Item("rect"); t.x = 150; t.y = 200; t.a = Double(-n * 90); for (x, c) in [(0, "#000000"), (1, "#ff0000")] { if x == 0 { m.x = 50; m.y = 50; m.w = 40; m.h = 10; m.color = c } else { r.x = 50; r.y = 50; r.w = 40; r.h = 10; r.color = c } }; p.items = [t, m, r]; return p
    }
    let b = try one([try D("three.pdf")], all) { var m = Marks(); m.num.on = true; m.num.style = "of"; m.num.from = 2; m.head.on = true; m.head.text = "Atto {n}/{N} {file}"; m.head.pos = "tr"; m.water.on = true; m.water.text = "Copia per Rossi"; $0.opts.marks = m; $0.vars["file"] = "contratto" }
    let t = try plain(b); yes(t, "ROW", "1 / 2", "2 / 2", "Atto 3/3 contratto", "Copia per Rossi", "Città è"); not(t, "3 / 3"); if let i = Paper(b)?.draw(1, 800, 600) { try? Data(Sys.png(i)).write(to: URL(fileURLWithPath: tmp + "marks.png")) }
}
test("split: groups, size limit, layout") {
    let s = try D("five.pdf"), all = (0..<5).map { pg(0, $0) }, r = try run([s], all) { $0.groups = [("a", [0, 1]), ("b", [4])] }; ok(r.count == 2 && r[0].name == "a", "names"); not(try plain(r[0].bytes), "PAGE5"); yes(try plain(r[1].bytes), "PAGE5")
    let size = Double(r[1].bytes.count) * 2.4, m = try run([s], all) { $0.maxBytes = Int(size) }; ok(m.count >= 2 && m.count < 5 && m.flatMap(\.pages) == [0, 1, 2, 3, 4] && m.allSatisfy { Double($0.bytes.count) <= size }, "size limit \(m.count)")
    let u = try one([s], all) { $0.opts.layout = LayoutOpts(up: 4) }; ok(try Doc.load(u).pageCount == 2, "4 up"); yes(try plain(u), "PAGE1", "PAGE5"); let d = Engine.sizes(try Doc.load(try one([s], all) { $0.opts.layout = LayoutOpts(up: 2) })); ok(d.count == 3 && d[0].w > d[0].h, "2 up")
}
test("forms become plain page content") { let t = try plain(try one([try D("form.pdf")], [pg(0, 0)]) { $0.opts.flatten = true }); yes(t, "VALUE1"); not(t, "/Widget", "/AcroForm") }
test("older versions and damaged files") { let d = try D("updated.pdf"); ok(d.old == 1, "old \(d.old)"); ok(try Doc.load(try one([d], [pg(0, 0)])).old == 0, "gone"); ok(try D("broken.pdf").pageCount == 3, "repaired") }
test("pictures: made lighter, one page each, not readable letters") {
    let s = try D("photo.pdf"), all = [pg(0, 0, 0, 595, 842)], a = try one([s], all).count, b = try one([s], all) { $0.opts.shrink = (96, 0.55) }.count; ok(b < a / 4, "\(a) -> \(b)"); let z = Engine.sizes(try Engine.pictures([try B("photo.png")]))[0]; ok(z.w == 480 && z.h == 360, "\(z)")
    for (t, pic) in [("Città “prova” € è", false), ("Letto ✓", true), ("Привет", true), ("日本", true)] { var q = pg(0, 0), i = Item(text: t, size: 12, w: 90, h: 14); i.x = 100; i.y = 100; q.items = [i]; ok(has(try plain(try one([try D("three.pdf")], [q])), "/SMask") == pic, t) }
}
test("personal data in a text") {
    func g(_ s: String, _ k: String, _ w: String...) { let r = Core.find(s, [k]).map { (s as NSString).substring(with: NSRange($0)) }; ok(r == w, "\(k): \(r)") }
    g("scrivi a anna.rossi@posta.it, grazie", "email", "anna.rossi@posta.it"); g("IBAN IT60 X054 2811 1010 0000 0123 456 intestato", "iban", "IT60 X054 2811 1010 0000 0123 456"); g("IBAN IT61 X054 2811 1010 0000 0123 456", "iban"); g("CF RSSMRA85T10A562S.", "cf", "RSSMRA85T10A562S"); g("carta 4111 1111 1111 1111 ok", "card", "4111 1111 1111 1111"); g("tel. +39 333 123 4567 o 06 1234567", "phone", "+39 333 123 4567", "06 1234567"); g("nato il 10/12/1985", "date", "10/12/1985"); ok(Core.find("Mario e mario", [], "MARIO") == [0..<5, 8..<13], "word")
}
test("text: paragraphs are found, changed with the same font and really taken out") {
    let s = try D("letter.pdf"), a = look(try Engine.single(s, 0, [])); ok(a.list.count == 2, "blocks \(a.list.count)"); let b = a.list[1]; ok(b.lines.count == 3 && b.styles[0].f.fam == "serif", "lines"); let w = Blocks.swap(b, "mario finto", "Luisa Nuova Dal Nome Lungo", whole: true, exact: false)!; ok(w.n == 2, "found")
    let c = Blocks.rewrite(b, w.parts)!; ok(c.other.count + c.none.count == 0 && c.puts.allSatisfy { if case .op = $0.font { return true }; return false }, "same font"); let e = Blocks.edit(a, [c]), z = look(try Engine.single(s, 0, [e])); ok(z.list[1].text.contains("Luisa Nuova Dal Nome Lungo asked"), z.list[1].text); ok(z.list[1].right <= b.limit + 3 && z.list[0].text == "Heading", "margins")
    var q = pg(0, 0, 0, 500, 400); q.edits = [e]; let f = try one([s], [q]); not(try plain(f), "Mario", "Finto"); ok(look(try Doc.load(f)).list[1].text.contains("Luisa"), "after saving"); ok(FontFile.make(b.styles[0].f, "Prova").map { CTFontManagerCreateFontDescriptorFromData($0 as CFData) != nil } ?? b.styles[0].f.missing, "its own font")
}
test("text: a second change, moving and deleting") {
    let s = try D("letter.pdf"), a = look(try Engine.single(s, 0, [])), e1 = Blocks.edit(a, [Blocks.shift(a.list[0], 30, -200)]), b = look(try Engine.single(s, 0, [e1])), h = b.list.first { $0.text == "Heading" }!; ok(abs(h.lines[0].s0 - a.list[0].lines[0].s0 - 30) < 0.1 && abs(h.lines[0].t - 140) < 0.1, "moved")
    let e2 = Blocks.edit(b, [Blocks.gone(b.list.first { $0 !== h }!)]); ok(look(try Engine.single(s, 0, [e1, e2])).list.map(\.text) == ["Heading"], "deleted"); ok(Blocks.rewrite(h, h.parts) == nil, "nothing written, nothing changed"); fails("edit", "wrong page") { _ = try Engine.single(s, 0, [TextEdit(total: 99, cuts: e1.cuts, puts: e1.puts)]) }
}
test("text: letters that no font has are reported") { ok(Blocks.rewrite(look(try D("letter.pdf")).list[0], [Part(0, "Heading 漢 ok")])!.none == ["漢"], "none") }
test("drawings and links; dangerous addresses are refused") {
    ok(Core.link("vaultsemplice.com/qr") == "https://vaultsemplice.com/qr" && Core.link("a@b.it") == "mailto:a@b.it" && Core.link("+39 000 111 222") == "tel:+39000111222", "good"); for s in ["javascript:alert(1)", "file:///c:/x", "data:text/html,x", "", "abc"] { ok(Core.link(s) == "", s) }
    func I(_ t: String) -> Item { var i = Item(t); i.x = 100; i.y = 100; i.w = 80; i.h = 40; i.color = "#d11a2a"; return i }; var pen = I("pen"), l1 = I("link"), l2 = I("link"), p = pg(0, 0); pen.pts = [Pt(-0.5, -0.5), Pt(0, 0.5), Pt(0.5, 0)]; l1.url = "example.com/a(b)"; l2.url = "javascript:alert(1)"; p.items = [I("line"), I("arrow"), I("oval"), I("rect"), pen, l1, l2]
    let t = try plain(try one([try D("three.pdf")], [p])); yes(t, "https://example.com/a%28b%29"); not(t, "javascript")
}
print("\n\(good) checks ok, \(bad) not"); exit(bad == 0 ? 0 : 1)
