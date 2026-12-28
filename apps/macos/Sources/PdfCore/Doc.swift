import Foundation

func find(_ b: Bytes, _ w: StaticString, _ from: Int, _ to: Int) -> Int {
    let n = w.utf8CodeUnitCount, z = min(to, b.count) - n; if from > z || from < 0 { return -1 }
    return b.withUnsafeBufferPointer { p in
        let base = p.baseAddress!, q = w.utf8Start; var i = from
        while i <= z {
            guard let hit = memchr(base + i, Int32(q[0]), z - i + 1) else { return -1 }
            i = base.distance(to: hit.assumingMemoryBound(to: UInt8.self)); if memcmp(base + i, q, n) == 0 { return i }; i += 1
        }
        return -1
    }
}

/// A PDF in memory. Reading repairs what can be repaired; writing keeps only what the pages really use.
public final class Doc {
    var objs: [Int: Value] = [:]
    var trailer = Dict()
    /// The file asked for a password.
    public private(set) var locked = false
    /// Earlier versions of the document still inside the file.
    public private(set) var old = 0
    private var next = 1

    // ---------------------------------------------------------------- values
    func of(_ v: Value) -> Value {
        var x = v; for _ in 0..<40 { guard case .ref(let n) = x else { return x }; x = objs[n] ?? .null }
        return .null
    }
    func get(_ d: Dict?, _ k: String) -> Value { d.map { of($0[k]) } ?? .null }
    func dict(_ v: Value) -> Dict? { of(v).dict }
    func sub(_ d: Dict?, _ k: String) -> Dict? { get(d, k).dict }
    func arr(_ d: Dict?, _ k: String) -> Arr? { get(d, k).arr }
    func name(_ d: Dict?, _ k: String) -> String { get(d, k).name ?? "" }
    func text(_ d: Dict?, _ k: String) -> String { Doc.say(get(d, k)) }
    static func say(_ v: Value) -> String { switch v { case .str(let s): return s.text; case .name(let n): return n; default: return "" } }
    static func whole(_ f: Double) -> Int { f.isFinite ? Int(max(-9e15, min(9e15, f))) : 0 }
    func int(_ d: Dict?, _ k: String, _ def: Int = 0) -> Int { switch get(d, k) { case .int(let n): return n; case .real(let f): return Doc.whole(f); default: return def } }
    func num(_ v: Value, _ def: Double = 0) -> Double { of(v).number ?? def }
    func nums(_ v: Value, _ n: Int) -> [Double]? { guard let a = of(v).arr, a.count >= n else { return nil }; return a.l.prefix(n).map { num($0) } }
    func add(_ v: Value) -> Int { while objs[next] != nil { next += 1 }; objs[next] = v; next += 1; return next - 1 }
    func add(_ d: Dict) -> Int { add(.dict(d)) }
    func add(_ s: PdfStream) -> Int { add(.stream(s)) }
    var root: Dict { dict(trailer["Root"]) ?? Dict() }

    /// Every dictionary of the file, also those written inside another one. own: the object, when it is not inside another.
    func every(_ f: (Dict, Value) -> Void) {
        func inner(_ v: Value, _ deep: Int) { switch v { case .dict, .arr: walk(v, .null, deep) default: break } }
        func walk(_ o: Value, _ own: Value, _ deep: Int) {
            if deep > 40 { return }
            if let d = o.dict { f(d, own); for v in d.values { inner(v, deep + 1) } } else if let a = o.arr { for v in a.l { inner(v, deep + 1) } }
        }
        for n in objs.keys.sorted() { if let o = objs[n] { walk(o, o, 0) } }
    }

