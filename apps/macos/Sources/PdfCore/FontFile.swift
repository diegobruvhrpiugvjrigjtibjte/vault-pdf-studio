import Foundation

/// The font kept inside a document, made into one that a program can use: a PDF leaves out the names, the measures and the table of letters.
public enum FontFile {
    // the first 229 names every CFF font knows, as letters (\u{1} and \u{2} are fi and fl)
    private static let std = " !\"#$%&’()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_‘abcdefghijklmnopqrstuvwxyz{|}~¡¢£⁄¥ƒ§¤'“«‹›\u{1}\u{2}–†‡·¶•‚„”»…‰¿`´ˆ˜¯˘˙¨˚¸˝˛ˇ—ÆªŁØŒºæıłøœß¹¬µ™Ð½±Þ¼÷¦°þ¾²®−ð×³©ÁÂÄÀÅÃÇÉÊËÈÍÎÏÌÑÓÔÖÒÕŠÚÛÜÙÝŸŽáâäàåãçéêëèíîïìñóôöòõšúûüùýÿž".unicodeScalars.map { String($0) }
    private static func u2(_ b: Bytes, _ i: Int) -> Int { i >= 0 && i + 2 <= b.count ? Int(b[i]) << 8 | Int(b[i + 1]) : 0 }
    private static func u4(_ b: Bytes, _ i: Int) -> Int { i >= 0 && i + 4 <= b.count ? u2(b, i) << 16 | u2(b, i + 2) : 0 }
    private struct Out {
        var b = Bytes()
        mutating func u2(_ l: Int...) { for v in l { b.append(UInt8(truncatingIfNeeded: v >> 8)); b.append(UInt8(truncatingIfNeeded: v)) } }
        mutating func u4(_ l: Int...) { for v in l { u2(v >> 16, v) } }
    }

    private static func tables(_ b: Bytes) -> [String: Bytes] {
        var t: [String: Bytes] = [:]
        for i in 0..<u2(b, 4) { let o = 12 + i * 16; if o + 16 > b.count { break }; let at = u4(b, o + 8), len = u4(b, o + 12); if at < b.count { t[latin(b[o..<o + 4])] = Bytes(b[at..<min(b.count, at + len)]) } }
        return t
    }

