import Foundation

/// The look shared by letters that are written together.
public final class Style {
    public let f: PdfFont, size: Double, color: String
    let op: Int, hs: Double, al: Double, lw: Double, tc: Double, tw: Double, mat: [Double], tr: Int
    init(f: PdfFont, op: Int, size: Double, mat: [Double], hs: Double, color: String, al: Double, tr: Int, lw: Double, tc: Double, tw: Double) { self.f = f; self.op = op; self.size = size; self.mat = mat; self.hs = hs; self.color = color; self.al = al; self.tr = tr; self.lw = lw; self.tc = tc; self.tw = tw }
    lazy var key = "\(f.id),\(Int((size * 100).rounded())),\(color),\(tr),\(al)," + mat.map { String(Int(($0 * 1000).rounded())) }.joined(separator: ",")
}
/// A letter with its place on the page.
public final class Glyph {
    let k: Int, i: Int, code: Int, len: Int; public let u: String, st: Style; let w: Double, skip: Double, adv: Double, dead: Bool, v: Bool
    public let x: Double, y: Double, body: Double
    var count = 0, sk = 0; public internal(set) var s = 0.0, t = 0.0
    let blank: Bool
    init(k: Int, i: Int, u: String, code: Int, len: Int, w: Double, skip: Double, x: Double, y: Double, adv: Double, body: Double, st: Style, dead: Bool, v: Bool = false) { self.k = k; self.i = i; self.u = u; self.code = code; self.len = len; self.w = w; self.skip = skip; self.x = x; self.y = y; self.adv = adv; self.body = body; self.st = st; self.dead = dead; self.v = v; blank = isBlank(u) }
    /// A space that is not written in the file, only seen.
    init(gapAt s: Double, _ t: Double, _ body: Double, _ st: Style) { k = 0; i = 0; u = " "; code = 0; len = 0; w = 0; skip = 0; x = 0; y = 0; adv = 0; self.body = body; self.st = st; dead = false; v = true; blank = true; self.s = s; self.t = t }
}
func isBlank(_ u: String) -> Bool { u.unicodeScalars.allSatisfy { $0.properties.isWhitespace } }
enum FontRef: Hashable { case op(Int), std(String) }
enum Bit { case move(Double), text(String) }
/// Letters to write. font: an instruction that uses it, or a standard font.
struct Piece { var m: [Double] = [], tr = 0, lw = 0.0, op = 1.0, size = 0.0, color = "#000000", font = FontRef.std("Helvetica"), items: [Bit] = [] }
struct Cut { let k: Int, from: Int, to: Int, count: Int, skip: Double }
/// A change to the text of a page.
public struct TextEdit: Identifiable { public let id = Core.uid(); var total = 0, cuts: [Cut] = [], puts: [Piece] = [] }

enum PageText {
    static func mul(_ m: [Double], _ n: [Double]) -> [Double] {
        let a = m[0] * n[0] + m[1] * n[2], b = m[0] * n[1] + m[1] * n[3], c = m[2] * n[0] + m[3] * n[2], d = m[2] * n[1] + m[3] * n[3]
        return [a, b, c, d, m[4] * n[0] + m[5] * n[2] + n[4], m[4] * n[1] + m[5] * n[3] + n[5]]
    }
    /// The bytes of a picture written inside the page are not instructions.
    private static func skipPicture(_ lx: inout Lexer) throws {
        loop: while true { switch try lx.read() { case .end, .word("ID"): break loop; default: break } }
        let s = lx.b; var i = lx.i + 1
        while i + 2 < s.count {
            if Lexer.white(s[i]), s[i + 1] == 69, s[i + 2] == 73, i + 3 >= s.count || Lexer.white(s[i + 3]) { var text = true, q = i + 3; while q < min(s.count, i + 13) { if s[q] > 126 || s[q] < 32 && !Lexer.white(s[q]) { text = false }; q += 1 }; if text { break } }
            i += 1
        }
        lx.i = min(s.count, i + 3)
    }
    /// How many saved states a page leaves open, and how many it closes without having opened them.
    static func balance(_ s: Bytes) -> (open: Int, under: Int) {
        var lx = Lexer(s), open = 0, under = 0
        while let t = try? lx.read() {
            if case .end = t { break }; guard case .word(let w) = t else { continue }
            if w == "q" { open += 1 } else if w == "Q" { if open > 0 { open -= 1 } else { under += 1 } } else if w == "BI" { if (try? skipPicture(&lx)) == nil { break } }
        }
        return (open, under)
    }
    private struct State { var ctm = [1.0, 0, 0, 1, 0, 0], tc = 0.0, tw = 0.0, th = 1.0, lead = 0.0, rise = 0.0, fs = 0.0, al = 1.0, lw = 1.0, tr = 0, font = Value.null, color = "#000000", cs = Value.null }
    struct Show { let k: Int, op: String, args: [Value], font: Value }
    private struct Marked { let a: Int, z: Int, args: [Value]; var done = false }
    struct Run { var text: Bytes, changed = false, res: Dict, open: Int, under: Int }
    /// The same font wherever it is written: by number, or by identity when it is inside the page.
    enum Key: Hashable { case ref(Int), own(ObjectIdentifier); init?(_ v: Value) { switch v { case .ref(let n): self = .ref(n); case .dict(let d): self = .own(ObjectIdentifier(d)); default: return nil } } }

