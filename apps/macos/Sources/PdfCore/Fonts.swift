import Foundation

/// A font of the document: what its codes mean, how wide they are and which letters it can write.
public final class PdfFont {
    public internal(set) var id = "", name = "?", fam = "sans", bold = false, italic = false, missing = false, wide = false, vertical = false, type3 = false
    /// Number of the first instruction that uses it; -1 when not known.
    var op = -1
    /// Bytes for each letter when writing; 0 = only the letters already seen on the page.
    var unit = 0
    var map: [String: Int] = [:], seen: [String: (code: Int, w: Double)] = [:]
    private var uni: [Int: String] = [:], w: [Int: Double] = [:], def = 0.0, space: [(len: Int, a: Int, z: Int)] = [], cid: [(a: Int, z: Int, c: Int)] = [], identity = true, ucs = false
    private(set) weak var src: Doc?; private(set) var d: Dict?

    func width(_ code: Int) -> Double { w[wide ? cidOf(code) : code] ?? def }
    func cidOf(_ code: Int) -> Int { if identity { return code }; for x in cid where code >= x.a && code <= x.z { return x.c + code - x.a }; return 0 }
    func letter(_ code: Int) -> String { uni[code] ?? (ucs ? PdfFont.plain(String(decoding: [UInt16(truncatingIfNeeded: code)], as: UTF16.self)) : "") }

    func codes(_ b: Bytes, _ f: (Int, Int) -> Void) {
        if !wide { for c in b { f(Int(c), 1) }; return }
        var i = 0
        while i < b.count {
            var n = 0; if !space.isEmpty { var v = 0, l = 1; while l <= 4, i + l <= b.count, n == 0 { v = v << 8 | Int(b[i + l - 1]); if space.contains(where: { $0.len == l && v >= $0.a && v <= $0.z }) { n = l }; l += 1 } }
            if n == 0 { n = min(2, b.count - i) }; var c = 0; for k in 0..<n { c = c << 8 | Int(b[i + k]) }; f(c, n); i += n
        }
    }

    static func plain(_ s: String) -> String {
        if s.utf8.allSatisfy({ $0 < 128 }) { return s }
        var o = String.UnicodeScalarView()
        for c in s.precomposedStringWithCanonicalMapping.unicodeScalars {
            if c.value >= 0xFB00 && c.value <= 0xFB06 { o.append(contentsOf: String(c).precomposedStringWithCompatibilityMapping.unicodeScalars) } else { o.append(c == "\u{a0}" ? " " : c == "\u{ad}" ? "-" : c) }
        }
        return String(o)
    }