    /// A complete OpenType font called name, or nil when it cannot be made.
    public static func make(_ f: PdfFont, _ name: String) -> Data? {
        guard let doc = f.src, let d = f.d, !f.type3, !f.missing else { return nil }
        let kid = f.wide ? doc.arr(d, "DescendantFonts")?.l.first.flatMap { doc.dict($0) } : nil, fd = doc.sub(kid ?? d, "FontDescriptor")
        guard let s = doc.get(fd, "FontFile2").stream ?? doc.get(fd, "FontFile3").stream, let raw = try? doc.data(s), raw.count >= 20 else { return nil }
        let sfnt = [0x10000, 0x4F54544F, 0x74727565].contains(u4(raw, 0)), t = sfnt ? tables(raw) : [:], cff = sfnt ? t["CFF "] : raw, c = cff.flatMap(Cff.init); if cff != nil && c == nil || c == nil && t["glyf"] == nil { return nil }
        let glyphs = c?.count ?? u2(t["maxp"] ?? [], 4), em = c?.em ?? u2(t["head"] ?? [], 18); if glyphs < 1 || em < 16 { return nil }; let flags = doc.int(fd, "Flags")
        // ---- which drawing every code is
        let gid: (Int, String) -> Int, maps = t["cmap"].map(Self.maps) ?? [:]
        if f.wide { let gids = doc.get(kid, "CIDToGIDMap").stream.flatMap { try? doc.data($0) }; gid = { code, _ in let cid = f.cidOf(code); if let gids { return u2(gids, cid * 2) }; if let c, c.cid { return c.ofCid[cid] ?? 0 }; return cid } }
        else if let c {
            var named: [Int: String] = [:]; if let df = doc.arr(doc.sub(d, "Encoding"), "Differences") { var i = 0; for q in df.l { let v = doc.of(q); if let nm = v.name { named[i] = nm; i += 1 } else { i = Doc.whole(doc.num(v)) } } }
            gid = { code, u in if let nm = named[code], let a = c.ofName[nm] { return a }; return c.ofLetter[u] ?? c.ofCode[code] ?? 0 }
        } else {
            gid = { code, u in
                func one(_ a: Int, _ b: Int, _ v: Int) -> Int { maps[a << 16 | b]?[v] ?? 0 }; let uni = one(3, 1, Int(u.unicodeScalars.first!.value)), s1 = one(3, 0, 0xF000 + code), sym = s1 > 0 ? s1 : one(3, 0, code), mac = one(1, 0, code)
                return flags & 4 != 0 ? (sym > 0 ? sym : mac > 0 ? mac : uni) : (uni > 0 ? uni : mac > 0 ? mac : sym)
            }
        }
        var list: [Int: Int] = [:], wide: [Int: Double] = [:]
        for (u, code) in f.map.map({ ($0.key, $0.value) }) + f.seen.map({ ($0.key, $0.value.code) }) { let sc = u.unicodeScalars; guard sc.count == 1 else { continue }; let q = gid(code, u); if q <= 0 || q >= glyphs { continue }; list[Int(sc.first!.value)] = q; wide[q] = f.width(code) }
        if list.isEmpty { return nil }
        // ---- the tables
        var o: [String: Bytes] = [:]; if c == nil { for n in ["glyf", "loca", "cvt ", "fpgm", "prep", "head", "hhea", "hmtx", "maxp"] { if let b = t[n] { o[n] = b } } }
        if c != nil {
            o["CFF "] = cff!; var h = Out(); h.u4(0x10000, 0x10000, 0, 0x5F0F3CF5); h.u2(3, em); h.u4(0, 0, 0, 0); h.u2(0, -em / 4, em, em, 0, 6, 2, 0, 0); o["head"] = h.b
            var m = Out(); m.u4(0x5000); m.u2(glyphs); o["maxp"] = m.b; var e = Out(); e.u4(0x10000); e.u2(em * 4 / 5, -em / 5, 0, em, 0, 0, em, 1, 0, 0, 0, 0, 0, 0, 0, glyphs); o["hhea"] = e.b
            var x = Out(); for i in 0..<glyphs { x.u2(Int(((wide[i] ?? 500) * Double(em) / 1000).rounded()), 0) }; o["hmtx"] = x.b
        }
        guard let head = o["head"], var hhea = o["hhea"], o["hmtx"] != nil, o["maxp"] != nil, o["loca"] != nil || c != nil, head.count >= 54, hhea.count >= 36 else { return nil }
        var up = Int(Int16(truncatingIfNeeded: u2(hhea, 4))), down = Int(Int16(truncatingIfNeeded: u2(hhea, 6)))
        if up <= 0 || up > em * 3 || down < -em * 2 || down > 0 { up = em * 4 / 5; down = -em / 5; var h = Out(); h.u2(up, down); hhea.replaceSubrange(4..<8, with: h.b); o["hhea"] = hhea }
        if list[32] == nil, c == nil { for m in maps.values { if let sp = m[32], sp > 0, sp < glyphs { list[32] = sp; break } } }
        let keys = list.keys.sorted(), four = keys.filter { $0 < 0xFFFF }, seg = four.count + 1; func log(_ n: Int) -> (Int, Int) { var p = 1, l = 0; while p * 2 <= n { p *= 2; l += 1 }; return (p, l) }
        var (pow, lg) = log(seg); var f4 = Out(); f4.u2(4, 16 + seg * 8, 0, seg * 2, pow * 2, lg, seg * 2 - pow * 2); for x in four { f4.u2(x) }; f4.u2(0xFFFF, 0); for x in four { f4.u2(x) }; f4.u2(0xFFFF); for x in four { f4.u2(list[x]! - x) }; f4.u2(1); for _ in 0..<seg { f4.u2(0) }
        var cm = Out(); cm.u2(0, 2, 3, 1); cm.u4(20); cm.u2(3, 10); cm.u4(20 + f4.b.count); cm.b += f4.b; cm.u2(12, 0); cm.u4(16 + list.count * 12, 0, list.count); for x in keys { cm.u4(x, x, list[x]!) }; o["cmap"] = cm.b
        var nt = Out(), data = Out(); let ids = [(1, name), (2, "Regular"), (3, name), (4, name), (5, "Version 1.0"), (6, name)]; nt.u2(0, ids.count, 6 + ids.count * 12); for (id, s) in ids { nt.u2(3, 1, 0x409, id, s.utf16.count * 2, data.b.count); for u in s.utf16 { data.u2(Int(u)) } }; o["name"] = nt.b + data.b
        var ps = Out(); ps.u4(0x30000, 0); ps.u2(-em / 10, em / 20); ps.u4(0, 0, 0, 0, 0); o["post"] = ps.b
        var os = Out(); os.u2(3, em / 2, 400, 5, 0, em / 2, em / 2, 0, em / 10, em / 2, em / 2, 0, em / 3, em / 20, em / 4, 0); os.b += Bytes(repeating: 0, count: 10); os.u4(1, 0, 0, 0); os.b += Bytes("    ".utf8)
        os.u2(0x40, min(0xFFFF, keys.first!), min(0xFFFF, keys.last!), up, down, 0, max(0, up), max(0, -down)); os.u4(1, 0); os.u2(em / 2, em * 7 / 10, 0, 32, 1); o["OS/2"] = os.b
        // ---- one file
        let tags = o.keys.sorted { Array($0.utf8).lexicographicallyPrecedes(Array($1.utf8)) }; (pow, lg) = log(tags.count); var r = Out(), at = 12 + tags.count * 16; r.u4(c != nil ? 0x4F54544F : 0x10000); r.u2(tags.count, pow * 16, lg, tags.count * 16 - pow * 16)
        for x in tags { let b = o[x]!; var sum: UInt32 = 0, i = 0; while i < b.count { for k in 0..<4 { sum = sum &+ (i + k < b.count ? UInt32(b[i + k]) << UInt32(24 - 8 * k) : 0) }; i += 4 }; r.b += Bytes(x.utf8); r.u4(Int(sum), at, b.count); at += (b.count + 3) & ~3 }
        for x in tags { r.b += o[x]!; r.b += Bytes(repeating: 0, count: (4 - o[x]!.count % 4) % 4) }
        return Data(r.b)
    }