    static func rgbHex(_ r: Double, _ g: Double, _ b: Double) -> String { hexOf(r) + hexOf(g).dropFirst() + hexOf(b).dropFirst() }
    private static func hexOf(_ x: Double) -> String { "#" + hex([UInt8((min(1, max(0, x)) * 255).rounded(.toNearestOrEven))]) }

    /// Goes through a page as it is drawn. on: may return what replaces an instruction that shows text. glyphs: gets every letter.
    static func walk(_ doc: Doc, _ page: Dict, on: ((Show) throws -> String?)? = nil, glyph: ((Glyph) -> Void)? = nil) throws -> (run: Run, count: Int) {
        var count = 0, fonts: [Key: PdfFont] = [:]
        func fontOf(_ raw: Value) -> PdfFont? { guard let key = Key(raw), let d = doc.dict(raw) else { return nil }; if let f = fonts[key] { return f }; let f = PdfFont.read(doc, d, "f\(fonts.count)"); fonts[key] = f; return f }
        func cmyk(_ c: Double, _ m: Double, _ y: Double, _ k: Double) -> String { rgbHex((1 - c) * (1 - k), (1 - m) * (1 - k), (1 - y) * (1 - k)) }
        func colour(_ cs: Value, _ a: [Value]) -> String {
            let n = a.compactMap(\.number), v = doc.of(cs), kind = v.name ?? v.arr?.l.first.flatMap { doc.of($0).name } ?? ""
            if n.isEmpty || kind == "Pattern" || kind == "Indexed" { return "#000000" }; if kind == "Separation" || kind == "DeviceN" { let t = 1 - n.max()!; return rgbHex(t, t, t) }; if kind == "Lab" { let t = n[0] / 100; return rgbHex(t, t, t) }
            return n.count >= 4 ? cmyk(n[0], n[1], n[2], n[3]) : n.count == 3 ? rgbHex(n[0], n[1], n[2]) : rgbHex(n[0], n[0], n[0])
        }
        func go(_ s: Bytes, _ res: Dict, _ start: State, _ deep: Int) throws -> Run {
            var lx = Lexer(s), st = start, args: [Value] = [], stack: [State] = [], marks: [Marked] = [], swaps: [Int: (z: Int, t: Bytes)] = [:], own = res, under = 0, from = -1
            var tm = [1.0, 0, 0, 1, 0, 0], tl = tm
            func move(_ x: Double, _ y: Double) { tl = mul([1, 0, 0, 1, x, y], tl); tm = tl }
            func N(_ i: Int) -> Double { i >= 0 && i < args.count ? doc.num(args[i]) : 0 }
            while true {
                lx.skip(); let a = lx.i; guard let t = try? lx.read() else { break }; let w: String
                switch t {
                case .end: w = ""
                case .value(let v): if args.isEmpty { from = a }; args.append(v); if args.count > 60000 { args = [] }; continue
                case .word(let x): w = x
                default: continue
                }
                if case .end = t { break }; if args.isEmpty { from = a }
                func nm() -> String? { for x in args { if let n = x.name { return n } }; return nil }
                switch w {
                case "q": stack.append(st)
                case "Q": if let p = stack.popLast() { st = p } else { under += 1 }
                case "cm": if args.count >= 6 { st.ctm = mul((0..<6).map(N), st.ctm) }
                case "BT": tm = [1, 0, 0, 1, 0, 0]; tl = tm
                case "Tm": tm = (0..<6).map(N); tl = tm
                case "Td": move(N(0), N(1))
                case "TD": st.lead = -N(1); move(N(0), N(1))
                case "T*": move(0, -st.lead)
                case "TL": st.lead = N(0)
                case "Tc": st.tc = N(0)
                case "Tw": st.tw = N(0)
                case "Tz": st.th = N(0) / 100
                case "Ts": st.rise = N(0)
                case "Tr": st.tr = Doc.whole(N(0))
                case "w": st.lw = N(0)
                case "Tf": st.font = nm().flatMap { doc.sub(res, "Font")?[$0] } ?? .null; st.fs = N(args.count - 1)
                case "gs":
                    if let n = nm(), let g = doc.sub(doc.sub(res, "ExtGState"), n) { if g.has("ca") { st.al = doc.num(g["ca"], 1) }; if g.has("LW") { st.lw = doc.num(g["LW"], 1) }; if let gf = doc.arr(g, "Font"), gf.count > 1 { st.font = gf.l[0]; st.fs = doc.num(gf.l[1]) } }
                case "g": st.cs = .null; st.color = rgbHex(N(0), N(0), N(0))
                case "rg": st.cs = .null; st.color = rgbHex(N(0), N(1), N(2))
                case "k": st.cs = .null; st.color = cmyk(N(0), N(1), N(2), N(3))
                case "cs": if let n = nm() { let v = doc.sub(res, "ColorSpace")?[n] ?? .null; st.cs = v.isNull ? .name(n) : v } else { st.cs = .null }; st.color = "#000000"
                case "sc", "scn": st.color = colour(st.cs, args)
                case "BDC", "BMC": marks.append(Marked(a: from, z: lx.i, args: args))
                case "EMC": _ = marks.popLast()
                case "BI": if (try? skipPicture(&lx)) == nil { lx.i = s.count }
                case "Tj", "TJ", "'", "\"":
                    if w == "\"" { st.tw = N(0); st.tc = N(1) }; if w == "'" || w == "\"" { move(0, -st.lead) }; let k = count; count += 1
                    if let glyph { tm = letters(st, tm, args, w, k, fontOf(st.font), glyph) }
                    guard let r = try on?(Show(k: k, op: w, args: args, font: st.font)) else { break }
                    swaps[from] = (lx.i, latinBytes(r))
                    for i in marks.indices where !marks[i].done { // the spoken description would still tell the old words
                        marks[i].done = true; let m = marks[i]; if m.args.count < 2 { continue }; let secret = ["ActualText", "Alt", "E"]
                        if let pd = m.args[1].pure { if secret.contains(where: pd.has) { let c = Dict(pd); secret.forEach { c.remove($0) }; var o = Bytes(); Put.value(&o, m.args[0]); o.append(32); Put.dict(&o, c); Put.asc(&o, " BDC"); swaps[m.a] = (m.z, o) } }
                        else if let pn = m.args[1].name, let po = doc.sub(doc.sub(res, "Properties"), pn) { secret.forEach { po.remove($0) } }
                    }
                case "Do":
                    guard deep < 12, let n = nm(), let x = doc.get(doc.sub(res, "XObject"), n).stream, doc.name(x.d, "Subtype") == "Form" else { break }
                    var inner = st; if let mx = doc.nums(x.d["Matrix"], 6) { inner.ctm = mul(mx, inner.ctm) }; let r = try go((try? doc.data(x)) ?? [], doc.sub(x.d, "Resources") ?? res, inner, deep + 1)
                    if r.changed { // a copy, because the same object may be used elsewhere
                        let nd = Dict(x.d); for q in ["Metadata", "PieceInfo", "LastModified", "StructParent", "StructParents"] { nd.remove(q) }; nd["Resources"] = .dict(r.res); let name = "VPx" + Core.uid(), rf = doc.add(Doc.pack(nd, r.text))
                        if own === res { own = Dict(res) }; let xo = Dict(doc.sub(own, "XObject") ?? Dict()); xo[name] = .ref(rf); own["XObject"] = .dict(xo); swaps[from] = (lx.i, Bytes("/\(name) Do".utf8))
                    }
                default: break
                }
                args.removeAll(keepingCapacity: true)
            }
            if swaps.isEmpty { return Run(text: s, res: own, open: stack.count, under: under) }
            var o = Bytes(), at = 0; for a in swaps.keys.sorted() { let (z, t) = swaps[a]!; if a < at { continue }; o += s[at..<a]; o.append(32); o += t; o.append(32); at = z }; o += s[at...]
            return Run(text: o, changed: true, res: own, open: stack.count, under: under)
        }
        let run = try go(doc.content(page), doc.sub(page, "Resources") ?? Dict(), State(), 0); return (run, count)
    }