    // ---------------------------------------------------------------- streams
    /// The content without its compression, or nil when it is a picture format (JPEG, fax…).
    func data(_ s: PdfStream) throws -> Bytes? {
        var f = get(s.d, "Filter"), p = get(s.d, "DecodeParms"); if f.isNull { f = get(s.d, "F") }; if p.isNull { p = get(s.d, "DP") }
        let fl = f.arr.map { $0.l.map { of($0).name ?? "" } } ?? f.name.map { [$0] } ?? []
        var b = s.raw
        for (i, w) in fl.enumerated() {
            let d = p.arr.map { i < $0.count ? dict($0.l[i]) : nil } ?? (i == 0 ? p.dict : nil)
            switch w {
            case "FlateDecode", "Fl": b = try Filters.inflate(b)
            case "LZWDecode", "LZW": b = try Filters.lzw(b, int(d, "EarlyChange", 1))
            case "ASCII85Decode", "A85": b = Filters.a85(b)
            case "ASCIIHexDecode", "AHx": b = Filters.ahex(b)
            case "RunLengthDecode", "RL": b = Filters.runLength(b)
            case "Crypt": continue
            default: return nil
            }
            if ["FlateDecode", "Fl", "LZWDecode", "LZW"].contains(w) { b = Filters.unpredict(b, int(d, "Predictor", 1), int(d, "Colors", 1), int(d, "BitsPerComponent", 8), int(d, "Columns", 1)) }
        }
        return b
    }
    static func pack(_ d: Dict, _ data: Bytes) -> PdfStream { d.remove("DecodeParms"); d["Filter"] = .name("FlateDecode"); return PdfStream(d, Filters.deflate(data)) }
    static func pack(_ s: String) -> PdfStream { pack(Dict(), latinBytes(s)) }

    // ---------------------------------------------------------------- reading
    private struct Place { var kind = 0, at = 0, gen = 0 }
    private var b = Bytes(), places: [Int: Place] = [:], seenX = Set<Int>(), opening = Set<Int>(), crypt: Crypt?, lockObj = 0, pending: [Int]?
    private var packs: [Int: (data: Bytes, at: [Int: Int])] = [:]

    public static func load(_ file: Bytes, _ password: String = "") throws -> Doc {
        let start = PdfCore.find(file, "%PDF-", 0, min(file.count, 4096)); if start < 0 { throw PdfFail("damaged") }
        let bytes = start > 0 ? Bytes(file[start...]) : file // something was written before the document
        var marks = 0, i = PdfCore.find(bytes, "startxref", 0, bytes.count); while i >= 0 { marks += 1; i = PdfCore.find(bytes, "startxref", i + 9, bytes.count) }
        let lin = PdfCore.find(bytes, "/Linearized", 0, min(2048, bytes.count)) >= 0
        var d = Doc()
        do { try d.readAll(bytes, password, repair: false); if d.pageList().isEmpty { throw PdfFail("damaged") } }
        catch let e as PdfFail {
            if e.code == "password" || e.code == "memory" { throw e }
            d = Doc(); try d.readAll(bytes, password, repair: true); if d.pageList().isEmpty { throw PdfFail("damaged") }
        }
        d.old = max(0, marks - 1 - (lin ? 1 : 0)); d.b = []; d.packs = [:]; return d
    }
    private func readAll(_ file: Bytes, _ password: String, repair: Bool) throws {
        b = file
        if repair { try scan() } else {
            var s = -1, i = PdfCore.find(b, "startxref", 0, b.count); while i >= 0 { s = i; i = PdfCore.find(b, "startxref", i + 9, b.count) }
            if s < 0 { throw PdfFail("damaged") }; var l = Lexer(b, s + 9); guard let at = try l.int() else { throw PdfFail("damaged") }; try table(at)
        }
        guard trailer["Root"].ref != nil else { throw PdfFail("damaged") }
        let enc = trailer["Encrypt"]
        if !enc.isNull {
            if let r = enc.ref { lockObj = r; _ = try fetch(r) }
            if let e = dict(enc) {
                locked = true; for x in e.values { if let r = x.ref { _ = try fetch(r) } }
                let id = arr(trailer, "ID")?.l.first.flatMap { of($0).str?.b } ?? []; crypt = try Crypt.open(self, e, id, password)
            }
        }
        for n in places.keys.sorted() where places[n]!.kind == 1 { _ = try fetch(n) }
        for n in places.keys.sorted() where places[n]!.kind == 2 { _ = try fetch(n) }
        trailer.remove("Encrypt"); if lockObj > 0 { objs[lockObj] = nil }
        for k in ["Prev", "XRefStm", "W", "Index", "Filter", "DecodeParms", "Length", "Type", "Size"] { trailer.remove(k) }
        for (n, o) in objs { if let s = o.stream, let t = s.d["Type"].name, t == "ObjStm" || t == "XRef" { objs[n] = nil } }
        next = (objs.keys.max() ?? 0) + 1
    }
    private func note(_ n: Int, _ p: Place) { if places[n] == nil { places[n] = p } }

