import Foundation

/// A page of the new document. s: which file it comes from, -1 for a blank page or a picture; n: its number there. img: the page is only this picture.
public struct PageJob { public var s = -1, n = 0, rot = 0, items: [Item] = [], edits: [TextEdit] = [], img: Bytes?, w = 0.0, h = 0.0; public init(s: Int = -1, n: Int = 0, rot: Int = 0, w: Double = 0, h: Double = 0) { self.s = s; self.n = n; self.rot = rot; self.w = w; self.h = h } }
public struct CleanOpts: Equatable { public var info = true, js = true, files = true, exif = true, comments = false, links = false; public init() {}; public static var none: CleanOpts { var c = CleanOpts(); c.info = false; c.js = false; c.files = false; c.exif = false; return c } }
public struct LockOpts: Equatable { public var open = "", owner = "", print = true, copy = true, edit = true; public init(open: String = "", owner: String = "", print: Bool = true, copy: Bool = true, edit: Bool = true) { self.open = open; self.owner = owner; self.print = print; self.copy = copy; self.edit = edit } }
public struct LayoutOpts: Equatable { public var up = 1, paper = "a4", margin = 0.0; public init(up: Int = 1, paper: String = "a4", margin: Double = 0) { self.up = up; self.paper = paper; self.margin = margin } }
public struct BuildOpts { public var clean = CleanOpts(), flatten = false, pack = false, marks: Marks?, shrink: (dpi: Int, q: Double)?, lock: LockOpts?, layout: LayoutOpts?; public init() {} }
public struct Job { public var sources: [Doc] = [], pages: [PageJob] = [], assets: [String: Bytes] = [:], opts = BuildOpts(), groups: [(name: String, list: [Int])]?, maxBytes = 0, vars: [String: String] = [:]; public init() {} }
public struct OutFile { public let name: String, pages: [Int], bytes: Bytes }
public struct Report {
    public internal(set) var info: [(k: String, v: String)] = [], xmp: [(k: String, v: String)] = [], authors: [String] = [], links: [String] = [], files: [String] = [], cameras: [String] = [], hasXmp = false, id = false, bookmarks = false
    public internal(set) var scripts = 0, actions = 0, photos = 0, exif = 0, gps = 0, comments = 0, fields = 0, filled = 0, layers = 0, hiddenLayers = 0, signatures = 0, pages = 0
}
public typealias Tell = (String, Int, Int) -> Void

/// The whole work: pages, drawings, removal of hidden data, compression, password.
public enum Engine {
    static func rgb(_ h: String) -> String { let n = h.utf8.count == 7 && h.hasPrefix("#") ? Int(h.dropFirst(), radix: 16) ?? 0 : 0; return [n >> 16, n >> 8 & 255, n & 255].map { Put.num((Double($0) / 255 * 1e4).rounded() / 1e4) }.joined(separator: " ") }
    private static func sin(_ d: Double) -> Double { Foundation.sin(d * Double.pi / 180) }
    private static func cos(_ d: Double) -> Double { Foundation.cos(d * Double.pi / 180) }