    private static func parts(_ op: String, _ args: [Value]) -> [Value] { op == "TJ" ? args.lazy.compactMap(\.arr).first?.l ?? [] : args.last { $0.str != nil }.map { [$0] } ?? [] }
    private static func letters(_ st: State, _ tm: [Double], _ args: [Value], _ op: String, _ k: Int, _ font: PdfFont?, _ out: (Glyph) -> Void) -> [Double] {
        guard let f = font else { return tm }; if f.op < 0 { f.op = k }
        let m = mul(tm, st.ctm), trm = mul([st.fs * st.th, 0, 0, st.fs, 0, st.rise], m), size = hypot(trm[2], trm[3]), along = hypot(m[0], m[1]), z = size == 0 ? 1 : size; var unit = hypot(trm[0], trm[1]); if unit == 0 { unit = 1 }
        let style = Style(f: f, op: k, size: size, mat: [trm[0] / z, trm[1] / z, trm[2] / z, trm[3] / z], hs: unit / z, color: st.color, al: st.al, tr: st.tr == 2 ? 2 : 0, lw: st.lw * hypot(st.ctm[2], st.ctm[3]), tc: st.tc * st.th * along, tw: st.tw * st.th * along)
        let dead = st.tr == 3 || st.tr == 7 || f.type3 || f.vertical || size == 0, way = st.fs * st.th < 0 ? -1.0 : 1.0; var x = 0.0, l: [Glyph] = []
        for e in parts(op, args) {
            if let n = e.number { x -= n / 1000 * st.fs * st.th; continue }; guard let s = e.str else { continue }
            f.codes(s.b) { code, len in
                let w = f.width(code), gap = st.tc + (len == 1 && code == 32 ? st.tw : 0), adv = (w / 1000 * st.fs + gap) * st.th, u = f.letter(code); if !u.isEmpty, f.seen[u] == nil { f.seen[u] = (code, w) }
                l.append(Glyph(k: k, i: l.count, u: u, code: code, len: len, w: w, skip: w + (st.fs != 0 ? gap / st.fs * 1000 : 0), x: m[0] * x + m[2] * st.rise + m[4], y: m[1] * x + m[3] * st.rise + m[5], adv: adv * along * way, body: w / 1000 * unit, st: style, dead: dead)); x += adv
            }
        }
        for g in l { g.count = l.count; out(g) }; return mul([1, 0, 0, 1, x, 0], tm)
    }
    static func read(_ doc: Doc, _ page: Dict) -> (glyphs: [Glyph], total: Int) { var l: [Glyph] = []; let n = (try? walk(doc, page, glyph: { l.append($0) }).count) ?? 0; return (l, n) }

