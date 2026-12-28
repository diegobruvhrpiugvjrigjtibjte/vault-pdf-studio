import Foundation

/// Regular expressions on the letters as UTF-16, so that places can be counted.
final class Re {
    struct Hit { let at: Int, len: Int, groups: [NSRange], s: NSString; subscript(_ i: Int) -> String? { groups[i].location == NSNotFound ? nil : s.substring(with: groups[i]) } }
    private let r: NSRegularExpression
    init(_ p: String, i: Bool = false) { r = try! NSRegularExpression(pattern: p, options: i ? [.caseInsensitive] : []) }
    func all(_ t: String) -> [Hit] {
        let s = t as NSString
        return r.matches(in: t, range: NSRange(location: 0, length: s.length)).map { m in Hit(at: m.range.location, len: m.range.length, groups: (0..<m.numberOfRanges).map { m.range(at: $0) }, s: s) }
    }
    func first(_ t: String) -> Hit? { let s = t as NSString; return r.firstMatch(in: t, range: NSRange(location: 0, length: s.length)).map { m in Hit(at: m.range.location, len: m.range.length, groups: (0..<m.numberOfRanges).map { m.range(at: $0) }, s: s) } }
    func test(_ t: String) -> Bool { r.firstMatch(in: t, range: NSRange(location: 0, length: t.utf16.count)) != nil }
    func swap(_ t: String, _ by: String) -> String { r.stringByReplacingMatches(in: t, range: NSRange(location: 0, length: t.utf16.count), withTemplate: NSRegularExpression.escapedTemplate(for: by)) }
    func swap(_ t: String, _ by: (Hit) -> String) -> String { let s = NSMutableString(string: t); for h in all(t).reversed() { s.replaceCharacters(in: NSRange(location: h.at, length: h.len), with: by(h)) }; return s as String }
}

public struct Pt: Equatable { public var x: Double, y: Double; public init(_ x: Double, _ y: Double) { self.x = x; self.y = y } }

/// Something added to a page. x, y: its centre, from the top left corner of the page before it is turned.
public struct Item: Identifiable, Equatable {
    public var id = Core.uid(), t = "text", text = "", color = "#000000", font = "sans", align = "left", img = "", url = ""
    public var x = 0.0, y = 0.0, w = 0.0, h = 0.0, a = 0.0, size = 12.0, op = 1.0, line = 2.0
    public var bold = false
    public var pts: [Pt] = []
    public init(_ t: String = "text") { self.t = t }
    public init(text: String, size: Double, color: String = "#000000", align: String = "left", w: Double = 0, h: Double = 0) { self.text = text; self.size = size; self.color = color; self.align = align; self.w = w; self.h = h }
}
public struct NumMark: Equatable { public var on = false, style = "plain", pos = "bc", color = "#333333", size = 10.0, from = 1, start = 1 }
public struct HeadMark: Equatable { public var on = false, text = "", pos = "tl", color = "#333333", size = 9.0 }
public struct WaterMark: Equatable { public var on = false, text = "", color = "#1f5eff", op = 0.18, tile = true }
public struct Marks: Equatable { public var num = NumMark(), head = HeadMark(), water = WaterMark(); public init() {} }

/// Small pieces shared by the engine and by the interface.
public enum Core {
    public static let maxPages = 3000, maxItems = 300, maxText = 4000, maxBytes = 300_000_000
    public static func uid() -> String { hex(randomBytes(8)) }