    private static func maps(_ c: Bytes) -> [Int: [Int: Int]] {
        var all: [Int: [Int: Int]] = [:]
        for i in 0..<min(64, u2(c, 2)) {
            var m: [Int: Int] = [:]; let s = u4(c, 8 + i * 8), kind = u2(c, s)
            if kind == 0 { for u in 0..<256 where s + 6 + u < c.count { m[u] = Int(c[s + 6 + u]) } }
            else if kind == 6 { let a = u2(c, s + 6); for u in 0..<u2(c, s + 8) { m[a + u] = u2(c, s + 10 + u * 2) } }
            else if kind == 4 {
                let n = u2(c, s + 6) / 2
                for q in 0..<n { let z = u2(c, s + 14 + q * 2), a = u2(c, s + 16 + n * 2 + q * 2), d = u2(c, s + 16 + n * 4 + q * 2), ro = s + 16 + n * 6 + q * 2, r = u2(c, ro); var u = a; while u <= z, u < 0xFFFF { let id = r != 0 ? u2(c, ro + r + (u - a) * 2) : u; if id != 0 || r == 0 { m[u] = (id + d) & 0xFFFF }; u += 1 } }
            }
            else if kind == 12 { for q in 0..<min(u4(c, s + 12), 20000) { let p = s + 16 + q * 12, a = u4(c, p), z = u4(c, p + 4), d = u4(c, p + 8); var u = a; while u <= z, u - a < 70000 { m[u] = d + u - a; u += 1 } } }
            all[u2(c, 4 + i * 8) << 16 | u2(c, 6 + i * 8)] = m
        }
        return all
    }