    // ================================================================ pages from one or more documents
    private struct Pick { let d: Doc?, n: Int, make: ((Doc) throws -> Dict)? }
    /// A new document with these pages. Nothing of the pages left out comes with them.
    private static func take(_ list: [Pick], whole: Bool) throws -> Doc {
        let o = Doc.blank(); var src: [Doc] = []; for x in list { if let d = x.d, !src.contains(where: { $0 === d }) { src.append(d) } }
        let pages = src.map { $0.pageList() }; func at(_ d: Doc) -> Int { src.firstIndex { $0 === d }! }
        let imp = src.enumerated().map { i, d in Importer(d, o, Set(list.filter { $0.d === d }.map { pages[i][$0.n].ref })) }; var refs: [Int] = [], used = src.map { _ in Set<Int>() }
        for x in list {
            guard let d = x.d else { refs.append(o.add(try x.make!(o))); continue }; let i = at(d); guard let r = imp[i].copy(.ref(pages[i][x.n].ref)).ref else { throw PdfFail("damaged") }
            if used[i].insert(x.n).inserted { refs.append(r); continue }
            guard let first = o.dict(.ref(r)) else { throw PdfFail("damaged") }; let p = Dict(first), me = o.add(p); refs.append(me)
            if let an = o.arr(p, "Annots") {
                p["Annots"] = .arr(Arr(an.l.compactMap { v in
                    guard let ad = o.dict(v), o.name(ad, "Subtype") != "Popup" else { return nil }; let c = Dict(ad); c.remove("Popup"); c.remove("NM"); if c.has("P") { c["P"] = .ref(me) }; let cr = Value.ref(o.add(c))
                    if let up = o.sub(c, "Parent"), let kd = o.arr(up, "Kids") { up["Kids"] = .arr(Arr(kd.l + [cr])) }; return cr
                }))
            }
        }
        o.setPages(refs); let one = src.count == 1 ? src[0] : nil, lost = one == nil || used[0].count < pages[0].count, cat = o.root
        if let one, whole {
            let same = list.count == pages[0].count && list.enumerated().allSatisfy { $1.d === one && $1.n == $0 }, telling = ["StructTreeRoot", "MarkInfo", "Outlines", "Dests", "PageLabels", "Threads", "OpenAction"]
            for (k, v) in one.root.pairs where !["Type", "Pages", "AcroForm", "OCProperties"].contains(k) && !(lost && telling.contains(k)) && !(k == "PageLabels" && !same) { let c = imp[0].copy(v); if !c.isNull { cat[k] = c } }
            if lost, let nm = o.sub(cat, "Names") { let n = Dict(nm); n.remove("Dests"); cat["Names"] = .dict(n) }; let info = imp[0].copy(one.trailer["Info"]); if !info.isNull { o.trailer["Info"] = info }
        }
        if lost || !whole { for p in o.pageList() { p.p.remove("StructParents"); p.p.remove("B") } }
        layers(o, src, imp); form(o, src, imp, single: one != nil && whole); return o
    }
    private static func same(_ a: Value, _ b: Value) -> Bool { a.ref != nil && a.ref == b.ref }
    /// What was hidden in a document must stay hidden in the new one.
    private static func layers(_ o: Doc, _ src: [Doc], _ imp: [Importer]) {
        let all = zip(src, imp).compactMap { d, i in o.dict(i.copy(d.root["OCProperties"])) }; if all.isEmpty { return }; if all.count == 1 { o.root["OCProperties"] = .dict(all[0]); return }
        let def = Dict(["Name": .str(Str.of(""))]); var ocgs: [Value] = [], order: [Value] = []; let kinds = ["OFF", "ON", "AS", "RBGroups", "Locked"]; var parts: [String: [Value]] = [:]
        for p in all {
            let l = o.arr(p, "OCGs")?.l ?? [], d = o.sub(p, "D"); ocgs += l; order += o.arr(d, "Order")?.l ?? l; for k in kinds { parts[k, default: []] += o.arr(d, k)?.l ?? [] }
            if o.name(d, "BaseState") == "OFF" { let on = o.arr(d, "ON")?.l ?? []; parts["OFF"]! += l.filter { x in !on.contains { same($0, x) } } }
        }
        for k in kinds where !parts[k]!.isEmpty { def[k] = .arr(Arr(parts[k]!)) }; def["Order"] = .arr(Arr(order)); o.root["OCProperties"] = .dict(Dict(["OCGs": .arr(Arr(ocgs)), "D": .dict(def)]))
    }
    /// The form is built again from the boxes that are really on the pages.
    private static func form(_ o: Doc, _ src: [Doc], _ imp: [Importer], single: Bool) {
        var kidsOf: [Int: [Int]] = [:], roots: [Int] = []; func own(_ v: Value) -> Int? { var v = v; for _ in 0..<20 { guard let r = v.ref else { return nil }; if let q = o.objs[r], q.ref != nil { v = q } else { return r } }; return nil }
        for p in o.pageList() {
            guard let an = o.arr(p.p, "Annots") else { continue }
            for i in an.l.indices {
                guard let d = o.dict(an.l[i]), o.name(d, "Subtype") == "Widget" else { continue }; var at = own(an.l[i]) ?? { let r = o.add(d); an.l[i] = .ref(r); return r }()
                for _ in 0..<40 { guard let f = o.dict(.ref(at)), let up = own(f["Parent"]), o.dict(.ref(up)) != nil else { break }; if kidsOf[up]?.contains(at) != true { kidsOf[up, default: []].append(at) }; at = up }
                if !roots.contains(at) { roots.append(at) }
            }
        }
        for (n, all) in kidsOf { guard let f = o.dict(.ref(n)) else { continue }; var s = all, l: [Value] = []; for x in o.arr(f, "Kids")?.l ?? [] { if let r = own(x), let i = s.firstIndex(of: r) { s.remove(at: i); l.append(x) } }; f["Kids"] = .arr(Arr(l + s.map { .ref($0) })) }
        if roots.isEmpty { return }; let af = Dict(), dr = Dict(); var names = Set<String>(), need = false, da: Str?, sig = 0
        for (d, i) in zip(src, imp) {
            guard let f = d.sub(d.root, "AcroForm") else { continue }; if d.get(f, "NeedAppearances").bool == true { need = true }; da = da ?? d.get(f, "DA").str; sig |= d.int(f, "SigFlags")
            if let r = o.dict(i.copy(f["DR"])) { for (k, v) in r.pairs { guard let vd = o.dict(v) else { dr.add(k, v); continue }; let have = o.dict(dr[k]) ?? Dict(); if !dr.has(k) { dr[k] = .dict(have) }; for (q, x) in vd.pairs { have.add(q, x) } } }
            if single { for k in ["XFA", "CO", "Q"] { let v = i.copy(f[k]); if !v.isNull { af[k] = v } } }
        }
        for n in roots { guard let f = o.dict(.ref(n)) else { continue }; let t = o.text(f, "T"); if t.isEmpty { continue }; var u = t, k = 2; while !names.insert(u).inserted { u = "\(t)+\(k)"; k += 1 }; if u != t { f["T"] = .str(Str.of(u)) } }
        af["Fields"] = .arr(Arr(roots.map { .ref($0) })); if dr.count > 0 { af["DR"] = .dict(dr) }; if let da { af["DA"] = .str(Str(da.b)) }; if need { af["NeedAppearances"] = .bool(true) }; if sig != 0 { af["SigFlags"] = .int(sig) }; o.root["AcroForm"] = .ref(o.add(af))
    }