    private static let part = Re(#"^(\d{0,9})(?:([-–])(\d{0,9}))?$"#)
    /// "1-3, 5, 8-" becomes groups of pages counted from 0; nil when something is wrong.
    public static func ranges(_ text: String, _ n: Int) -> [[Int]]? {
        var o: [[Int]] = []
        for raw in text.split(whereSeparator: { $0 == "," || $0 == ";" || $0.isNewline }) {
            let s = raw.filter { !$0.isWhitespace }; if s.isEmpty { continue }
            guard let m = part.first(s), let p = m[1] else { return nil }; let q = m[3] ?? ""; if p.isEmpty && q.isEmpty { return nil }
            let a = Int(p) ?? 1, b = m[2] != nil ? Int(q) ?? n : a
            if a < 1 || b < 1 || a > n || b > n { return nil }
            o.append(a <= b ? Array(a - 1...b - 1) : (b - 1...a - 1).reversed())
        }
        return o.isEmpty ? nil : o
    }
    public static func spell(_ list: some Sequence<Int>) -> String {
        let l = list.sorted(); var o: [String] = [], i = 0
        while i < l.count { let a = l[i]; while i + 1 < l.count, l[i + 1] == l[i] + 1 { i += 1 }; o.append(l[i] == a ? "\(a + 1)" : "\(a + 1)-\(l[i] + 1)"); i += 1 }
        return o.joined(separator: ", ")
    }

    public static func turn(_ r: Int) -> Int { (r % 360 + 360) % 360 }
    public static func flat(_ r: Int) -> Bool { r == 90 || r == 270 }
    public static func toView(_ x: Double, _ y: Double, _ r: Int, _ w: Double, _ h: Double) -> Pt { r == 90 ? Pt(h - y, x) : r == 180 ? Pt(w - x, h - y) : r == 270 ? Pt(y, w - x) : Pt(x, y) }
    public static func fromView(_ x: Double, _ y: Double, _ r: Int, _ w: Double, _ h: Double) -> Pt { r == 90 ? Pt(y, h - x) : r == 180 ? Pt(w - x, h - y) : r == 270 ? Pt(w - y, x) : Pt(x, y) }

    private static let holes = Re(#"\{(n|N|date|file)\}"#)
    /// Numbers, heading and watermark of a page. w, h: the page before it is turned; r: how much it is turned.
    public static func marksOf(_ o: Marks, _ i: Int, _ total: Int, _ w: Double, _ h: Double, _ r: Int, _ vars: [String: String]) -> [Item] {
        let W = flat(r) ? h : w, H = flat(r) ? w : h; var l: [Item] = []
        func put(_ x: Double, _ y: Double, _ bw: Double, _ bh: Double, _ ang: Double, _ item: Item) { var it = item; let p = fromView(x, y, r, w, h); it.x = p.x; it.y = p.y; it.w = bw; it.h = bh; it.a = ang - Double(r); it.id = "m\(l.count)"; l.append(it) }
        func line(_ text: String, _ pos: String, _ size: Double, _ color: String) {
            if text.isEmpty { return }; let m = max(14, min(W, H) * 0.045), lh = size * 1.2
            put(W / 2, pos.hasPrefix("t") ? m + lh / 2 : H - m - lh / 2, W - 2 * m, lh, 0, Item(text: text, size: size, color: color, align: pos.hasSuffix("l") ? "left" : pos.hasSuffix("c") ? "center" : "right"))
        }
        var v = vars; v["n"] = "\(i + 1)"; v["N"] = "\(total)"; func fill(_ s: String) -> String { holes.swap(s) { v[$0[1]!] ?? $0[0]! } }
        if o.num.on, i + 1 >= o.num.from {
            let n = i + 1 - o.num.from + o.num.start, N = total - o.num.from + o.num.start
            line(o.num.style == "of" ? "\(n) / \(N)" : o.num.style == "dash" ? "- \(n) -" : o.num.style == "zero" ? String(format: "%06d", n) : "\(n)", o.num.pos, o.num.size, o.num.color)
        }
        if o.head.on { line(fill(o.head.text), o.head.pos, o.head.size, o.head.color) }
        let water = o.water.text.trimmingCharacters(in: .whitespacesAndNewlines)
        if o.water.on, !water.isEmpty {
            let text = String(fill(water.replacingOccurrences(of: "\r", with: "")).prefix(300)), lines = text.components(separatedBy: "\n"), longest = Double(max(4, lines.map(\.utf16.count).max()!)), rows = Double(lines.count), D = (W * W + H * H).squareRoot()
            func look(_ size: Double) -> Item { var it = Item(text: text, size: size, color: o.water.color, align: "center"); it.op = o.water.op; it.bold = true; return it }
            if o.water.tile {
                let size = max(8, min(W, H) * 0.034), bw = size * 0.62 * longest + size * 3, bh = size * 1.2 * rows + size * 4, c = cos(Double.pi / 6), s = sin(Double.pi / 6); var row = 0, y = -D / 2
                while y < D / 2, l.count < 400 {
                    var x = -D / 2 + Double(row % 2) * bw / 2
                    while x < D / 2 { let px = W / 2 + x * c + y * s, py = H / 2 - x * s + y * c; if px > -bw / 2, px < W + bw / 2, py > -bw / 2, py < H + bw / 2 { put(px, py, bw, size * 1.2 * rows, -30, look(size)) }; x += bw }
                    y += bh; row += 1
                }
            } else { let size = max(10, min(D * 0.72 / (longest * 0.6), H * 0.16)); put(W / 2, H / 2, D, size * 1.2 * rows, -atan2(H, W) * 180 / Double.pi, look(size)) }
        }
        return l
    }

    // ---------------------------------------------------------------- JPEG: the hidden data is dropped without touching the picture
    private static func segments(_ b: Bytes) -> [(m: Int, a: Int, z: Int)]? {
        if b.count < 4 || b[0] != 0xFF || b[1] != 0xD8 { return nil }; var o: [(m: Int, a: Int, z: Int)] = [], i = 2
        while i + 4 <= b.count {
            if b[i] != 0xFF { return nil }; while i + 1 < b.count, b[i + 1] == 0xFF { i += 1 }; if i + 4 > b.count { return nil }
            let m = Int(b[i + 1]); if m == 0xDA || m == 0xD9 { o.append((m, i, b.count)); return o }
            let n = Int(b[i + 2]) << 8 | Int(b[i + 3]); if n < 2 || i + 2 + n > b.count { return nil }; o.append((m, i, i + 2 + n)); i += 2 + n
        }
        return nil
    }
    private static func secret(_ m: Int) -> Bool { m == 0xE1 || m == 0xFE || m >= 0xE3 && m <= 0xEF && m != 0xEE } // colours (APP2, APP14) stay
    static func cleanJpeg(_ b: Bytes) -> Bytes {
        guard let s = segments(b), s.contains(where: { secret($0.m) }) else { return b }
        var o: Bytes = [0xFF, 0xD8]; for x in s where !secret(x.m) { o += b[x.a..<x.z] }; return o
    }
    struct Exif { var any = false, gps = false, make = "", model = "", orientation = 1; var camera: String { [make, model].filter { !$0.isEmpty }.joined(separator: " ") } }
    static func exif(_ b: Bytes) -> Exif {
        var r = Exif(); guard let s = segments(b) else { return r }
        for x in s where x.m == 0xE1 {
            r.any = true; let e = Bytes(b[x.a..<x.z]); if e.count < 20 || Bytes(e[4..<8]) != Bytes("Exif".utf8) { continue }; let t = Bytes(e[10...]), le = t[0] == 73
            func U(_ o: Int, _ n: Int) -> Int { if o < 0 || o + n > t.count { return 0 }; var v = 0; for k in 0..<n { v |= Int(t[o + k]) << (8 * (le ? k : n - 1 - k)) }; return v }
            let d = U(4, 4)
            for i in 0..<min(100, U(d, 2)) {
                let p = d + 2 + i * 12, len = U(p + 4, 4), at = len > 4 ? U(p + 8, 4) : p + 8
                func txt() -> String { var q = Bytes(), k = at; while k < min(at + min(len, 80), t.count), t[k] != 0 { q.append(t[k]); k += 1 }; return latin(q).trimmingCharacters(in: .whitespaces) }
                switch U(p, 2) { case 0x112: r.orientation = min(8, max(1, U(p + 8, 2))); case 0x10F: r.make = txt(); case 0x110: r.model = txt(); case 0x8825: r.gps = true; default: break }
            }
            break
        }
        return r
    }

    // ---------------------------------------------------------------- personal data recognised by its shape
    private static func luhn(_ s: String) -> Bool { let d = s.utf8.filter(Lexer.digit).map { Int($0) - 48 }.reversed(); var t = 0; for (i, q) in d.enumerated() { var x = q; if i % 2 == 1 { x *= 2; if x > 9 { x -= 9 } }; t += x }; return d.count >= 13 && t % 10 == 0 }
    private static func iban(_ s: String) -> Bool {
        let x = Array(s.uppercased().utf8.filter { !Lexer.white($0) }); if x.count < 15 || x.count > 34 { return false }; var m = 0
        for c in x[4...] + x[..<4] { let v = c >= 65 ? Int(c) - 55 : Int(c) - 48; m = v > 9 ? (m * 100 + v) % 97 : (m * 10 + v) % 97 }; return m == 1
    }
    private static let telStart = Re(#"^(\+|00|3|0|\()"#), dateLike = Re(#"^[0-9]{1,2}[./-][0-9]{1,2}[./-][0-9]{4}$"#)
    private static let kinds: [String: (re: Re, ok: ((String) -> Bool)?, trim: Bool)] = [
        "email": (Re(#"[\p{L}0-9._%+-]+@[\p{L}0-9.-]+\.\p{L}{2,}"#), nil, false),
        "phone": (Re(#"(?<![\p{L}0-9])(?:(?:\+|00)[0-9]{1,3}[ .\-/]?)?(?:\([0-9]{1,4}\)[ .\-/]?)?[0-9](?:[ .\-/]?[0-9]){7,12}(?![\p{L}0-9])"#), { telStart.test($0) && !dateLike.test($0) }, false),
        "iban": (Re("(?<![A-Za-z0-9])[A-Z]{2}[0-9]{2}(?: ?[A-Z0-9]){11,30}(?![A-Za-z0-9])"), iban, true),
        "card": (Re("(?<![0-9])[0-9](?:[ -]?[0-9]){12,18}(?![0-9])"), luhn, false),
        "cf": (Re("(?<![A-Za-z0-9])[A-Z]{6}[0-9LMNPQRSTUV]{2}[ABCDEHLMPRST][0-9LMNPQRSTUV]{2}[A-Z][0-9LMNPQRSTUV]{3}[A-Z](?![A-Za-z0-9])", i: true), nil, false),
        "date": (Re("(?<![0-9])(?:0?[1-9]|[12][0-9]|3[01])[./-](?:0?[1-9]|1[0-2])[./-](?:19|20)[0-9]{2}(?![0-9])"), nil, false),
    ]
    /// Places counted in UTF-16.
    public static func find(_ text: String, _ list: [String], _ word: String? = nil) -> [Range<Int>] {
        var o: [Range<Int>] = []
        for k in list {
            guard let f = kinds[k] else { continue }
            for m in f.re.all(text) { var s = m[0]!; if f.trim, let ok = f.ok { while s.utf16.count > 14, !ok(s) { s.removeLast(); while s.last?.isWhitespace == true { s.removeLast() } } }; if f.ok?(s) != false { o.append(m.at..<m.at + s.utf16.count) } }
        }
        if let w = word?.trimmingCharacters(in: .whitespacesAndNewlines), !w.isEmpty {
            let s = text as NSString; var i = 0
            while i < s.length { let r = s.range(of: w, options: .caseInsensitive, range: NSRange(location: i, length: s.length - i)); if r.location == NSNotFound || r.length == 0 { break }; o.append(r.location..<r.location + r.length); i = r.location + r.length }
        }
        o.sort { ($0.lowerBound, $0.upperBound) < ($1.lowerBound, $1.upperBound) }; var r: [Range<Int>] = []
        for x in o { if let p = r.last, x.lowerBound <= p.upperBound { r[r.count - 1] = p.lowerBound..<max(p.upperBound, x.upperBound) } else { r.append(x) } }
        return r
    }

    private static let ext = Re(#"\.(pdf|jpe?g|png|webp|gif|bmp|tiff?|heic)$"#, i: true), badName = Re(#"[\u0000-\u001f<>:"/\\|?*]+"#), blanks = Re(#"\s+"#)
    public static func fileName(_ s: String) -> String { String(blanks.swap(badName.swap(ext.swap(s, ""), " "), " ").trimmingCharacters(in: CharacterSet(charactersIn: ". ")).prefix(100)) }
    public static func size(_ n: Int, _ it: Bool) -> String {
        let (v, u) = n < 1000 ? (Double(n), "B") : n < 1_000_000 ? (Double(n) / 1e3, "KB") : (Double(n) / 1e6, "MB"), s = String(format: v >= 100 || u == "B" ? "%.0f" : "%.1f", v)
        return (it ? s.replacingOccurrences(of: ".", with: ",") : s) + " " + u
    }

    public enum Step { case move(Pt), line(Pt), curve(Pt, Pt, Pt), quad(Pt, Pt), close }
    /// Lines, arrows, frames, ovals and strokes, around the centre of the item: the same for the screen and for the file.
    public static func shape(_ it: Item) -> [Step] {
        let w = it.w / 2, h = it.h / 2, k = 0.5523
        switch it.t {
        case "rect": return [.move(Pt(-w, -h)), .line(Pt(w, -h)), .line(Pt(w, h)), .line(Pt(-w, h)), .close]
        case "oval": return [.move(Pt(w, 0)), .curve(Pt(w, h * k), Pt(w * k, h), Pt(0, h)), .curve(Pt(-w * k, h), Pt(-w, h * k), Pt(-w, 0)), .curve(Pt(-w, -h * k), Pt(-w * k, -h), Pt(0, -h)), .curve(Pt(w * k, -h), Pt(w, -h * k), Pt(w, 0)), .close]
        case "line": return [.move(Pt(-w, 0)), .line(Pt(w, 0))]
        case "arrow": let l = min(it.w, 6 + it.line * 3); return [.move(Pt(-w, 0)), .line(Pt(w, 0)), .move(Pt(w - l * 0.88, -l * 0.48)), .line(Pt(w, 0)), .line(Pt(w - l * 0.88, l * 0.48))]
        default:
            let p = it.pts.map { Pt($0.x * it.w, $0.y * it.h) }; guard let a = p.first, let z = p.last else { return [] }; var r: [Step] = [.move(a)]
            if p.count > 2 { for i in 1..<p.count - 1 { r.append(.quad(p[i], Pt((p[i].x + p[i + 1].x) / 2, (p[i].y + p[i + 1].y) / 2))) } }
            r.append(.line(z)); return r
        }
    }
    private static let mail = Re(#"^[^\s@/:]+@[^\s@/]+\.[^\s@/]+$"#), tel = Re(#"^\+?[0-9][0-9\s().-]{5,}$"#), notTel = Re("[^0-9+]"), known = Re("^(https?|mailto|tel):", i: true), other = Re("^[a-z][a-z0-9+-]*:(?![0-9])", i: true)
    /// An address that can safely be put in a file, or nothing.
    public static func link(_ typed: String) -> String {
        var s = typed.trimmingCharacters(in: .whitespacesAndNewlines); if s.isEmpty { return "" }
        if mail.test(s) { s = "mailto:" + s } else if tel.test(s) { return "tel:" + notTel.swap(s, "") } else if !known.test(s) { if other.test(s) { return "" }; s = "https://" + s }
        guard let u = URL(string: s) ?? s.addingPercentEncoding(withAllowedCharacters: .urlFragmentAllowed).flatMap(URL.init(string:)), let k = u.scheme?.lowercased(), ["http", "https", "mailto", "tel"].contains(k) else { return "" }
        if k.hasPrefix("http") { guard let h = u.host, h.contains(".") || h == "localhost" || h.contains(":") else { return "" } }
        var o = ""; for c in u.absoluteString.unicodeScalars { if c == "(" || c == ")" || c == "\\" || c.value <= 32 || c.value > 126 { for b in String(c).utf8 { o += "%" + hex([b]) } } else { o.unicodeScalars.append(c) } }
        return String(o.prefix(2000))
    }
}