    private func table(_ at: Int) throws {
        if at < 0 || at >= b.count || !seenX.insert(at).inserted { if trailer.count == 0 { throw PdfFail("damaged") }; return }
        var l = Lexer(b, at); let t: Dict
        if try l.word() == "xref" {
            while true {
                var first = 0
                switch try l.read() { case .word("trailer"): first = -1; case .value(.int(let n)): first = n; default: throw PdfFail("damaged") }
                if first < 0 { break }
                guard let n = try l.int(), (0...10_000_000).contains(n) else { throw PdfFail("damaged") }
                for i in 0..<n {
                    guard let off = try l.int(), let g = try l.int(), let w = try l.word() else { throw PdfFail("damaged") }
                    note(first + i, w == "n" ? Place(kind: 1, at: off, gen: g) : Place())
                }
            }
            guard let d = try l.value()?.pure else { throw PdfFail("damaged") }; t = d; for (k, v) in t.pairs { trailer.add(k, v) }
            if let xs = t["XRefStm"].int { try table(xs) }
        } else {
            guard let s = try objAt(at, -1).0.stream else { throw PdfFail("damaged") }; t = s.d
            guard let w = nums(t["W"], 3)?.map(Doc.whole), w[0] >= 0, w[1] >= 0, w[2] >= 0, w[0] + w[1] + w[2] > 0, w[0] + w[1] + w[2] < 64, let data = try data(s) else { throw PdfFail("damaged") }
            let row = w[0] + w[1] + w[2], ix = arr(t, "Index")?.l ?? [.int(0), .int(int(t, "Size"))]; var q = 0, j = 0
            for (k, v) in t.pairs { trailer.add(k, v) }
            func F(_ from: Int, _ len: Int) -> Int { var v = 0; for k in 0..<len { v = v << 8 | Int(data[from + k]) }; return v }
            while j + 1 < ix.count {
                let first = Doc.whole(num(ix[j])), n = Doc.whole(num(ix[j + 1])); var i = 0
                while i < n, q + row <= data.count { let kind = w[0] == 0 ? 1 : F(q, w[0]); note(first + i, kind == 1 || kind == 2 ? Place(kind: kind, at: F(q + w[0], w[1]), gen: F(q + w[0] + w[1], w[2])) : Place()); i += 1; q += row }
                j += 2
            }
        }
        if let p = t["Prev"].number, p >= 0 { try table(Doc.whole(p)) }
    }