    // ================================================================ what is hidden
    private static let risky: Set<String> = ["JavaScript", "Launch", "SubmitForm", "ImportData", "GoToR", "GoToE", "Rendition", "RichMediaExecute"]
    private static func isJpeg(_ o: Doc, _ d: Dict) -> Bool { let f = o.get(d, "Filter"); return f.name == "DCTDecode" || f.arr?.count == 1 && o.of(f.arr!.l[0]).name == "DCTDecode" }
    private static func deep(_ o: Doc, _ d: Dict?, _ k: String) -> Value { var d = d; for _ in 0..<40 { guard let x = d else { break }; let v = o.get(x, k); if !v.isNull { return v }; d = o.sub(x, "Parent") }; return .null } // values that a form field takes from its parent
    private static let xmpHead = Re("<x:xmpmeta|<rdf:RDF"), xmpRow = Re(#"<(xmp:CreatorTool|pdf:Producer|xmpMM:DocumentID|xmpMM:InstanceID|photoshop:\w+|stEvt:softwareAgent|xmp:MetadataDate)>([^<]{1,160})<"#)

    public static func inspect(_ o: Doc) -> Report {
        var r = Report(); r.id = o.trailer.has("ID"); r.bookmarks = o.root.has("Outlines"); for (k, v) in o.sub(o.trailer, "Info")?.pairs ?? [] { let s = Doc.say(o.of(v)); if !isBlank(s) { r.info.append((k, String(s.prefix(200)))) } }
        var seen = Set<String>(); func url(_ u: String) { let u = String(u.prefix(300)); if !u.isEmpty, r.links.count < 200, !r.links.contains(u) { r.links.append(u) } }
        o.every { d, own in
            let type = o.name(d, "Type"), S = o.name(d, "S")
            if type == "Metadata", let m = own.stream { let x = String(decoding: (try? o.data(m)) ?? [], as: UTF8.self); if xmpHead.test(x) { r.hasXmp = true; for q in xmpRow.all(x) where r.xmp.count < 30 && seen.insert(q[0]!).inserted { r.xmp.append((q[1]!, q[2]!)) } } }
            if type == "Filespec" || d.has("EF") && type.isEmpty { var f = o.text(d, "UF"); if f.isEmpty { f = o.text(d, "F") }; if f.isEmpty { f = "?" }; if !r.files.contains(f) { r.files.append(f) } }
            if S == "JavaScript" { r.scripts += 1 } else if risky.contains(S) { r.actions += 1 }; if S == "URI" { url(o.text(d, "URI")) }; if type == "OCG" { r.layers += 1 }; if d.has("ByteRange") { r.signatures += 1 }
            if o.name(d, "Subtype") == "Image", let p = own.stream { r.photos += 1; if isJpeg(o, d) { let e = Core.exif(p.raw); if e.any { r.exif += 1 }; if e.gps { r.gps += 1 }; if !e.camera.isEmpty, !r.cameras.contains(e.camera) { r.cameras.append(e.camera) } } }
        }
        let pages = o.pageList(); r.pages = pages.count
        for p in pages { for x in o.arr(p.p, "Annots")?.l ?? [] {
            guard let d = o.dict(x) else { continue }; let sub = o.name(d, "Subtype")
            if sub == "Link" { url(o.text(o.sub(d, "A"), "URI")) } else if sub == "Widget" { r.fields += 1; if !["", "Off"].contains(Doc.say(deep(o, d, "V"))) { r.filled += 1 } } else if sub != "Popup" { r.comments += 1; let who = o.text(d, "T"); if !who.isEmpty, !r.authors.contains(who) { r.authors.append(who) } }
        } }
        r.hiddenLayers = o.arr(o.sub(o.sub(o.root, "OCProperties"), "D"), "OFF")?.count ?? 0; return r
    }

    private static func clean(_ o: Doc, _ c: CleanOpts) {
        let cat = o.root; func bad(_ a: Value) -> Bool { guard let d = o.dict(a) else { return false }; if risky.contains(o.name(d, "S")) { return true }; d.remove("Next"); return false }
        if c.info { o.trailer.remove("Info"); o.trailer.remove("ID"); cat.remove("SpiderInfo"); for (n, x) in o.objs where o.name(x.dict, "Type") == "Metadata" { o.objs[n] = .null }; o.every { d, _ in d.remove("Metadata"); if d.remove("PieceInfo") { d.remove("LastModified") } } }
        let names = o.sub(cat, "Names")
        if c.js { names?.remove("JavaScript"); if bad(cat["OpenAction"]) { cat.remove("OpenAction") }; if let af = o.sub(cat, "AcroForm") { af.remove("XFA"); af.remove("CO") }; o.every { d, _ in d.remove("AA"); if d.has("A"), bad(d["A"]) { d.remove("A") } } }
        if c.files { names?.remove("EmbeddedFiles"); cat.remove("Collection"); o.every { d, _ in d.remove("AF") } }
        if c.exif { for x in o.objs.values { if let s = x.stream, isJpeg(o, s.d) { s.raw = Core.cleanJpeg(s.raw) } } }
        for p in o.pageList() {
            if c.info { p.p.remove("Thumb") }; guard let an = o.arr(p.p, "Annots") else { continue }; var keep: [Value] = []
            for x in an.l {
                guard let d = o.dict(x) else { continue }; let sub = o.name(d, "Subtype"), web = sub == "Link" && o.name(o.sub(d, "A"), "S") == "URI"; d.remove("Popup"); if sub == "Popup" { continue } // these windows point to the original comment, with its author; readers make their own
                if c.files && sub == "FileAttachment" || c.links && web || c.comments && sub != "Link" && sub != "Widget" { continue }; if c.info { if sub != "Widget" { d.remove("T") }; d.remove("M"); d.remove("CreationDate"); d.remove("NM") }; keep.append(x)
            }
            if keep.isEmpty { p.p.remove("Annots") } else { p.p["Annots"] = .arr(Arr(keep)) }
        }
    }

    // ================================================================ drawing
    private static let faces = ["sans": ["Helvetica", "Helvetica-Bold"], "serif": ["Times-Roman", "Times-Bold"], "mono": ["Courier", "Courier-Bold"]]
    public static func textWidth(_ s: String, _ font: String, _ bold: Bool, _ size: Double) -> Double { Double(s.unicodeScalars.reduce(0) { $0 + PdfFont.stdWidth(font, bold, false, String($1)) }) * size / 1000 }
    private static func sharp(_ it: Item) -> Double { min(6, max(2, 1800 / max(it.w, it.h, 1))) }
    typealias Pic = (s: PdfStream, w: Int, h: Int)
    private final class Painter {
        let o: Doc, assets: [String: Bytes]; private var made: [String: Int] = [:], pics: [String: Int] = [:]
        init(_ o: Doc, _ assets: [String: Bytes]) { self.o = o; self.assets = assets }
        func once(_ k: String, _ f: () -> Dict) -> Int { if let r = made[k] { return r }; let r = o.add(f()); made[k] = r; return r }
        func picture(_ key: String, _ f: () throws -> Pic) rethrows -> Int { if let p = pics[key] { return p }; let r = o.add(try f().s); pics[key] = r; return r }
        func fromFile(_ b: Bytes) throws -> Pic {
            if b.count > 3, b[0] == 0xFF, b[1] == 0xD8, Core.exif(b).orientation == 1 {
                let s = Core.cleanJpeg(b); var i = 2
                while i + 9 < s.count, s[i] == 0xFF {
                    let m = s[i + 1], n = Int(s[i + 2]) << 8 | Int(s[i + 3]); if m == 0xFF { i += 1; continue }
                    if m >= 0xC0, m <= 0xCF, m != 0xC4, m != 0xC8, m != 0xCC {
                        let h = Int(s[i + 5]) << 8 | Int(s[i + 6]), w = Int(s[i + 7]) << 8 | Int(s[i + 8]), k = s[i + 9]; if s[i + 4] != 8 || w == 0 || h == 0 || ![1, 3, 4].contains(k) { break }
                        let d = head(w, h, k == 1 ? "DeviceGray" : k == 3 ? "DeviceRGB" : "DeviceCMYK"); d["Filter"] = .name("DCTDecode"); if k == 4 { d["Decode"] = .arr(.nums(1, 0, 1, 0, 1, 0, 1, 0)) }; return (PdfStream(d, s), w, h)
                    }
                    i += 2 + n
                }
            }
            guard let p = Sys.decode(b) else { throw PdfFail("picture") }; return fromPixels(p)
        }
        func head(_ w: Int, _ h: Int, _ cs: String) -> Dict { Dict(["Type": .name("XObject"), "Subtype": .name("Image"), "Width": .int(w), "Height": .int(h), "ColorSpace": .name(cs), "BitsPerComponent": .int(8)]) }
        func fromPixels(_ p: Pixels) -> Pic {
            let n = p.w * p.h; var c = Bytes(repeating: 0, count: n * 3), a = Bytes(repeating: 0, count: n), clear = false
            for i in 0..<n { c[i * 3] = p.rgba[i * 4]; c[i * 3 + 1] = p.rgba[i * 4 + 1]; c[i * 3 + 2] = p.rgba[i * 4 + 2]; a[i] = p.rgba[i * 4 + 3]; if a[i] != 255 { clear = true } }
            let d = head(p.w, p.h, "DeviceRGB"); if clear { d["SMask"] = .ref(o.add(Doc.pack(head(p.w, p.h, "DeviceGray"), a))) }; return (Doc.pack(d, c), p.w, p.h)
        }

        /// Adds drawings over a page without touching what is already there.
        func page(_ page: Dict, _ items: [Item]) throws {
            let a = o.area(page), res = Dict(o.sub(page, "Resources") ?? Dict()); var kinds: [String: Dict] = [:], b = "", names: [Int: String] = [:], links: [Value] = []
            func use(_ kind: String, _ r: Int) -> String { if let n = names[r] { return "/" + n }; if kinds[kind] == nil { kinds[kind] = Dict(o.sub(res, kind) ?? Dict()) }; let n = "VPs" + Core.uid(); names[r] = n; kinds[kind]![n] = .ref(r); return "/" + n }
            func gs(_ op: Double, _ bm: String = "") -> String { if op >= 1 && bm.isEmpty { return "" }; return use("ExtGState", once("gs\(op)\(bm)") { let g = Dict(["Type": .name("ExtGState"), "ca": .real(op), "CA": .real(op)]); if !bm.isEmpty { g["BM"] = .name(bm) }; return g }) + " gs " }
            for it in items {
                let cs = Engine.cos(-it.a), sn = Engine.sin(-it.a), cx = a.x + it.x, cy = a.y + a.h - it.y
                func at(_ lx: Double, _ ly: Double) -> Pt { Pt(cx + lx * cs + ly * sn, cy + lx * sn - ly * cs) }
                func P(_ lx: Double, _ ly: Double) -> String { let p = at(lx, ly); return "\(Put.num(p.x)) \(Put.num(p.y))" }
                func mat(_ lx: Double, _ ly: Double, _ w: Double = 1, _ h: Double = 1) -> String { [cs * w, sn * w, -sn * h, cs * h].map(Put.num).joined(separator: " ") + " " + P(lx, ly) }
                func pic(_ r: Int) { b += "q \(gs(it.op))\(mat(-it.w / 2, it.h / 2, it.w, it.h)) cm \(use("XObject", r)) Do Q\n" }
                let w = it.w / 2, h = it.h / 2
                switch it.t {
                case "text":
                    let rows = noCR(it.text).components(separatedBy: "\n"); if !rows.allSatisfy(PdfFont.latin) { pic(try picture("t\(it.text)|\(it.size)|\(it.font)|\(it.bold)|\(it.color)|\(it.align)|\(it.w)") { fromPixels(try Sys.text(it, sharp(it))) }); break } // letters outside the standard fonts: a sharp picture
                    let face = (faces[it.font] ?? faces["sans"]!)[it.bold ? 1 : 0], f = once("f" + face) { PageText.stdFont(face) }; b += "q \(gs(it.op))\(rgb(it.color)) rg BT \(use("Font", f)) \(Put.num(it.size)) Tf "
                    for (k, r) in rows.enumerated() where !r.isEmpty { let tw = textWidth(r, it.font, it.bold, it.size), x = it.align == "right" ? w - tw : it.align == "center" ? -tw / 2 : -w; b += "\(mat(x, -h + Double(k) * it.size * 1.2 + it.size * 0.95)) Tm <\(hex(PdfFont.winAnsi(r)))> Tj " }; b += "ET Q\n"
                case "image": if let file = assets[it.img] { pic(try picture("i" + it.img) { try fromFile(file) }) }
                case "mark": b += "q \(gs(1, "Multiply"))\(rgb(it.color.isEmpty ? "#ffe04d" : it.color)) rg \(P(-w, -h)) m \(P(w, -h)) l \(P(w, h)) l \(P(-w, h)) l h f Q\n"
                case "link":
                    let url = Core.link(it.url); if url.isEmpty { break }; let c = [at(-w, -h), at(w, -h), at(w, h), at(-w, h)], xs = c.map(\.x), ys = c.map(\.y)
                    links.append(.ref(o.add(Dict(["Type": .name("Annot"), "Subtype": .name("Link"), "Rect": .arr(.nums(xs.min()!, ys.min()!, xs.max()!, ys.max()!)), "Border": .arr(.nums(0, 0, 0)), "F": .int(4), "A": .dict(Dict(["Type": .name("Action"), "S": .name("URI"), "URI": .str(Str.of(url))]))]))))
                case "rect", "oval", "line", "arrow", "pen":
                    b += "q \(rgb(it.color)) RG \(Put.num(it.line > 0 ? it.line : 2)) w \(it.t == "rect" || it.t == "oval" ? 0 : 1) J \(it.t == "rect" ? 0 : 1) j\n"; var here = Pt(0, 0)
                    for s in Core.shape(it) {
                        switch s {
                        case .move(let p): b += P(p.x, p.y) + " m "; here = p
                        case .line(let p): b += P(p.x, p.y) + " l "; here = p
                        case .curve(let p, let q, let r): b += "\(P(p.x, p.y)) \(P(q.x, q.y)) \(P(r.x, r.y)) c "; here = r
                        case .quad(let q, let r): b += P(here.x + 2 * (q.x - here.x) / 3, here.y + 2 * (q.y - here.y) / 3) + " " + P(r.x + 2 * (q.x - r.x) / 3, r.y + 2 * (q.y - r.y) / 3) + " \(P(r.x, r.y)) c "; here = r
                        case .close: b += "h "
                        }
                    }
                    b += "\nS\nQ\n"
                default: break
                }
            }
            if !links.isEmpty { page["Annots"] = .arr(Arr((o.arr(page, "Annots")?.l ?? []) + links)) }; if b.isEmpty { return }; for (k, d) in kinds { res[k] = .dict(d) }; page["Resources"] = .dict(res); over(o, page, b)
        }
    }
    static func noCR(_ s: String) -> String { var o = String.UnicodeScalarView(); for c in s.unicodeScalars where c != "\r" { o.append(c) }; return String(o) }
    /// Instructions added after the ones of the page, with the graphics as they were at the start.
    private static func over(_ o: Doc, _ page: Dict, _ s: String) {
        let (open, under) = PageText.balance(o.content(page)), c = o.of(page["Contents"]); var l = [Value.ref(o.add(Doc.pack(String(repeating: "q ", count: under + 1) + "\n")))]
        if let a = c.arr { l += a.l } else if !c.isNull { l.append(page["Contents"]) }; l.append(.ref(o.add(Doc.pack("\n" + String(repeating: "Q ", count: open + 1) + "\n" + s)))); page["Contents"] = .arr(Arr(l))
    }

    // ================================================================ forms and comments become plain page
    private static func flatten(_ o: Doc) throws {
        let form = o.sub(o.root, "AcroForm"), need = o.get(form, "NeedAppearances").bool == true, paint = Painter(o, [:])
        for pg in o.pageList() {
            let p = pg.p; guard let an = o.arr(p, "Annots") else { continue }; var keep: [Value] = [], b = ""; let res = Dict(o.sub(p, "Resources") ?? Dict()), xo = Dict(o.sub(res, "XObject") ?? Dict())
            for x in an.l {
                guard let d = o.dict(x) else { continue }; let sub = o.name(d, "Subtype"); if sub == "Popup" { continue }; if sub == "Link" { keep.append(x); continue }; let w = sub == "Widget"; if o.int(d, "F") & (2 | 32) != 0 { if !w { keep.append(x) }; continue }
                var raw = o.sub(d, "AP")?["N"] ?? .null, ap = o.of(raw); if let states = ap.pure { var k = o.name(d, "AS"); if k.isEmpty { k = Doc.say(deep(o, d, "V")) }; raw = states[k]; ap = o.of(raw) }
                if w, need || ap.stream == nil, ["Tx", "Ch"].contains(Doc.say(deep(o, d, "FT"))), let made = try field(o, form, d, paint) { raw = .ref(made); ap = o.of(raw) }
                guard let s = ap.stream else { if !w { keep.append(x) }; continue }
                guard let r = o.nums(d["Rect"], 4), let bb = o.nums(s.d["BBox"], 4) else { continue }; let m = o.nums(s.d["Matrix"], 6) ?? [1, 0, 0, 1, 0, 0]; let rf = raw.ref ?? o.add(s)
                let pt = [(bb[0], bb[1]), (bb[2], bb[1]), (bb[2], bb[3]), (bb[0], bb[3])], xs = pt.map { $0.0 * m[0] + $0.1 * m[2] + m[4] }, ys = pt.map { $0.0 * m[1] + $0.1 * m[3] + m[5] }, x0 = xs.min()!, x1 = xs.max()!, y0 = ys.min()!, y1 = ys.max()!; if x1 - x0 <= 0 || y1 - y0 <= 0 { continue }
                let rx = min(r[0], r[2]), ry = min(r[1], r[3]), sx = abs(r[2] - r[0]) / (x1 - x0), sy = abs(r[3] - r[1]) / (y1 - y0); s.d["Type"] = .name("XObject"); s.d["Subtype"] = .name("Form"); if !s.d.has("Resources") { s.d["Resources"] = .dict(Dict(o.sub(form, "DR") ?? Dict())) }
                let n = "VPa" + Core.uid(); xo[n] = .ref(rf); b += "q \(Put.num(sx)) 0 0 \(Put.num(sy)) \(Put.num(rx - x0 * sx)) \(Put.num(ry - y0 * sy)) cm /\(n) Do Q\n"
            }
            if keep.isEmpty { p.remove("Annots") } else { p["Annots"] = .arr(Arr(keep)) }; if !b.isEmpty { res["XObject"] = .dict(xo); p["Resources"] = .dict(res); over(o, p, b) }
        }
        o.root.remove("AcroForm")
    }
    private static let daSize = Re(#"/([^\s/]+)\s+(-?[\d.]+)\s+Tf"#), daColor = Re(#"(?:[\d.]+\s+){1,4}(?:g|rg|k)\b"#)
    /// The look of a text box whose program left it to the reader.
    private static func field(_ o: Doc, _ form: Dict?, _ d: Dict, _ paint: Painter) throws -> Int? {
        let v = deep(o, d, "V"); var text = v.arr.map { $0.l.map { Doc.say(o.of($0)) }.joined(separator: "\n") } ?? v.stream.map { String(decoding: (try? o.data($0)) ?? [], as: UTF8.self) } ?? Doc.say(v); guard !text.isEmpty, let r = o.nums(d["Rect"], 4) else { return nil }
        let ff = deep(o, d, "Ff").int ?? 0; if ff & 8192 != 0 { text = String(repeating: "*", count: text.count) }; let many = ff & 4096 != 0 && Doc.say(deep(o, d, "FT")) == "Tx", w = abs(r[2] - r[0]), h = abs(r[3] - r[1]); var da = Doc.say(deep(o, d, "DA")); if da.isEmpty { da = o.text(form, "DA") }
        var size = daSize.first(da).flatMap { Double($0[2]!) } ?? 0; let col = daColor.first(da)?[0] ?? "0 g"
        text = noCR(text.replacingOccurrences(of: "\r\n", with: "\n").unicodeScalars.reduce(into: "") { $0.unicodeScalars.append($1 == "\r" ? "\n" : $1) }); if !many { text = text.replacingOccurrences(of: "\n", with: " ") }
        if size <= 0 { size = many ? min(12, h * 0.7) : min(12, max(4, h * 0.68)); if !many { while size > 4, textWidth(text, "sans", false, size) > w - 4 { size -= 0.5 } } }
        let res = Dict(); var b = "/Tx BMC q ", rows: [String] = []
        for para in text.components(separatedBy: "\n") { if !many { rows.append(para); continue }; var cur = ""; for word in para.components(separatedBy: " ") { let t = cur.isEmpty ? word : cur + " " + word; if !cur.isEmpty, textWidth(t, "sans", false, size) > w - 4 { rows.append(cur); cur = word } else { cur = t } }; rows.append(cur) }
        b += "1 1 \(Put.num(max(0, w - 2))) \(Put.num(max(0, h - 2))) re W n "; let al = deep(o, d, "Q").int ?? o.int(form, "Q")
        if rows.allSatisfy(PdfFont.latin) {
            res["Font"] = .dict(Dict(["VPt": .dict(PageText.stdFont("Helvetica"))])); b += "BT \(col) /VPt \(Put.num(size)) Tf "; var y = many ? h - 2 - size * 0.95 : (h - size) / 2 + size * 0.22, px = 0.0, py = 0.0
            for row in rows { let tw = textWidth(row, "sans", false, size), x = al == 1 ? (w - tw) / 2 : al == 2 ? w - 2 - tw : 2; b += "\(Put.num(x - px)) \(Put.num(y - py)) Td <\(hex(PdfFont.winAnsi(row)))> Tj "; px = x; py = y; y -= size * 1.2 }; b += "ET "
        } else {
            let it = Item(text: rows.joined(separator: "\n"), size: size, align: al == 1 ? "center" : al == 2 ? "right" : "left", w: w - 4, h: max(1, h - 2)), p = try paint.picture("f" + Core.uid()) { paint.fromPixels(try Sys.text(it, sharp(it))) }
            res["XObject"] = .dict(Dict(["VPi": .ref(p)])); b += "\(Put.num(it.w)) 0 0 \(Put.num(it.h)) 2 \(Put.num(many ? 1 : 1 - max(0, (h - size * 1.2) / 2))) cm /VPi Do "
        }
        return o.add(Doc.pack(Dict(["Type": .name("XObject"), "Subtype": .name("Form"), "BBox": .arr(.nums(0, 0, w, h)), "Resources": .dict(res)]), latinBytes(b + "Q EMC")))
    }

    // ================================================================ lighter pictures; one is replaced only when the new one is really lighter
    private static func channels(_ o: Doc, _ d: Dict) -> Int {
        let cs = o.get(d, "ColorSpace"); if let n = cs.name { return n == "DeviceRGB" ? 3 : n == "DeviceGray" ? 1 : 0 }; guard let a = cs.arr, a.count > 1 else { return 0 }
        switch o.of(a.l[0]).name { case "ICCBased": return o.int(o.dict(a.l[1]), "N"); case "CalRGB": return 3; case "CalGray": return 1; default: return 0 }
    }
    private static func shrink(_ o: Doc, _ dpi: Int, _ q: Double, _ tell: Tell?) throws {
        let most: Double = (o.pageList().map { let a = o.area($0.p); return max(a.w, a.h) }.max() ?? 0) / 72
        let cap = max(200, Int((min(most, 40) * Double(dpi)).rounded()))
        let list = o.objs.keys.sorted().compactMap { o.objs[$0]?.stream }.filter { o.name($0.d, "Subtype") == "Image" }
        let masks = Set(list.compactMap { o.get($0.d, "SMask").stream.map(ObjectIdentifier.init) })
        for (done, s) in list.enumerated() {
            try Task.checkCancellation(); tell?("pictures", done, list.count); let d = s.d; if masks.contains(ObjectIdentifier(s)) || s.raw.count < 8000 || d.has("Mask") || d.has("Decode") || o.get(d, "ImageMask").bool == true { continue }; let n = channels(o, d); if n != 1 && n != 3 { continue }
            try autoreleasepool {
                let p: Pixels
                if isJpeg(o, d) { guard let x = Sys.decode(Core.cleanJpeg(s.raw), turn: false) else { return }; p = x }
                else {
                    let w = o.int(d, "Width"), h = o.int(d, "Height"); guard o.int(d, "BitsPerComponent") == 8, w > 0, h > 0, w <= 32768, h <= 32768, w * h <= 200_000_000, let b = try? o.data(s), b.count >= w * h * n else { return }
                    var px = Bytes(repeating: 255, count: w * h * 4); for i in 0..<w * h { px[i * 4] = b[i * n]; px[i * 4 + 1] = b[i * n + (n == 3 ? 1 : 0)]; px[i * 4 + 2] = b[i * n + (n == 3 ? 2 : 0)] }; p = Pixels(w: w, h: h, rgba: px)
                }
                let k = min(1, Double(cap) / Double(max(p.w, p.h))), t = Sys.scale(p, Int((Double(p.w) * k).rounded()), Int((Double(p.h) * k).rounded())), j = Sys.jpeg(t, q); if j.isEmpty || Double(j.count) > Double(s.raw.count) * 0.92 { return }
                d.remove("DecodeParms"); d.remove("Metadata"); d["Filter"] = .name("DCTDecode"); d["Width"] = .int(t.w); d["Height"] = .int(t.h); d["BitsPerComponent"] = .int(8); if n != 3 { d["ColorSpace"] = .name("DeviceRGB") }; s.raw = j
            }
        }
    }

    // ================================================================ same paper for all the pages, or several pages on one sheet
    public static let paper: [String: (w: Double, h: Double)] = ["a4": (595.28, 841.89), "a5": (419.53, 595.28), "a3": (841.89, 1190.55), "letter": (612, 792), "legal": (612, 1008)]
    private static func layout(_ src: Doc, _ o: LayoutOpts) -> Doc {
        let out = Doc.blank(), imp = Importer(src, out, []), pages = src.pageList(), n = max(1, o.up), (pw, ph) = paper[o.paper] ?? paper["a4"]!, cols = n == 2 ? 2 : Int(Double(n).squareRoot().rounded()), rows = n / cols; var refs: [Int] = []
        for from in stride(from: 0, to: pages.count, by: n) {
            let set = pages[from..<min(from + n, pages.count)], dim = set.map { p in let a = src.area(p.p), r = src.turn(p.p); return (a: a, r: r, w: Core.flat(r) ? a.h : a.w, h: Core.flat(r) ? a.w : a.h) }
            let wide = n == 2 ? dim[0].w <= dim[0].h : dim[0].w > dim[0].h, W = wide ? ph : pw, H = wide ? pw : ph, c = n == 2 && !wide ? 1 : cols, l = n == 2 && !wide ? 2 : rows, gap = n > 1 ? 10 : o.margin, cw = (W - gap * Double(c + 1)) / Double(c), ch = (H - gap * Double(l + 1)) / Double(l), xo = Dict(); var b = ""
            for (k, pg) in set.enumerated() {
                let (a, r, w, h) = dim[k], body = src.content(pg.p); if body.isEmpty { continue }; let s = min(cw / w, ch / h); var x = gap + Double(k % c) * (cw + gap) + (cw - w * s) / 2, y = H - gap - Double(k / c) * (ch + gap) - (ch + h * s) / 2; if r == 90 || r == 180 { y += h * s }; if r == 180 || r == 270 { x += w * s }
                let rs = imp.copy(pg.p["Resources"]), g = imp.copy(pg.p["Group"]), d = Dict(["Type": .name("XObject"), "Subtype": .name("Form"), "BBox": .arr(.nums(a.x, a.y, a.x + a.w, a.y + a.h)), "Matrix": .arr(.nums(1, 0, 0, 1, -a.x, -a.y)), "Resources": rs.isNull ? .dict(Dict()) : rs]); if !g.isNull { d["Group"] = g }
                xo["P\(k)"] = .ref(out.add(Doc.pack(d, body))); let t = -Double(r); b += "q " + [cos(t) * s, sin(t) * s, -sin(t) * s, cos(t) * s, x, y].map(Put.num).joined(separator: " ") + " cm /P\(k) Do Q\n"
            }
            refs.append(out.add(Dict(["Type": .name("Page"), "MediaBox": .arr(.nums(0, 0, W, H)), "Resources": .dict(Dict(["XObject": .dict(xo)])), "Contents": .ref(out.add(Doc.pack(b)))])))
        }
        out.setPages(refs); layers(out, [src], [imp]); return out
    }

    // ================================================================ the whole job
    private static func sheet(_ d: Doc, _ w: Double, _ h: Double, _ img: Bytes?) throws -> Dict {
        let g = Dict(["Type": .name("Page"), "MediaBox": .arr(.nums(0, 0, w, h)), "Resources": .dict(Dict())]); guard let img else { return g }
        let im = d.add(try Painter(d, [:]).fromFile(img).s); g["Resources"] = .dict(Dict(["XObject": .dict(Dict(["Im": .ref(im)]))])); g["Contents"] = .ref(d.add(Doc.pack("q \(Put.num(w)) 0 0 \(Put.num(h)) 0 0 cm /Im Do Q"))); return g
    }
    /// Stops with CancellationError when the task that runs it is cancelled.
    public static func build(_ job: Job, _ tell: Tell? = nil) throws -> [OutFile] {
        let o = job.opts; tell?("pages", 0, 0)
        let doc = try take(job.pages.map { p in p.s >= 0 && p.img == nil ? Pick(d: job.sources[p.s], n: p.n, make: nil) : Pick(d: nil, n: 0) { try sheet($0, p.w, p.h, p.img) } }, whole: true), all = doc.pageList(), total = all.count; if total != job.pages.count { throw PdfFail("damaged") }
        for i in 0..<total { try Task.checkCancellation(); let p = job.pages[i], r = Core.turn(doc.turn(all[i].p) + p.rot); if r == 0 { all[i].p.remove("Rotate") } else { all[i].p["Rotate"] = .int(r) }; if p.img == nil { try PageText.apply(doc, all[i].p, p.edits) } }
        if o.flatten { try flatten(doc) }; tell?("write", 0, 0); clean(doc, o.clean); let paint = Painter(doc, job.assets)
        for i in 0..<total { try Task.checkCancellation(); let a = doc.area(all[i].p), items = job.pages[i].items.filter { $0.t != "hide" } + (o.marks.map { Core.marksOf($0, i, total, a.w, a.h, doc.turn(all[i].p), job.vars) } ?? []); if !items.isEmpty { try paint.page(all[i].p, items) } }
        if let s = o.shrink { try shrink(doc, s.dpi, s.q, tell) }

        func part(_ l: [Int]) throws -> Doc { try take(l.map { Pick(d: doc, n: $0, make: nil) }, whole: false) }; var sets = job.groups ?? [("", Array(0..<total))], files: [OutFile] = []
        if job.maxBytes > 0 { // sizes of the single pages, then groups that surely stay below
            sets = []; var sum = 0; for i in 0..<total { try Task.checkCancellation(); let s = try part([i]).save().count; if sets.isEmpty || Double(sum + s) > Double(job.maxBytes) * 0.98 { sets.append(("", [])); sum = 0 }; sets[sets.count - 1].list.append(i); sum += s }
        }
        for (g, (name, l)) in sets.enumerated() {
            try Task.checkCancellation(); tell?("save", g, sets.count); var d = l == Array(0..<total) ? doc : try part(l); if let lay = o.layout { d = layout(d, lay) }; let b: Bytes
            if let k = o.lock {
                let owner = !k.owner.isEmpty ? k.owner : !k.print || !k.copy || !k.edit ? Core.uid() + Core.uid() : k.open; b = try d.save(best: o.pack, key: Crypt.create(k.open, owner, print: k.print, copy: k.copy, edit: k.edit))
                if try Doc.load(b, k.open).pageCount != d.pageCount { throw PdfFail("lock") }; var refused = false; do { _ = try Doc.load(b) } catch let e as PdfFail where e.code == "password" { refused = true }; if !refused { throw PdfFail("lock") } // opened again with the password, refused without it
            } else { b = try d.save(best: o.pack) }
            files.append(OutFile(name: name, pages: l, bytes: b))
        }
        return files
    }

    /// One page on its own, with the changes made to its text.
    public static func single(_ src: Doc, _ n: Int, _ edits: [TextEdit]) throws -> Doc { let d = try take([Pick(d: src, n: n, make: nil)], whole: true); try PageText.apply(d, d.pageList()[0].p, edits); return d }
    /// A copy to be drawn on the screen: boxes of forms and comments are already part of the page.
    public static func view(_ src: Doc) throws -> Bytes { let d = try take((0..<src.pageCount).map { Pick(d: src, n: $0, make: nil) }, whole: true); try flatten(d); return try d.save() }
    public static func bytes(_ d: Doc) throws -> Bytes { try d.save() }
    /// Size and turn of every page.
    public static func sizes(_ d: Doc) -> [(w: Double, h: Double, rot: Int)] { d.pageList().map { let a = d.area($0.p); return (a.w, a.h, d.turn($0.p)) } }
    /// The size of a page made of this picture.
    public static func pictureSize(_ b: Bytes) throws -> (w: Double, h: Double) { let p = try Painter(Doc.blank(), [:]).fromFile(b), most = Double(max(p.w, p.h)), k = min(1, 1190 / most) * (most < 400 ? 1 : 0.75); return (max(20, Double(p.w) * k), max(20, Double(p.h) * k)) }
    /// Pictures become one page each.
    public static func pictures(_ list: [Bytes]) throws -> Doc { let d = Doc.blank(); d.setPages(try list.map { let (w, h) = try pictureSize($0); return d.add(try sheet(d, w, h, $0)) }); return d }
}
