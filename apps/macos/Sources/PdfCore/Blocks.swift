import Foundation

public final class Line { public internal(set) var g: [Glyph] = [], s0 = 0.0, s1 = 0.0, t = 0.0, size = 0.0; var twin: [Glyph] = [], word = 0.0, main = "", face = "", color = "", text = "", long = 0; init(_ t: Double) { self.t = t } }
/// A piece of text with one look.
public struct Part: Equatable { public var s: Int, text: String; public init(_ s: Int, _ text: String) { self.s = s; self.text = text } }
struct Char: Equatable { let c: UInt16, s: Int }
/// A paragraph that can be changed. s goes along the line, t is the height of the baseline.
public final class Block {
    public internal(set) var lines: [Line] = [], th = 0.0, size = 0.0, lead = 0.0, left = 0.0, right = 0.0, indent = 0.0, limit = 0.0, align = "left", text = "", styles: [Style] = [], main = 0, locked = false
    /// Centre, width, height and angle on the page, from the top left corner.
    public internal(set) var box = (x: 0.0, y: 0.0, w: 0.0, h: 0.0, a: 0.0)
    var gap = 0.0, chars: [Char] = [], starts: [Int] = []
    public var parts: [Part] { var o: [Part] = [], i = 0; while i < chars.count { var j = i; while j < chars.count, chars[j].s == chars[i].s { j += 1 }; o.append(Part(chars[i].s, String(decoding: chars[i..<j].map(\.c), as: UTF16.self))); i = j }; return o }
}
public final class PageBlocks { public internal(set) var list: [Block] = [], total = 0, scan = 0, view: [Double] = [] }
public struct Look: Equatable { public var size: Double?, color: String?, align: String?, font: String?, bold = false, italic = false; public init() {} }
public struct Change { var cuts: [Cut] = [], puts: [Piece] = []; public internal(set) var other = Set<String>(), none = Set<String>(), more = 0 }
/// A piece of text of a page with the place of every letter, for searching. at: counted in UTF-16.
public struct TextRow { public var text = "", g: [(at: Int, g: Glyph)] = [], th = 0.0 }