    /// No usable table: the objects are looked for one by one.
    private func scan() throws {
        var last: Dict?, i = PdfCore.find(b, "obj", 0, b.count)
        while i >= 0 {
            defer { i = PdfCore.find(b, "obj", i + 3, b.count) }
            if i > 2, b[i - 1] == 100 { continue } // endobj
            var p = i - 1; while p >= 0, Lexer.white(b[p]) { p -= 1 }; let g1 = p; while p >= 0, Lexer.digit(b[p]) { p -= 1 }; if p == g1 || p < 0 || !Lexer.white(b[p]) { continue }
            while p >= 0, Lexer.white(b[p]) { p -= 1 }; let n1 = p; while p >= 0, Lexer.digit(b[p]) { p -= 1 }; if p == n1 || n1 - p > 9 { continue }
            places[Int(latin(b[(p + 1)...n1]))!] = Place(kind: 1, at: p + 1, gen: 0)
        }
        i = PdfCore.find(b, "trailer", 0, b.count)
        while i >= 0 { var l = Lexer(b, i + 7); if let t = try? l.value()?.pure { for (k, v) in t.pairs { trailer[k] = v }; last = t }; i = PdfCore.find(b, "trailer", i + 7, b.count) }
        var packed: [Int] = []
        for n in places.keys.sorted(by: { places[$0]!.at < places[$1]!.at }) {
            guard let d = (try? objAt(places[n]!.at, n).0)?.dict, let t = d["Type"].name else { continue }
            if t == "XRef" { for k in ["Root", "Info", "ID", "Encrypt"] where d.has(k) { trailer[k] = d[k] } }
            if t == "Catalog", last?.has("Root") != true, !trailer.has("Root") { trailer["Root"] = .ref(n) }
            if t == "ObjStm" { packed.append(n) }
        }
        if !trailer["Encrypt"].isNull { pending = packed; return }
        for n in packed { try unpack(n) }
        if !trailer.has("Root") { for n in places.keys.sorted() { if try fetch(n).pure?["Type"].name == "Catalog" { trailer["Root"] = .ref(n) } } }
    }
    private func unpack(_ n: Int) throws {
        guard let s = try fetch(n).stream else { return }; var l = Lexer(try data(s) ?? [])
        for i in 0..<max(0, int(s.d, "N")) { guard let num = try l.int(), try l.int() != nil else { break }; if places[num]?.kind != 1 { places[num] = Place(kind: 2, at: n, gen: i) } }
    }
    private func fetch(_ n: Int) throws -> Value {
        if crypt != nil, let l = pending { pending = nil; for p in l { try unpack(p) } }
        if let have = objs[n] { return have }
        guard let w = places[n], w.kind != 0, opening.insert(n).inserted else { return .null }; defer { opening.remove(n) }
        var v = Value.null
        if w.kind == 1 { let (o, num) = try objAt(min(max(w.at, 0), b.count - 1), n); if num != n { throw PdfFail("damaged") }; v = o; if let crypt, n != lockObj { v = unlock(crypt, v, n, w.gen) } }
        else if let s = try fetch(w.at).stream {
            if packs[w.at] == nil {
                let data = try data(s) ?? [], first = int(s.d, "First"); var l = Lexer(data), at: [Int: Int] = [:]
                for _ in 0..<max(0, int(s.d, "N")) { guard let num = try l.int(), let off = try l.int() else { break }; at[num] = first + off }
                packs[w.at] = (data, at)
            }
            if let pk = packs[w.at], let at = pk.at[n], at >= 0 { var l = Lexer(pk.data, at); v = try l.value() ?? .null }
        }
        objs[n] = v; return v
    }
    private func objAt(_ at: Int, _ want: Int) throws -> (Value, Int) {
        var l = Lexer(b, at); guard at >= 0, let n = try l.int(), try l.int() != nil, try l.word() == "obj" else { throw PdfFail("damaged", "object \(want) not found") }
        guard let v = try l.value() else { return (.null, n) }; guard case .dict(let d) = v else { return (v, n) }
        l.skip(); var i = l.i; if PdfCore.find(b, "stream", i, i + 6) != i { return (v, n) }
        i += 6; if i < b.count, b[i] == 13 { i += 1 }; if i < b.count, b[i] == 10 { i += 1 }
        var len = d["Length"].int ?? d["Length"].ref.map(length) ?? -1
        if len >= 0, i + len <= b.count { var e = i + len; while e < b.count, Lexer.white(b[e]) { e += 1 }; if PdfCore.find(b, "endstream", e, e + 9) != e { len = -1 } } else { len = -1 }
        if len < 0 {
            var e = PdfCore.find(b, "endstream", i, b.count); if e < 0 { e = PdfCore.find(b, "endobj", i, b.count) }; if e < 0 { e = b.count }
            if e > i, b[e - 1] == 10 { e -= 1 }; if e > i, b[e - 1] == 13 { e -= 1 }; len = max(0, e - i)
        }
        d.remove("Length"); return (.stream(PdfStream(d, Bytes(b[min(i, b.count)..<min(i + len, b.count)]))), n)
    }
    private func length(_ n: Int) -> Int {
        if let v = objs[n] { return v.int ?? -1 }; guard let w = places[n], w.kind == 1 else { return -1 } // inside another stream: the end is looked for
        var l = Lexer(b, min(max(w.at, 0), b.count - 1)); guard let q = try? l.int(), q == n, (try? l.int()) != nil, (try? l.word()) == "obj", let k = try? l.int() else { return -1 }; return k
    }
    private func unlock(_ c: Crypt, _ v: Value, _ n: Int, _ g: Int) -> Value {
        switch v {
        case .str(let s): s.b = c.decrypt(s.b, n, g, text: true)
        case .arr(let a): for x in a.l { _ = unlock(c, x, n, g) }
        case .dict(let d): for x in d.values { _ = unlock(c, x, n, g) }
        case .stream(let s):
            let t = s.d["Type"].name; if t == "XRef" { return v }; for x in s.d.values { _ = unlock(c, x, n, g) }
            if t == "Metadata", c.plainMeta { return v }; if (s.d["Filter"].name ?? s.d["Filter"].arr?.l.first?.name) == "Crypt" { return v }
            s.raw = c.decrypt(s.raw, n, g, text: false)
        default: break
        }
        return v
    }