    /// The letters go away, the space they took stays: what follows on the same line does not move.
    private static func without(_ o: Show, _ cuts: [Cut], _ f: PdfFont) throws -> String {
        var body: [String] = [], n = 0
        for x in parts(o.op, o.args) {
            if let v = x.number { body.append(Put.num(v)); continue }; guard let s = x.str else { continue }; var keep = Bytes(), at = 0
            f.codes(s.b) { _, len in
                if let c = cuts.first(where: { n >= $0.from && n < $0.to }) { if !keep.isEmpty { body.append("<\(hex(keep))>"); keep = [] }; if n == c.from { body.append(Put.num(c.skip)) } } else { keep += s.b[at..<at + len] }
                n += 1; at += len
            }
            if !keep.isEmpty { body.append("<\(hex(keep))>") }
        }
        if n != cuts[0].count { throw PdfFail("edit") }; func A(_ i: Int) -> String { Put.num(i < o.args.count ? o.args[i].number ?? 0 : 0) }
        return (o.op == "'" ? "T* " : o.op == "\"" ? "\(A(0)) Tw \(A(1)) Tc T* " : "") + "[\(body.joined(separator: " "))] TJ"
    }
    static func stdFont(_ name: String) -> Dict { let d = Dict(["Type": .name("Font"), "Subtype": .name("Type1"), "BaseFont": .name(name)]); if name != "Symbol" && name != "ZapfDingbats" { d["Encoding"] = .name("WinAnsiEncoding") }; return d }