    private static let highWin = Array("€\u{81}‚ƒ„…†‡ˆ‰Š‹Œ\u{8d}Ž\u{8f}\u{90}‘’“”•–—˜™š›œ\u{9d}žŸ".utf16)
    private static let highMac = "ÄÅÇÉÑÖÜáàâäãåçéèêëíìîïñóòôöõúùûü†°¢£§•¶ß®©™´¨≠ÆØ∞±≤≥¥µ∂∑∏π∫ªºΩæø¿¡¬√ƒ≈∆«»…\u{a0}ÀÃÕŒœ–—“”‘’÷◊ÿŸ⁄€‹›ﬁﬂ‡·‚„‰ÂÊÁËÈÍÎÏÌÓÔ\u{f8ff}ÒÚÛÙıˆ˜¯˘˙˚¸˝˛ˇ".unicodeScalars.map { String($0) }
    private static let mark = ["grave": "\u{300}", "acute": "\u{301}", "circumflex": "\u{302}", "tilde": "\u{303}", "dieresis": "\u{308}", "ring": "\u{30a}", "caron": "\u{30c}", "cedilla": "\u{327}", "ogonek": "\u{328}", "macron": "\u{304}", "breve": "\u{306}", "dotaccent": "\u{307}", "hungarumlaut": "\u{30b}"]
    private static let names: [String: String] = {
        let l = "exclam ! quotedbl \" numbersign # dollar $ percent % ampersand & quotesingle ' parenleft ( parenright ) asterisk * plus + comma , hyphen - period . slash / colon : semicolon ; less < equal = greater > question ? at @ bracketleft [ backslash \\ bracketright ] asciicircum ^ underscore _ grave ` braceleft { bar | braceright } asciitilde ~ zero 0 one 1 two 2 three 3 four 4 five 5 six 6 seven 7 eight 8 nine 9 Euro € quoteleft ‘ quoteright ’ quotedblleft “ quotedblright ” quotesinglbase ‚ quotedblbase „ bullet • endash – emdash — ellipsis … trademark ™ fi fi fl fl ff ff ffi ffi ffl ffl degree ° section § copyright © registered ® guillemotleft « guillemotright » guilsinglleft ‹ guilsinglright › germandbls ß ae æ AE Æ oe œ OE Œ oslash ø Oslash Ø dotlessi ı sterling £ yen ¥ cent ¢ plusminus ± multiply × divide ÷ mu µ onesuperior ¹ twosuperior ² threesuperior ³ ordfeminine ª ordmasculine º periodcentered · exclamdown ¡ questiondown ¿ minus − paragraph ¶ dagger † daggerdbl ‡ onehalf ½ onequarter ¼ threequarters ¾ logicalnot ¬ macron ¯ acute ´ dieresis ¨ cedilla ¸".components(separatedBy: " ")
        var d = ["space": " ", "nbspace": " "], i = 0; while i + 1 < l.count { d[l[i]] = l[i + 1]; i += 2 }; return d
    }()
    private static let uniName = Re("^(?:uni([0-9A-F]{4})|u([0-9A-F]{4,6}))$"), accent = Re("^([A-Za-z])([a-z]+)$")
    static func byName(_ n: String) -> String {
        if let v = names[n] { return v }; if n.utf8.count == 1, let c = n.unicodeScalars.first, c.properties.isAlphabetic { return n }
        if let dot = n.firstIndex(of: "."), dot != n.startIndex { return byName(String(n[..<dot])) }
        if let m = uniName.first(n) { return Int(m[1] ?? m[2]!, radix: 16).flatMap { Unicode.Scalar(UInt32($0)) }.map { String($0) } ?? "" }
        if let m = accent.first(n), let k = mark[m[2]!] { return (m[1]! + k).precomposedStringWithCanonicalMapping }; return ""
    }

    static func stdKey(_ fam: String, _ b: Bool, _ i: Bool) -> String { fam + (b ? "B" : "") + (i && fam == "serif" ? "I" : "") }
    /// Width of a letter in a standard font, in thousandths; 0 when the font does not have it.
    static func stdWidth(_ fam: String, _ b: Bool, _ i: Bool, _ ch: String) -> Int { let u = ch.utf16; guard u.count == 1, let k = Metrics.place[u.first!] else { return 0 }; return fam == "mono" ? 600 : Metrics.w[stdKey(fam, b, i)]?[k] ?? 0 }
    static func winAnsi(_ s: String) -> Bytes { s.utf16.map { c in highWin.firstIndex(of: c).map { UInt8(128 + $0) } ?? (c < 256 ? UInt8(c) : 63) } }
    public static func latin(_ s: String) -> Bool { s.utf16.allSatisfy { c in c >= 32 && c <= 126 || c >= 0xa1 && c <= 0xac || c >= 0xae && c <= 0xff || c > 255 && highWin.contains(c) } }