/// From the letters of a page to lines and paragraphs that can be changed, and back.
public enum Blocks {
    private static let bullet = Re(#"^\s*([^\p{L}\p{N}\s]|\(?[\p{L}\p{N}]{1,3}[.)])\s*$"#), dash = Re("^[•▪◦‣●■–—]"), anyLetter = Re(#"\p{L}"#), small = Re(#"^\p{Ll}"#), liga = Re("^f[fil]+$")
    private static func most(_ l: [Glyph]) -> String { var n: [String: Int] = [:], best = "", top = 0; for g in l { n[g.st.key, default: 0] += 1 }; for g in l where n[g.st.key]! > top { top = n[g.st.key]!; best = g.st.key }; return best }

    private static func directions(_ l: [Glyph]) -> [(th: Double, g: [Glyph])] {
        var keys: [Double] = [], m: [Double: [Glyph]] = [:]
        for g in l { let k = (atan2(g.st.mat[1], g.st.mat[0]) * 360 / Double.pi).rounded(.toNearestOrEven) / 2; if m[k] == nil { keys.append(k) }; m[k, default: []].append(g) }
        return keys.map { k in let th = k * Double.pi / 180, c = cos(th), s = sin(th), q = m[k]!; for g in q { g.s = g.x * c + g.y * s; g.t = -g.x * s + g.y * c }; return (th, q) }
    }
    private static func rows(_ gl: [Glyph]) -> [[Glyph]] {
        var rows: [(t: Double, l: [Glyph])] = []
        for g in gl.enumerated().sorted(by: { ($1.element.t, $0.offset) < ($0.element.t, $1.offset) }).map(\.element) { if let r = rows.last, r.t - g.t < 0.12 * max(4, g.st.size) { rows[rows.count - 1].l.append(g) } else { rows.append((g.t, [g])) } }
        return rows.map { $0.l.sorted { ($0.s, $0.k, $0.i) < ($1.s, $1.k, $1.i) } }
    }

    /// The text of a page as one reads it, also when it is invisible (scans with recognised text).
    static func text(_ glyphs: [Glyph]) -> [TextRow] {
        var o: [TextRow] = []
        for (th, gl) in directions(glyphs.filter { !$0.u.isEmpty && !$0.st.f.vertical && $0.st.size > 0 }) {
            for l in rows(gl) {
                var r = TextRow(), n = 0; r.th = th; var p: Glyph?; func put(_ s: String) { r.text += s; n += s.utf16.count }
                for g in l {
                    let z = g.st.size
                    if let p {
                        if p.u == g.u, !g.blank, g.s - p.s < 0.12 * z { r.g.append((r.g.last!.at, g)); continue }
                        let gap = g.s - (p.s + max(p.body, p.adv)); if gap > 1.5 * z { put("  ") } else if gap > 0.17 * z, !g.blank, !p.blank { put(" ") }
                    }
                    r.g.append((n, g)); put(g.u); p = g
                }
                o.append(r)
            }
        }
        return o
    }
    public static func text(_ doc: Doc, _ page: Int) -> [TextRow] { text(PageText.read(doc, doc.pageList()[page].p).glyphs) }
    public static func find(_ doc: Doc, _ page: Int) -> PageBlocks { find(doc, doc.pageList()[page].p) }

    static func find(_ doc: Doc, _ page: Dict) -> PageBlocks {
        let (glyphs, total) = PageText.read(doc, page), a = doc.area(page), view = [a.x, a.y, a.x + a.w, a.y + a.h], res = PageBlocks(); res.total = total; res.view = view; res.scan = glyphs.lazy.filter { $0.dead && !$0.blank }.count
        for (th, gl) in directions(glyphs.filter { !$0.dead && (!$0.u.isEmpty || $0.w != 0) }) {
            var segs: [Line] = []
            for row in rows(gl) {
                var cur: Line?, end = 0.0, blanks = 0
                func flush() { if let c = cur { while c.g.last?.blank == true { c.g.removeLast() }; if !c.g.isEmpty { segs.append(c) } }; cur = nil }
                for g in row {
                    let z = g.st.size, blank = g.blank
                    if let c = cur {
                        let p = c.g.last!; if !blank, p.u == g.u, g.s - p.s < 0.12 * z, g.s >= p.s { c.twin.append(g); continue } // the same letter drawn twice to look bold
                        let gap = g.s - end; var cut = gap > 1.05 * z || gap < -0.9 * z || abs(z / c.g[0].st.size - 1) > 0.6
                        if !cut, gap > 0.35 * z, !blank, c.g.count < 12 { cut = bullet.test(c.g.map(\.u).joined()) }; if !cut, blank { blanks += 1; cut = blanks > 3 }; if cut { flush() }
                    }
                    if !blank { blanks = 0 }
                    if cur == nil { if blank { continue }; cur = Line(g.t) } else if g.s - end > 0.17 * z, !blank, !cur!.g.last!.blank { cur!.g.append(Glyph(gapAt: end, g.t, g.s - end, cur!.g.last!.st)) }
                    cur!.g.append(g); end = max(g.s + g.body, g.s + g.adv)
                }
                flush()
            }
            for l in segs {
                let real = l.g.filter { !$0.v }, last = l.g.last!; l.s0 = l.g[0].s; l.s1 = last.s + last.body; l.main = most(real); let s = real.first { $0.st.key == l.main }!.st; l.size = s.size; l.face = s.f.id; l.color = s.color; l.text = l.g.map(\.u).joined(); l.long = l.text.utf16.count
                l.word = (l.g.first(where: \.blank)?.s ?? l.s1) - l.s0
            }
            segs = segs.enumerated().sorted { ($1.element.t, $0.element.s0, $0.offset) < ($0.element.t, $1.element.s0, $1.offset) }.map(\.element); var pars: [[Line]] = []
            for l in segs {
                var best: Int?, i = pars.count - 1; let q = l.size
                while i >= 0, best == nil {
                    defer { i -= 1 }; let p = pars[i], z = p.last!, d = z.t - l.t; if d > 2.2 * q + 40 { break }
                    if abs(z.size / q - 1) > 0.04 || z.face != l.face || z.color != l.color || d < 0.85 * q || d > 1.9 * q || z.long < 30 || dash.test(l.text) { continue }; if p.count > 1, abs((p[p.count - 2].t - z.t) / d - 1) > 0.07 { continue }
                    let near = 0.4 * q, lined = p.count > 1 ? abs(p[1].s0 - l.s0) < near : abs(z.s0 - l.s0) < 3.5 * q, middle = abs((z.s0 + z.s1) / 2 - (l.s0 + l.s1) / 2) < near; if !lined && !middle { continue }
                    var right = z.s1; for x in segs where abs(x.s0 - l.s0) < 3 * q && abs(x.t - l.t) < 40 * q { right = max(right, x.s1) }; if z.s1 + 0.2 * q + l.word < right - 0.3 * q { continue }
                    if segs.contains(where: { x in x !== l && x !== z && x.t < z.t - 0.2 * q && x.t > l.t + 0.2 * q && x.s0 < l.s1 && x.s1 > l.s0 }) { continue }; best = i
                }
                if let best { pars[best].append(l) } else { pars.append([l]) }
            }
            for p in pars { res.list.append(make(p, th, view, segs)) }
        }
        return res
    }

    private static func make(_ lines: [Line], _ th: Double, _ view: [Double], _ segs: [Line]) -> Block {
        let c = cos(th), q = sin(th), z = lines[0].size, n = lines.count, b = Block(); b.lines = lines; b.th = th; b.size = z; func mid(_ l: Line) -> Double { (l.s0 + l.s1) / 2 }
        func same(_ l: some Sequence<Line>, _ f: (Line) -> Double) -> Bool { let a = l.map(f); return a.allSatisfy { abs($0 - a[0]) < 0.35 * z + 0.4 } }
        b.lead = n > 1 ? (lines[0].t - lines[n - 1].t) / Double(n - 1) : z * 1.2; b.left = (n > 1 ? lines.dropFirst() : lines[...]).map(\.s0).min()!; b.right = lines.map(\.s1).max()!; b.indent = lines[0].s0 - b.left
        let corners = [view[0] * c + view[1] * q, view[2] * c + view[1] * q, view[0] * c + view[3] * q, view[2] * c + view[3] * q], lo = corners.min()!, hi = corners.max()!, first = lines[0]
        if n > 1 {
            let left = same(lines.dropFirst(), \.s0); if !left, same(lines, mid) { b.align = "center" } else if !left, same(lines, \.s1) { b.align = "right" }
            else { b.align = (n > 2 ? same(lines.dropLast(), \.s1) : segs.filter { abs($0.s1 - first.s1) < 0.5 }.count > 2) ? "justify" : "left" }
        } else { b.align = abs(mid(first) - (lo + hi) / 2) < 1.5 && first.s0 - lo > 0.14 * (hi - lo) ? "center" : "left"; b.indent = 0 }
        if b.align == "center" || b.align == "right" { b.left = lines.map(\.s0).min()!; b.indent = 0 }
        let pad = min(36, max(6, b.left - lo)); var next = hi - pad; for x in segs where x.s0 >= b.right && !lines.contains(where: { $0 === x }) && lines.contains(where: { abs(x.t - $0.t) < z * 0.8 }) { next = min(next, x.s0 - 0.6 * z) }
        b.limit = n > 1 ? b.right : max(b.right, next); if n == 1, b.align == "center" { let m = mid(first), h = max(b.right - m, min(m - lo, hi - m) - pad); b.left = m - h; b.limit = m + h }
        var keys: [String: Int] = [:]
        for i in 0..<n {
            b.starts.append(b.chars.count); var g = lines[i].g[...]; let nx = i + 1 < n ? lines[i + 1] : nil, soft = nx != nil && g.last!.u == "-" && g.count > 2 && anyLetter.test(g[g.count - 2].u) && small.test(nx!.g[0].u); if soft { g = g.dropLast() }
            for x in g { let k: Int; if let h = keys[x.st.key] { k = h } else { k = b.styles.count; keys[x.st.key] = k; b.styles.append(x.st) }; x.sk = k; for ch in x.u.utf16 { b.chars.append(Char(c: ch, s: k)) } }
            let sk = g.last!.sk; if soft { b.chars.append(Char(c: 0xAD, s: sk)) } else if nx != nil { b.chars.append(Char(c: 32, s: sk)) }
        }
        b.text = String(decoding: b.chars.map(\.c), as: UTF16.self); b.main = b.styles.firstIndex { $0.key == first.main } ?? 0; b.locked = b.styles.contains { $0.f.op < 0 }
        let top = first.t + 0.95 * z, low = lines[n - 1].t - 0.28 * z, s0 = lines.map(\.s0).min()!, w = b.right - s0, sm = s0 + w / 2, tm = (top + low) / 2; b.box = (sm * c - tm * q - view[0], view[3] - (sm * q + tm * c), w, top - low, -th * 180 / Double.pi)
        let gaps = lines.flatMap(\.g).filter { $0.u == " " }.map(\.body).sorted(); b.gap = gaps.isEmpty ? 0.27 * z : gaps[gaps.count / 2]; return b
    }

    // ---------------------------------------------------------------- writing
    static let std = ["sans": ["Helvetica", "Helvetica-Bold", "Helvetica-Oblique", "Helvetica-BoldOblique"], "serif": ["Times-Roman", "Times-Bold", "Times-Italic", "Times-BoldItalic"], "mono": ["Courier", "Courier-Bold", "Courier-Oblique", "Courier-BoldOblique"]]
    private struct Lt { var u = "", hex = "", n = 1, k = -1, w = 0.0, a = 0.0, s = 0.0, t = 0.0, gap = false, none = false, std: String? = nil, st: Style }
    private static func hexOf(_ code: Int, _ len: Int) -> String { let s = String(code, radix: 16); return String(repeating: "0", count: max(0, len * 2 - s.utf8.count)) + s }
    private static func str(_ t: ArraySlice<UInt16>) -> String { String(decoding: t, as: UTF16.self) }
    private static func letter(_ st: Style, _ text: [UInt16], _ i: Int, _ o: Look, std forced: String? = nil) -> Lt {
        let f = st.f
        if o.font == nil, forced == nil {
            for n in stride(from: 3, to: 0, by: -1) where i + n <= text.count {
                let u = str(text[i..<i + n]), seen = f.seen[u]; if n > 1, seen == nil, !liga.test(u) { continue }; let code: Int, w: Double
                if let seen { (code, w) = seen } else { guard f.unit != 0, let c = f.map[u] else { continue }; code = c; w = f.width(c) }
                if w == 0 { if u != " " { continue }; break }; return Lt(u: u, hex: hexOf(code, f.wide ? 2 : 1), n: n, w: w, st: st)
            }
        }
        let pairUp = UTF16.isLeadSurrogate(text[i]) && i + 1 < text.count, c = forced ?? str(text[i..<i + (pairUp ? 2 : 1)]), fam = o.font ?? f.fam, b = o.font != nil ? o.bold : f.bold, it = o.font != nil ? o.italic : f.italic; if c == " " { return Lt(u: c, gap: true, st: st) }
        let sw = PdfFont.stdWidth(fam, b, it, c), n = c.utf16.count; return sw > 0 ? Lt(u: c, n: n, w: Double(sw), std: std[fam]![(b ? 1 : 0) + (it ? 2 : 0)], st: st) : Lt(u: c, n: n, none: true, st: st)
    }
    private static func cutsOf(_ l: [Glyph]) -> [Cut] {
        var o: [Cut] = []; let m = Dictionary(grouping: l.filter { !$0.v }, by: \.k)
        for k in m.keys.sorted() { var c: Cut?; for x in m[k]!.sorted(by: { $0.i < $1.i }) { if let p = c, p.to == x.i { c = Cut(k: p.k, from: p.from, to: x.i + 1, count: p.count, skip: p.skip - x.skip); o[o.count - 1] = c! } else { c = Cut(k: x.k, from: x.i, to: x.i + 1, count: x.count, skip: -x.skip); o.append(c!) } } }
        return o
    }
    private static func emit(_ l: [Lt], _ b: Block, _ o: Look, _ k: Double, _ dx: Double = 0, _ dy: Double = 0) -> [Piece] {
        let c = cos(b.th), q = sin(b.th); var at = 0.0, ct = 0.0, r: [Piece] = [], key = "", part = false, word = false, run = -1 // readers round widths with decimals: every word starts again from its exact place
        for g in l {
            if g.gap { word = true; continue }; let st = g.st, size = st.size * k, x = g.s + dx, t = g.t + dy, font = g.std.map(FontRef.std) ?? .op(st.f.op), color = o.color ?? st.color, mk = "\(font)|\(Int((size * 1000).rounded()))|\(color)|\(st.tr)|\(st.al)|\(st.mat)"
            if r.isEmpty || key != mk || abs(ct - t) > 0.01 || part && (g.k < 0 ? word : g.k != run) { part = false; r.append(Piece(m: st.mat + [x * c - t * q, x * q + t * c], tr: st.tr, lw: st.lw * k, op: st.al, size: size, color: color, font: font)); key = mk; ct = t; at = x }
            let d = x - at, e = r.count - 1; if abs(d) > 0.003 * size { r[e].items.append(.move(-d / (size * st.hs) * 1000)); at = x }
            let v = g.std != nil ? g.u : g.hex; if case .text(let s)? = r[e].items.last { r[e].items[r[e].items.count - 1] = .text(s + v) } else { r[e].items.append(.text(v)) }
            at += g.w / 1000 * size * st.hs; word = g.u == " "; run = g.k; if g.w != g.w.rounded(.down) { part = true }
        }
        return r
    }

    /// The paragraph with other words or another look; nil when nothing changes.
    public static func rewrite(_ b: Block, _ list: [Part], _ look: Look? = nil) -> Change? {
        let o = look ?? Look(); var chars: [Char] = []; for p in list { for ch in p.text.utf16 where ch != 13 { chars.append(Char(c: ch == 0xA0 ? 32 : ch, s: b.styles.indices.contains(p.s) ? p.s : b.main)) } }
        while let c = chars.last?.c, c == 32 || c >= 9 && c <= 13 { chars.removeLast() }
        let text = chars.map(\.c), k = o.size.map { $0 / b.styles[b.main].size } ?? 1, align = o.align ?? b.align, restyle = abs(k - 1) > 1e-3 || o.color != nil || o.align != nil && o.align != b.align || o.font != nil; var from = 0
        if !restyle {
            var same = 0; while same < text.count, same < b.chars.count, chars[same] == b.chars[same] { same += 1 }; if same == text.count, same == b.chars.count { return nil }
            while from + 1 < b.lines.count { let s = b.starts[from + 1], w = b.chars[s...].firstIndex { [32, 9, 10, 0xAD].contains($0.c) }; if same < (w.map { $0 + 1 } ?? b.chars.count + 1) { break }; from += 1 }
        }
        func wide(_ g: Lt) -> Double { if g.gap { return b.gap * k }; let st = g.st, body = g.w / 1000 * st.size * k * st.hs; return align == "justify" ? body : body + st.tc * k + (g.u == " " ? st.tw * k : 0) }
        struct Word { var l: [Lt] = [], sp: Lt?, nl = false, soft: Lt? }
        var res = Change(), words: [Word] = [], open = false, i = from < b.starts.count ? b.starts[from] : 0
        while i < text.count {
            let st = b.styles[chars[i].s], ch = text[i]; if ch == 10 { words.append(Word(nl: true)); open = false; i += 1; continue }
            if ch == 0xAD { if open { var h = letter(st, [45], 0, o); if !h.none { h.a = wide(h); words[words.count - 1].soft = h } }; open = false; i += 1; continue }
            var g = letter(st, text, i, o); let n = g.n
            if g.none { let alt: UInt16? = g.u == "\t" ? 32 : g.u == "′" ? 39 : ["‐", "‑", "−"].contains(g.u) ? 45 : nil; guard let alt else { res.none.insert(g.u); i += n; continue }; g = letter(st, [alt], 0, o); if g.none { res.none.insert(g.u); i += n; continue } }
            if g.std != nil, o.font == nil { res.other.insert(g.u) }; g.a = wide(g); i += n
            if g.u == " " { words.append(Word(sp: g)); open = false } else { if !open { words.append(Word()); open = true }; words[words.count - 1].l.append(g); if ch == 45, words[words.count - 1].l.count > 1 { open = false } }
        }
        for j in words.indices { // a word is never half in one font and half in another
            let l = words[j].l; if !l.contains(where: { $0.std != nil }) || l.allSatisfy({ $0.std != nil }) { continue }; var n: [Lt] = [], bad = false
            for g in l { if g.std != nil { n.append(g); continue }; for u in g.u.utf16 { let s = str([u]); var h = letter(g.st, [u], 0, o, std: s); if h.none { bad = true }; h.a = wide(h); n.append(h) } }; if !bad { words[j].l = n }
        }
        var lines: [(l: [Lt], w: Double, hard: Bool)] = [], line: [Lt] = [], lw = 0.0, soft: Lt?, sp: [Lt] = []
        func room(_ i: Int) -> Double { (b.limit - b.left - (i == 0 && align != "center" && align != "right" ? b.indent : 0)) * 1.002 + 0.05 }
        func close(_ hard: Bool) { lines.append((line, lw, hard)); line = []; lw = 0; sp = []; soft = nil }
        for x in words {
            if x.nl { close(true); continue }; if let s = x.sp { sp.append(s); continue }; let gap = sp.reduce(0) { $0 + $1.a }, w = x.l.reduce(0) { $0 + $1.a }
            if !line.isEmpty, lw + gap + w > room(from + lines.count) { if sp.isEmpty, let s = soft { line.append(s); lw += s.a }; close(false) } else if !line.isEmpty || !sp.isEmpty && lines.isEmpty && from == 0 { line += sp; lw += gap }
            line += x.l; lw += w; soft = x.soft; sp = []
        }
        close(true); while lines.last?.l.isEmpty == true { lines.removeLast() }
        func base(_ i: Int) -> Double { k == 1 ? (i < b.lines.count ? b.lines[i].t : b.lines.last!.t - Double(i - b.lines.count + 1) * b.lead) : b.lines[0].t - Double(i) * b.lead * k }
        var done: [Lt] = []
        for (j, (l, w, hard)) in lines.enumerated() {
            let i = from + j, full = b.limit - b.left, ind = i == 0 && (align == "left" || align == "justify") ? b.indent : 0; var s = align == "center" ? b.left + (full - w) / 2 : align == "right" ? b.limit - w : b.left + ind, extra = 0.0
            if align == "justify", !hard { let n = l.filter { $0.u == " " }.count, d = n > 0 ? (full - ind - w) / Double(n) : 0; if n > 0, d < 1.5 * b.size * k, d > -0.1 * b.size { extra = d } }
            for g in l { var x = g; x.s = s; x.t = base(i); done.append(x); s += g.a + (g.u == " " ? extra : 0) }
        }
        res.cuts = cutsOf(b.lines.dropFirst(from).flatMap { $0.g + $0.twin }); res.puts = emit(done, b, o, k); res.more = from + lines.count - b.lines.count; return res
    }
    public static func shift(_ b: Block, _ dx: Double, _ dy: Double) -> Change {
        let c = cos(b.th), q = sin(b.th), l = b.lines.flatMap(\.g).map { g in Lt(u: g.u, hex: g.v ? "" : hexOf(g.code, g.len), k: g.v ? -1 : g.k, w: g.w, s: g.s, t: g.t, gap: g.v, st: g.st) }
        var r = gone(b); r.puts = emit(l, b, Look(), 1, dx * c + dy * q, -dx * q + dy * c); return r
    }
    public static func gone(_ b: Block) -> Change { Change(cuts: cutsOf(b.lines.flatMap { $0.g + $0.twin })) }
    public static func edit(_ p: PageBlocks, _ l: [Change]) -> TextEdit { TextEdit(total: p.total, cuts: l.flatMap(\.cuts), puts: l.flatMap(\.puts)) }

    private static let blanks = Re(#"\s+"#)
    /// Find and replace inside a paragraph: how many and the new pieces, or nil.
    public static func swap(_ b: Block, _ word: String, _ by: String, whole: Bool, exact: Bool) -> (n: Int, parts: [Part])? {
        let esc = blanks.swap(word, " ").components(separatedBy: " ").map(NSRegularExpression.escapedPattern).joined(separator: "\\s+"), re = Re(whole ? "(?<![\\p{L}\\p{N}_])\(esc)(?![\\p{L}\\p{N}_])" : esc, i: !exact)
        let at = b.chars.indices.filter { b.chars[$0].c != 0xAD }, flat = String(decoding: at.map { b.chars[$0].c }, as: UTF16.self); var o: [Char] = [], from = 0, n = 0
        for m in re.all(flat) where m.len > 0 { let a = at[m.at], z = at[m.at + m.len - 1] + 1; o += b.chars[from..<a]; o += by.utf16.map { Char(c: $0, s: b.chars[a].s) }; from = z; n += 1 }
        if n == 0 { return nil }; o += b.chars[from...]; let t = Block(); t.chars = o; return (n, t.parts)
    }
}