    // ---------------------------------------------------------------- pages
    struct Page { let ref: Int, p: Dict }
    /// The pages in order, each with the values it takes from its parents.
    func pageList() -> [Page] {
        var o: [Page] = [], seen = Set<Int>()
        func walk(_ v: Value, _ up: [String: Value], _ deep: Int) {
            guard let r = v.ref, deep <= 60, seen.insert(r).inserted, let d = of(v).pure else { return }
            var mine = up; for k in ["Resources", "MediaBox", "CropBox", "Rotate"] { let x = d[k]; if !x.isNull { mine[k] = x } }
            if let kids = arr(d, "Kids") { for k in kids.l { walk(k, mine, deep + 1) }; return }
            for (k, x) in mine { d.add(k, x) }; o.append(Page(ref: r, p: d))
        }
        walk(root["Pages"], [:], 0); return o
    }
    public var pageCount: Int { pageList().count }
    /// The visible part of a page: left, bottom, width, height.
    func area(_ p: Dict) -> (x: Double, y: Double, w: Double, h: Double) {
        func fix(_ b: [Double]) -> [Double] { [min(b[0], b[2]), min(b[1], b[3]), max(b[0], b[2]), max(b[1], b[3])] }
        var m = fix(nums(p["MediaBox"], 4) ?? [0, 0, 612, 792]); if m[2] - m[0] <= 0 || m[3] - m[1] <= 0 { m = [0, 0, 612, 792] }
        let c = fix(nums(p["CropBox"], 4) ?? m), x = max(m[0], c[0]), y = max(m[1], c[1]), w = min(m[2], c[2]) - x, h = min(m[3], c[3]) - y
        return w > 0 && h > 0 ? (x, y, w, h) : (m[0], m[1], m[2] - m[0], m[3] - m[1])
    }
    func turn(_ p: Dict) -> Int { Core.turn(Doc.whole((num(p["Rotate"]) / 90).rounded()) * 90) }
    func content(_ p: Dict) -> Bytes {
        let c = of(p["Contents"]); var o = Bytes()
        for s in c.arr?.l.map(of) ?? [c] { if let s = s.stream { o += (try? data(s)) ?? []; o.append(10) } }
        return o
    }