    static func apply(_ doc: Doc, _ page: Dict, _ edits: [TextEdit]) throws {
        var std: [String: Int] = [:]; if edits.isEmpty { return }
        for e in edits {
            let cuts = Dictionary(grouping: e.cuts, by: \.k); var need = Set<Int>(); for p in e.puts { if case .op(let k) = p.font { need.insert(k) } }; var fonts: [Int: Value] = [:], read: [Key: PdfFont] = [:]
            let (r, count) = try walk(doc, page, on: { o in
                if need.contains(o.k), !o.font.isNull { fonts[o.k] = o.font }; guard let c = cuts[o.k] else { return nil }; guard let key = Key(o.font), let fd = doc.dict(o.font) else { throw PdfFail("edit") }
                let f = read[key] ?? PdfFont.read(doc, fd, ""); read[key] = f; return try without(o, c, f)
            })
            if count != e.total { throw PdfFail("edit") }
            let res = Dict(r.res), fo = Dict(doc.sub(res, "Font") ?? Dict()), gs = Dict(doc.sub(res, "ExtGState") ?? Dict()); var fnames: [Key: String] = [:], gnames: [String: String] = [:], tail = ""
            for p in e.puts {
                let f: Value; var body: [String] = []
                switch p.font {
                case .op(let k): guard let q = fonts[k] else { throw PdfFail("edit") }; f = q; for x in p.items { switch x { case .move(let d): body.append(Put.num(d)); case .text(let h): body.append("<\(h)>") } }
                case .std(let n): let rf = std[n] ?? doc.add(stdFont(n)); std[n] = rf; f = .ref(rf); for x in p.items { switch x { case .move(let d): body.append(Put.num(d)); case .text(let t): body.append("<\(hex(PdfFont.winAnsi(t)))>") } }
                }
                guard let key = Key(f) else { throw PdfFail("edit") }; if fnames[key] == nil { let n = "VPf" + Core.uid(); fnames[key] = n; fo[n] = f }
                let rgb = Engine.rgb(p.color); tail += "q "
                if p.op < 1 { let o = Put.num(p.op); if gnames[o] == nil { let n = "VPg" + Core.uid(); gnames[o] = n; gs[n] = .dict(Dict(["Type": .name("ExtGState"), "ca": .real(p.op), "CA": .real(p.op)])) }; tail += "/\(gnames[o]!) gs " }
                tail += "BT \(rgb) rg " + (p.tr == 2 ? "\(rgb) RG \(Put.num(p.lw > 0 ? p.lw : 0.3)) w 2 Tr " : "0 Tr ") + "/\(fnames[key]!) \(Put.num(p.size)) Tf \(p.m.map(Put.num).joined(separator: " ")) Tm [\(body.joined(separator: " "))] TJ ET Q\n"
            }
            res["Font"] = .dict(fo); res["ExtGState"] = .dict(gs); page["Resources"] = .dict(res)
            let pre = Bytes((String(repeating: "q ", count: r.under + 1) + "\n").utf8), post = Bytes(("\n" + String(repeating: "Q ", count: r.open + 1) + "\n" + tail).utf8)
            page["Contents"] = .ref(doc.add(Doc.pack(Dict(), pre + r.text + post)))
        }
        doc.every { d, _ in if d["Type"].name == "StructElem" { d.remove("ActualText"); d.remove("Alt"); d.remove("E") } }
    }
}