    /// What is needed of a font in the compact format: how many drawings, their names, numbers and codes.
    private final class Cff {
        let b: Bytes; var count = 0, em = 1000, cid = false, ofCid: [Int: Int] = [:], ofCode: [Int: Int] = [:], ofName: [String: Int] = [:], ofLetter: [String: Int] = [:], bad = false
        func at(_ i: Int) -> Int { if i < 0 || i >= b.count { bad = true; return 0 }; return Int(b[i]) }
        func index(_ p: Int) -> (l: [(a: Int, z: Int)], end: Int) {
            let n = u2(b, p); if n == 0 { return ([], p + 2) }; let s = at(p + 2), base = p + 2 + (n + 1) * s; func off(_ i: Int) -> Int { var v = 0; for k in 0..<s { v = v << 8 | at(p + 3 + i * s + k) }; return v }
            if s < 1 || s > 4 { bad = true; return ([], p + 2) }; return ((0..<n).map { (base + off($0), base + off($0 + 1)) }, base + off(n))
        }
        func words(_ a: Int, _ z: Int) -> [Int: [Double]] {
            var d: [Int: [Double]] = [:], l: [Double] = [], i = a; func next() -> Int { i += 1; return at(i - 1) }
            while i < z, !bad {
                var x = next()
                if x <= 21 { if x == 12 { x = 1200 + next() }; d[x] = l; l = [] }
                else if x == 28 { l.append(Double(Int16(truncatingIfNeeded: next() << 8 | next()))) }
                else if x == 29 { var v = 0; for _ in 0..<4 { v = v << 8 | next() }; l.append(Double(Int32(truncatingIfNeeded: v))) }
                else if x == 30 { var s = "", on = true; while on, !bad { let v = next(); for q in [v >> 4, v & 15] { if q == 15 { on = false; break }; s += q < 10 ? String(q) : q == 10 ? "." : q == 11 ? "E" : q == 12 ? "E-" : q == 14 ? "-" : "" } }; l.append(Double(s) ?? 0) }
                else if x >= 32 && x <= 246 { l.append(Double(x - 139)) } else if x >= 247 && x <= 250 { l.append(Double((x - 247) * 256 + next() + 108)) } else if x >= 251 && x <= 254 { l.append(Double(-(x - 251) * 256 - next() - 108)) }
            }
            return d
        }
        init?(_ b: Bytes) {
            self.b = b; let names = index(at(2)), top = index(names.end), str = index(top.end); guard let t = top.l.first, !bad else { return nil }; let w = words(t.a, t.z); func one(_ k: Int) -> Int { w[k]?.first.map(Doc.whole) ?? 0 }
            cid = w[1230] != nil; if let m = w[1207]?.first, m > 0 { em = min(16384, max(16, Int((1 / m).rounded()))) }; count = u2(b, one(17)); if count < 1 { return nil }
            var sid = [Int](repeating: 0, count: count), p = one(15)
            if p <= 2 { for g in 0..<count { sid[g] = g } } else { let kind = at(p); p += 1; var g = 1; while g < count, !bad { let v = u2(b, p); p += 2; var left = 0; if kind == 1 { left = at(p); p += 1 } else if kind > 1 { left = u2(b, p); p += 2 } else if p > b.count { bad = true }; for k in 0...left where g < count { sid[g] = v + k; g += 1 } } }
            if bad { return nil }
            if count > 1 { for g in 1..<count {
                if cid { ofCid[sid[g]] = g; continue }
                if sid[g] >= 391 { if sid[g] - 391 < str.l.count { let (a, z) = str.l[sid[g] - 391]; if a <= z, z <= b.count { let n = latin(b[a..<z]); if ofName[n] == nil { ofName[n] = g }; let u = PdfFont.byName(n); if !u.isEmpty, ofLetter[u] == nil { ofLetter[u] = g } } } }
                else if sid[g] <= std.count, sid[g] > 0 { let u = std[sid[g] - 1]; if ofLetter[u] == nil { ofLetter[u] = g } }
            } }
            var e = one(16); if cid || e <= 1 { return }; let fmt = at(e) & 127, cnt = at(e + 1); e += 2; var g = 1
            for _ in 0..<cnt { let first = at(e); e += 1; if fmt == 0 { ofCode[first] = g; g += 1 } else { let left = at(e); e += 1; for k in 0...left { ofCode[first + k] = g; g += 1 } } }
            if bad { return nil }
        }
    }
}