    // ---------------------------------------------------------------- writing
    func save(best: Bool = false, key: (c: Crypt, d: Dict)? = nil) throws -> Bytes {
        var num: [Int: Int] = [:], order: [Value] = []; let good = Set(pageList().map(\.ref))
        func map(_ v: Value) -> Value { // only what can be reached from the pages gets a number
            switch v {
            case .ref(let r):
                guard let o = objs[r] else { return .null }; if o.isNull { return .null }; if case .ref(let q) = o { return q == r ? .null : map(o) }
                if let k = num[r] { return .ref(k) }
                if o.pure?["Type"].name == "Page", !good.contains(r) { return .null } // a page that was taken out
                order.append(o); num[r] = order.count; return .ref(order.count)
            case .arr(let a): return .arr(Arr(a.l.map(map)))
            case .dict(let d): return .dict(mapped(d))
            default: return v
            }
        }
        func mapped(_ d: Dict) -> Dict { let n = Dict(); for (q, x) in d.pairs { let y = map(x); if !y.isNull { n[q] = y } }; return n }
        let top = Dict(["Root": map(trailer["Root"])]); let info = map(trailer["Info"]); if !info.isNull { top["Info"] = info }
        var i = 0; while i < order.count { if let s = order[i].stream { order[i] = .stream(PdfStream(mapped(s.d), s.raw)) } else { order[i] = map(order[i]) }; i += 1 }
        var file = Bytes("%PDF-1.7\n%".utf8) + [0xBF, 0xF7, 0xA2, 0xFE, 10]
        let total = order.count; var count = total + 1, at = [Int: (Int, Int, Int)](), small: [Int] = []
        if key != nil, let r = top["Root"].ref, let cat = order[r - 1].pure { cat["Extensions"] = .dict(Dict(["ADBE": .dict(Dict(["BaseVersion": .name("1.7"), "ExtensionLevel": .int(8)]))])) }
        func obj(_ n: Int, _ d: Dict, _ raw: Bytes, plain: Bool = false) {
            at[n] = (1, file.count, 0); let c = plain ? nil : key?.c, body = c?.encrypt(raw) ?? raw; d["Length"] = .int(body.count)
            Put.asc(&file, "\(n) 0 obj\n"); Put.dict(&file, d, c.map { c in { c.encrypt($0) } }); Put.asc(&file, "\nstream\n"); file += body; Put.asc(&file, "\nendstream\nendobj\n")
        }
        for i in 0..<total {
            guard let s = order[i].stream else { small.append(i + 1); continue }
            let f = s.d["Filter"], fa = f.arr, none = f.isNull || fa?.count == 0, flate = f.name == "FlateDecode" || fa?.count == 1 && fa?.l[0].name == "FlateDecode"; var raw = s.raw
            func packed() { s.d["Filter"] = .name("FlateDecode"); s.d.remove("DecodeParms") }
            if none { let z = Filters.deflate(raw, best: best); if z.count < raw.count { raw = z; packed() } else { s.d.remove("Filter") } }
            else if best && flate { if let plain = try? Filters.inflate(raw), !plain.isEmpty { let z = Filters.deflate(plain, best: true); if z.count < raw.count { raw = z } } }
            else if !flate, fa != nil || ["LZWDecode", "ASCII85Decode", "ASCIIHexDecode", "RunLengthDecode"].contains(f.name ?? "") { if let plain = try data(s) { raw = Filters.deflate(plain, best: best); packed() } }
            obj(i + 1, s.d, raw)
        }
        for from in stride(from: 0, to: small.count, by: 100) {
            var body = Bytes(), head = ""; let n = count; count += 1
            for (k, x) in small[from..<min(from + 100, small.count)].enumerated() { head += "\(x) \(body.count) "; Put.value(&body, order[x - 1]); body.append(10); at[x] = (2, n, k) }
            let h = Bytes(head.utf8), k = min(100, small.count - from)
            obj(n, Dict(["Type": .name("ObjStm"), "N": .int(k), "First": .int(h.count), "Filter": .name("FlateDecode")]), Filters.deflate(h + body, best: best))
        }
        if let key { let n = count; count += 1; at[n] = (1, file.count, 0); Put.asc(&file, "\(n) 0 obj\n"); Put.dict(&file, key.d); Put.asc(&file, "\nendobj\n"); top["Encrypt"] = .ref(n) }
        let xn = count, xref = file.count; count += 1; at[xn] = (1, xref, 0); at[0] = (0, 0, 65535); var tab = Bytes(); tab.reserveCapacity(count * 7)
        for i in 0..<count { let (t, a, g) = at[i] ?? (0, 0, 0); tab += [UInt8(t), UInt8(a >> 24 & 255), UInt8(a >> 16 & 255), UInt8(a >> 8 & 255), UInt8(a & 255), UInt8(g >> 8 & 255), UInt8(g & 255)] }
        let id = Value.str(Str(randomBytes(16))); top["Type"] = .name("XRef"); top["Size"] = .int(count); top["W"] = .arr(Arr([.int(1), .int(4), .int(2)])); top["ID"] = .arr(Arr([id, id])); top["Filter"] = .name("FlateDecode")
        obj(xn, top, Filters.deflate(tab, best: best), plain: true); Put.asc(&file, "startxref\n\(xref)\n%%EOF\n"); return file
    }