    private static let subsetTag = Re("^[A-Z]{6}\\+"), rMono = Re("cour|mono|consol|code|typewriter", i: true), rSans = Re("sans|arial|helv|calibri|verdana|segoe|tahoma", i: true), rSerif = Re("times|serif|roman|georgia|garamond|cambria|book|palat|minion|^cm[rbt]|^lm", i: true), rBold = Re("bold|black|heavy|semib", i: true), rItal = Re("ital|obli", i: true), rRegular = Re("[-,](Regular|Roman|Normal)$", i: true), rMT = Re("(PS)?MT\\b")
    private static let bfchar = Re("beginbfchar([\\s\\S]*?)endbfchar"), bfcharRow = Re("<([0-9a-fA-F\\s]{1,12})>\\s*<([0-9a-fA-F\\s]*)>"), bfrange = Re("beginbfrange([\\s\\S]*?)endbfrange"), bfrangeRow = Re("<([0-9a-fA-F]{1,8})>\\s*<([0-9a-fA-F]{1,8})>\\s*(?:<([0-9a-fA-F\\s]+)>|\\[([^\\]]*)\\])"), hexPart = Re("<([0-9a-fA-F]*)>")
    private static let cspace = Re("begincodespacerange([\\s\\S]*?)endcodespacerange"), pair = Re("<([0-9a-fA-F]{2,8})>\\s*<([0-9a-fA-F]{2,8})>"), cidrange = Re("begincidrange([\\s\\S]*?)endcidrange"), triple = Re("<([0-9a-fA-F]{2,8})>\\s*<([0-9a-fA-F]{2,8})>\\s*([0-9]{1,6})"), cidchar = Re("begincidchar([\\s\\S]*?)endcidchar"), single = Re("<([0-9a-fA-F]{2,8})>\\s*([0-9]{1,6})")