    /// An empty document with its list of pages.
    static func blank() -> Doc { let d = Doc(); d.trailer["Root"] = .ref(d.add(Dict(["Type": .name("Catalog")]))); d.setPages([]); return d }
    /// Writes the list of the pages again, in branches so that long documents open quickly.
    func setPages(_ pages: [Int]) {
        let tops = Dict(["Type": .name("Pages"), "Count": .int(pages.count)]), top = add(tops); var kids: [Value] = []
        if pages.count <= 64 { for p in pages { dict(.ref(p))?["Parent"] = .ref(top); kids.append(.ref(p)) } }
        else {
            for from in stride(from: 0, to: pages.count, by: 64) {
                let g = pages[from..<min(from + 64, pages.count)], b = add(Dict(["Type": .name("Pages"), "Parent": .ref(top), "Count": .int(g.count), "Kids": .arr(Arr(g.map { .ref($0) }))]))
                for p in g { dict(.ref(p))?["Parent"] = .ref(b) }; kids.append(.ref(b))
            }
        }
        tops["Kids"] = .arr(Arr(kids)); root["Pages"] = .ref(top)
    }
}

/// Brings pages and what they need from a document into another.
final class Importer {
    let from: Doc, to: Doc, pages: Set<Int>, all: Set<Int>
    private(set) var map: [Int: Int] = [:]
    init(_ from: Doc, _ to: Doc, _ pages: Set<Int>) { self.from = from; self.to = to; self.pages = pages; all = Set(from.pageList().map(\.ref)) }
    func copy(_ v: Value) -> Value {
        switch v {
        case .ref(let r):
            if let have = map[r] { return .ref(have) }; let o = from.of(v); if o.isNull { return .null }
            if all.contains(r), !pages.contains(r) { return .null } // a page that stays out must not come in through a link
            if o.pure?["Type"].name == "Pages" { return .null }
            let n = to.add(.null); map[r] = n; to.objs[n] = copy(o); return .ref(n)
        case .arr(let a): return .arr(Arr(a.l.map(copy)))
        case .dict(let d): return .dict(copy(d))
        case .stream(let s): return .stream(PdfStream(copy(s.d), s.raw))
        case .str(let s): return .str(Str(s.b))
        default: return v
        }
    }
    func copy(_ d: Dict) -> Dict { let x = Dict(), page = d["Type"].name == "Page"; for (k, q) in d.pairs { if page && k == "Parent" { continue }; let y = copy(q); if !y.isNull { x[k] = y } }; return x }
}