    static func read(_ doc: Doc, _ d: Dict, _ id: String) -> PdfFont {
        let f = PdfFont(); f.id = id; f.src = doc; f.d = d; let type = doc.name(d, "Subtype"), full = doc.name(d, "BaseFont"); var n = subsetTag.swap(full, ""); let subset = n != full; f.wide = type == "Type0"; f.type3 = type == "Type3"
        let kid = f.wide ? doc.arr(d, "DescendantFonts")?.l.first.flatMap { doc.dict($0) } : nil, fd = doc.sub(kid ?? d, "FontDescriptor"), flags = doc.int(fd, "Flags")
        f.missing = !f.type3 && !(fd.map { $0.has("FontFile") || $0.has("FontFile2") || $0.has("FontFile3") } ?? false)
        f.fam = rMono.test(n) || flags & 1 != 0 ? "mono" : rSans.test(n) ? "sans" : flags & 2 != 0 || rSerif.test(n) ? "serif" : "sans"
        f.bold = rBold.test(n) || doc.int(fd, "FontWeight") >= 600 || flags & 262144 != 0; f.italic = rItal.test(n) || flags & 64 != 0
        n = rMT.swap(rRegular.swap(n, ""), "").replacingOccurrences(of: "-", with: " ").replacingOccurrences(of: ",", with: " "); f.name = n.isEmpty ? "?" : n
        func can(_ c: Int, _ u: String) { let u = plain(u); if !u.isEmpty, !u.unicodeScalars.contains(where: { $0.value < 32 || $0.value == 0xFFFD }), f.map[u] == nil { f.map[u] = c } }
        // ---- the table that says which letter every code is
        var table = false
        if let tu = doc.get(d, "ToUnicode").stream, let raw = try? doc.data(tu) {
            let s = PdfCore.latin(raw)
            func digits(_ h: String) -> Bytes { Bytes(h.utf8.filter { Lexer.hex($0) >= 0 }) }
            func hx(_ h: String) -> Int { digits(h).suffix(15).reduce(0) { $0 << 4 | Lexer.hex($1) } }
            func units(_ h: String) -> [UInt16] { let q = digits(h); var o: [UInt16] = [], i = 0; while i + 3 < q.count { o.append(UInt16(q[i..<i + 4].reduce(0) { $0 << 4 | Lexer.hex($1) })); i += 4 }; if q.count == 2 { o.append(UInt16(Lexer.hex(q[0]) << 4 | Lexer.hex(q[1]))) }; return o }
            func add(_ c: Int, _ u: [UInt16]) { table = true; let t = plain(String(decoding: u, as: UTF16.self)); if f.uni[c] == nil { f.uni[c] = t }; can(c, t) }
            for b in bfchar.all(s) { for m in bfcharRow.all(b[1]!) { add(hx(m[1]!), units(m[2]!)) } }
            for b in bfrange.all(s) { for m in bfrangeRow.all(b[1]!) {
                let a = hx(m[1]!), z = min(hx(m[2]!), a + 65535); if let l = m[4] { for (i, q) in hexPart.all(l).enumerated() { add(a + i, units(q[1]!)) }; continue }
                let u = units(m[3]!); if let last = u.last, a <= z { for c in a...z { add(c, u.dropLast() + [last &+ UInt16(truncatingIfNeeded: c - a)]) } }
            } }
        }
        // ---- widths and encoding
        if f.wide {
            f.unit = 2; f.def = doc.num(kid?["DW"] ?? .null, 1000); let enc = doc.get(d, "Encoding")
            if let w = doc.arr(kid, "W")?.l {
                var i = 0
                while i + 1 < w.count {
                    let a = Doc.whole(doc.num(w[i]))
                    if let l = doc.of(w[i + 1]).arr { for (j, x) in l.l.enumerated() { f.w[a + j] = doc.num(x) }; i += 2 }
                    else { if i + 2 >= w.count { break }; let z = min(Doc.whole(doc.num(w[i + 1])), a + 70000), v = doc.num(w[i + 2]); if a <= z { for c in a...z { f.w[c] = v } }; i += 3 }
                }
            }
            if let e = enc.name { f.vertical = e.hasSuffix("-V"); if e != "Identity-H" && e != "Identity-V" { f.unit = 0; f.ucs = !table && (e.contains("UCS2") || e.contains("UTF16")) } }
            else if let cm = enc.stream {
                f.unit = 0; f.identity = false; f.vertical = doc.int(cm.d, "WMode") == 1; let s = PdfCore.latin((try? doc.data(cm)) ?? []); func I(_ h: String?) -> Int { Int(h!, radix: 16)! }
                for b in cspace.all(s) { for m in pair.all(b[1]!) { f.space.append((m[1]!.utf8.count / 2, I(m[1]), I(m[2]))) } }
                for b in cidrange.all(s) { for m in triple.all(b[1]!) { f.cid.append((I(m[1]), I(m[2]), Int(m[3]!)!)) } }
                for b in cidchar.all(s) { for m in single.all(b[1]!) { f.cid.append((I(m[1]), I(m[1]), Int(m[2]!)!)) } }
                if f.cid.isEmpty { f.identity = true }
            }
            return f
        }
        f.unit = f.type3 ? 0 : 1; f.def = doc.num(fd?["MissingWidth"] ?? .null); let k3 = f.type3 ? doc.nums(d["FontMatrix"], 6).map { abs($0[0]) * 1000 } ?? 1 : 1
        let en = doc.get(d, "Encoding"), ed = en.pure, bas = ed != nil ? doc.name(ed, "BaseEncoding") : en.name ?? "", symbolic = flags & 4 != 0; var own: [Int: String] = [:]
        func put(_ c: Int, _ u: String) { if own[c] == nil { own[c] = u } }
        if let df = doc.arr(ed, "Differences") { var c = 0; for q in df.l { let v = doc.of(q); if let nm = v.name { own[c] = byName(nm); c += 1 } else { c = Doc.whole(doc.num(v)) } } }
        func one(_ c: Int) -> String { String(Unicode.Scalar(UInt8(c))) }
        if !full.contains("Symbol") && !full.contains("Dingbats") {
            if bas != "" || !symbolic || !table { for c in 32..<127 { put(c, one(c)) } }
            if bas.contains("Mac") { for (i, u) in highMac.enumerated() { put(128 + i, u) } }
            else if bas.contains("WinAnsi") || !table && type == "TrueType" { for i in 0..<32 { put(128 + i, String(decoding: [highWin[i]], as: UTF16.self)) }; for c in 160..<256 { put(c, one(c)) } }
        }
        for c in own.keys.sorted() { let u = own[c]!; if u.isEmpty { continue }; if f.uni[c] == nil { f.uni[c] = plain(u) }; if !subset || f.missing { can(c, u) } } // a font cut down to the letters it uses must not be trusted for the others
        if f.type3 { f.map = [:] }
        if let ws = doc.arr(d, "Widths") { let first = doc.int(d, "FirstChar"); for (i, x) in ws.l.enumerated() { f.w[first + i] = doc.num(x) * k3 } }
        else { for (c, u) in f.uni { let w = stdWidth(f.fam, f.bold, f.italic, u); if w > 0 { f.w[c] = Double(w) } } }
        return f
    }
}
