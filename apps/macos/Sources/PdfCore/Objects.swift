import Foundation

/// Something that went wrong, with a code the interface turns into words.
public struct PdfFail: Error, CustomStringConvertible {
    public let code: String, detail: String
    public init(_ code: String, _ detail: String = "") { self.code = code; self.detail = detail }
    public var description: String { detail.isEmpty ? code : "\(code): \(detail)" }
}
public typealias Bytes = [UInt8]

/// The values of a PDF. Dictionaries, lists, strings and streams are shared, as in the file.
public enum Value {
    case null, bool(Bool), int(Int), real(Double), name(String), ref(Int), str(Str), arr(Arr), dict(Dict), stream(PdfStream)
    public var name: String? { if case .name(let s) = self { return s }; return nil }
    public var ref: Int? { if case .ref(let n) = self { return n }; return nil }
    public var int: Int? { if case .int(let n) = self { return n }; return nil }
    public var bool: Bool? { if case .bool(let n) = self { return n }; return nil }
    public var arr: Arr? { if case .arr(let n) = self { return n }; return nil }
    public var str: Str? { if case .str(let n) = self { return n }; return nil }
    public var stream: PdfStream? { if case .stream(let n) = self { return n }; return nil }
    /// Only a real dictionary, not the one of a stream.
    public var pure: Dict? { if case .dict(let n) = self { return n }; return nil }
    /// A dictionary, also the one of a stream.
    public var dict: Dict? { switch self { case .dict(let d): return d; case .stream(let s): return s.d; default: return nil } }
    public var number: Double? { switch self { case .int(let n): return Double(n); case .real(let f): return f; default: return nil } }
    public var isNull: Bool { if case .null = self { return true }; return false }
}
public final class Str {
    public var b: Bytes
    public init(_ b: Bytes) { self.b = b }
    /// The text of a string: UTF-16, UTF-8 or the encoding of PDF documents.
    public var text: String {
        if b.count >= 2, b[0] == 0xFE, b[1] == 0xFF { return utf16(b[2...], big: true) }
        if b.count >= 2, b[0] == 0xFF, b[1] == 0xFE { return utf16(b[2...], big: false) }
        if b.count >= 3, b[0] == 0xEF, b[1] == 0xBB, b[2] == 0xBF { return String(decoding: b[3...], as: UTF8.self) }
        var s = String.UnicodeScalarView()
        for c in b { s.append(c >= 0x80 && c <= 0xA0 ? Str.high[Int(c) - 0x80] : c >= 0x18 && c <= 0x1F ? Str.low[Int(c) - 0x18] : Unicode.Scalar(c)) }
        return String(s)
    }
    public static func of(_ s: String) -> Str {
        if s.utf8.allSatisfy({ $0 < 127 }) { return Str(Bytes(s.utf8)) }
        var o: Bytes = [0xFE, 0xFF]; for u in s.utf16 { o.append(UInt8(u >> 8)); o.append(UInt8(u & 255)) }; return Str(o)
    }
    static let high = Array("•†‡…—–ƒ⁄‹›−‰„“”‘’‚™ﬁﬂŁŒŠŸŽıłœšž\u{fffd}€".unicodeScalars), low = Array("˘ˇˆ˙˝˛˚˜".unicodeScalars)
}
func utf16(_ b: ArraySlice<UInt8>, big: Bool) -> String {
    var u: [UInt16] = []; var i = b.startIndex
    while i + 1 < b.endIndex { u.append(big ? UInt16(b[i]) << 8 | UInt16(b[i + 1]) : UInt16(b[i + 1]) << 8 | UInt16(b[i])); i += 2 }
    return String(decoding: u, as: UTF16.self)
}
/// Every byte is the letter with the same number.
public func latin(_ b: some Sequence<UInt8>) -> String { var s = String.UnicodeScalarView(); for c in b { s.append(Unicode.Scalar(c)) }; return String(s) }
public func latinBytes(_ s: String) -> Bytes { s.unicodeScalars.map { UInt8(truncatingIfNeeded: $0.value) } }
public func hex(_ b: some Sequence<UInt8>) -> String {
    let d = Array("0123456789abcdef".utf8); var o = Bytes(); for c in b { o.append(d[Int(c >> 4)]); o.append(d[Int(c & 15)]) }; return String(decoding: o, as: UTF8.self)
}

public final class Arr {
    public var l: [Value]
    public init(_ l: [Value] = []) { self.l = l }
    public static func nums(_ n: Double...) -> Arr { Arr(n.map { .real($0) }) }
    public var count: Int { l.count }
}
/// Keeps the order in which the keys were written.
public final class Dict {
    public private(set) var keys: [String] = []
    private var vals: [Value] = []
    private var index: [String: Int]? // only for the long ones
    public init() {}
    public init(_ d: Dict) { keys = d.keys; vals = d.vals; index = d.index }
    public init(_ l: KeyValuePairs<String, Value>) { for (k, v) in l { self[k] = v } }
    public var count: Int { keys.count }
    public var pairs: [(String, Value)] { Array(zip(keys, vals)) }
    public var values: [Value] { vals }
    private func find(_ k: String) -> Int? {
        if let index { return index[k] }
        for i in 0..<keys.count where keys[i] == k { return i }
        return nil
    }
    /// The value as it is written, null when missing.
    public subscript(_ k: String) -> Value {
        get { if let i = find(k) { return vals[i] }; return .null }
        set {
            if let i = find(k) { vals[i] = newValue; return }
            keys.append(k); vals.append(newValue)
            if index != nil { index![k] = keys.count - 1 } else if keys.count > 20 { var m: [String: Int] = [:]; for (i, q) in keys.enumerated() { m[q] = i }; index = m }
        }
    }
    public func has(_ k: String) -> Bool { find(k) != nil }
    @discardableResult public func remove(_ k: String) -> Bool {
        guard let i = find(k) else { return false }
        keys.remove(at: i); vals.remove(at: i)
        if index != nil { var m: [String: Int] = [:]; for (i, q) in keys.enumerated() { m[q] = i }; index = m }
        return true
    }
    public func add(_ k: String, _ v: Value) { if find(k) == nil { self[k] = v } }
}
public final class PdfStream {
    public var d: Dict, raw: Bytes
    public init(_ d: Dict, _ raw: Bytes) { self.d = d; self.raw = raw }
}

enum Token { case value(Value), word(String), closeArr, closeDict, end }

/// Reads the pieces of a PDF from its bytes.
struct Lexer {
    let b: Bytes
    var i: Int
    init(_ b: Bytes, _ at: Int = 0) { self.b = b; i = at }
    @inline(__always) static func white(_ c: UInt8) -> Bool { c == 32 || c == 10 || c == 13 || c == 9 || c == 0 || c == 12 }
    @inline(__always) static func delim(_ c: UInt8) -> Bool {
        switch c { case 40, 41, 60, 62, 91, 93, 123, 125, 47, 37: return true; default: return false }
    }
    static func digit(_ c: UInt8) -> Bool { c >= 48 && c <= 57 }

    mutating func skip() {
        while i < b.count {
            if Lexer.white(b[i]) { i += 1 } else if b[i] == 37 { while i < b.count, b[i] != 10, b[i] != 13 { i += 1 } } else { return }
        }
    }
    mutating func value() throws -> Value? { if case .value(let v) = try read() { return v }; return nil }
    mutating func int() throws -> Int? { try value()?.int }
    mutating func word() throws -> String? { if case .word(let v) = try read() { return v }; return nil }

    /// The next value. Words that are not values (obj, endobj, stream…) come back as word.
    mutating func read(_ deep: Int = 0) throws -> Token {
        if deep > 400 { throw PdfFail("damaged", "nested too deep") }
        while true {
            skip(); if i >= b.count { return .end }
            let c = b[i]
            switch c {
            case 47: i += 1; return .value(.name(readName()))
            case 40: return .value(.str(readString()))
            case 91:
                i += 1; return .value(.arr(Arr(try list(deep, dict: false))))
            case 93: i += 1; return .closeArr
            case 60:
                if i + 1 < b.count, b[i + 1] == 60 {
                    i += 2; let l = try list(deep, dict: true), d = Dict(); var k = 0
                    while k < l.count { guard case .name(let n) = l[k] else { k += 1; continue }; d[n] = k + 1 < l.count ? l[k + 1] : .null; k += 2 }
                    return .value(.dict(d))
                }
                return .value(.str(readHex()))
            case 62: if i + 1 < b.count, b[i + 1] == 62 { i += 2; return .closeDict }; i += 1; continue
            case 41, 123, 125: i += 1; continue
            default: break
            }
            let s = i; while i < b.count, !Lexer.white(b[i]), !Lexer.delim(b[i]) { i += 1 }
            if Lexer.digit(c) || c == 43 || c == 45 || c == 46, let n = Lexer.number(b[s..<i]) { return .value(n) }
            let t = latin(b[s..<i])
            switch t { case "true": return .value(.bool(true)); case "false": return .value(.bool(false)); case "null": return .value(.null); default: return .word(t) }
        }
    }
    private mutating func list(_ deep: Int, dict: Bool) throws -> [Value] {
        var a: [Value] = []
        while true {
            switch try read(deep + 1) {
            case .end: return a
            case .closeArr: if !dict { return a }
            case .closeDict: if dict { return a }
            case .value(let v): a.append(v)
            case .word(let w):
                if w == "R" { if a.count >= 2, let n = a[a.count - 2].int, a[a.count - 1].int != nil { a.removeLast(2); a.append(.ref(Int(truncatingIfNeeded: Int32(truncatingIfNeeded: n)))) } }
                else if w == "endobj" || w == "obj" || w == "stream" { i -= w.utf8.count; return a }
            }
        }
    }
    static func number(_ s: ArraySlice<UInt8>) -> Value? {
        var i = s.startIndex, neg = false, dot = false, any = false, v = 0, f = 0.0, k = 1.0
        while i < s.endIndex, s[i] == 43 || s[i] == 45 { neg = s[i] == 45; i += 1; if i >= s.endIndex { return nil } }
        while i < s.endIndex {
            let c = s[i]
            if c == 46 { if dot { break }; dot = true; f = Double(v) }
            else if digit(c) { any = true; if dot { k /= 10; f += Double(c - 48) * k } else if v < Int.max / 20 { v = v * 10 + Int(c - 48) } }
            else if c == 45 { break } // "12-3", written by some old programs
            else { return nil }
            i += 1
        }
        if !any { return dot ? .int(0) : nil }
        return dot ? .real(neg ? -f : f) : .int(neg ? -v : v)
    }
    private mutating func readName() -> String {
        var o = Bytes()
        while i < b.count, !Lexer.white(b[i]), !Lexer.delim(b[i]) {
            var c = b[i]; i += 1
            if c == 35, i + 1 < b.count { let h = Lexer.hex(b[i]), l = Lexer.hex(b[i + 1]); if h >= 0, l >= 0 { c = UInt8(h * 16 + l); i += 2 } }
            o.append(c)
        }
        return latin(o)
    }
    static func hex(_ c: UInt8) -> Int { c >= 48 && c <= 57 ? Int(c) - 48 : c >= 97 && c <= 102 ? Int(c) - 87 : c >= 65 && c <= 70 ? Int(c) - 55 : -1 }
    private mutating func readHex() -> Str {
        i += 1; var o = Bytes(), h = -1
        while i < b.count, b[i] != 62 { let x = Lexer.hex(b[i]); i += 1; if x < 0 { continue }; if h < 0 { h = x } else { o.append(UInt8(h * 16 + x)); h = -1 } }
        i += 1; if h >= 0 { o.append(UInt8(h * 16)) }; return Str(o)
    }
    private mutating func readString() -> Str {
        i += 1; var d = 1, o = Bytes()
        while i < b.count {
            let c = b[i]; i += 1
            if c == 92 {
                if i >= b.count { break }
                let e = b[i]; i += 1
                if e >= 48 && e <= 55 { var v = Int(e) - 48, k = 0; while k < 2, i < b.count, b[i] >= 48, b[i] <= 55 { v = v * 8 + Int(b[i]) - 48; i += 1; k += 1 }; o.append(UInt8(truncatingIfNeeded: v)) }
                else if e == 13 { if i < b.count, b[i] == 10 { i += 1 } }
                else if e != 10 { switch e { case 110: o.append(10); case 114: o.append(13); case 116: o.append(9); case 98: o.append(8); case 102: o.append(12); default: o.append(e) } }
            }
            else if c == 40 { d += 1; o.append(c) }
            else if c == 41 { d -= 1; if d == 0 { break }; o.append(c) }
            else if c == 13 { if i < b.count, b[i] == 10 { i += 1 }; o.append(10) }
            else { o.append(c) }
        }
        return Str(o)
    }
}

/// Writes values the way a PDF wants them.
enum Put {
    static func num(_ x: Double) -> String {
        if !x.isFinite { return "0" }
        let n = (x * 1e5).rounded(.toNearestOrEven) / 1e5
        if !n.isFinite { return "0" }
        if n == n.rounded(.down), abs(n) < 1e15 { return String(Int(n)) }
        if abs(n) >= 1e13 { return String(format: "%.0f", n) }
        // five decimals at most, without the zeros at the end
        let v = Int((abs(n) * 1e5).rounded()), a = v / 100_000; var f = v % 100_000, w = 5; while w > 0, f % 10 == 0 { f /= 10; w -= 1 }
        let t = String(f); return (n < 0 ? "-" : "") + String(a) + (w == 0 ? "" : "." + String(repeating: "0", count: w - t.utf8.count) + t)
    }
    static func asc(_ o: inout Bytes, _ s: String) { o.append(contentsOf: s.utf8) }
    static func value(_ o: inout Bytes, _ v: Value, _ hide: ((Bytes) -> Bytes)? = nil) {
        switch v {
        case .null: asc(&o, "null")
        case .bool(let b): asc(&o, b ? "true" : "false")
        case .int(let n): asc(&o, String(n))
        case .real(let n): asc(&o, num(n))
        case .name(let n): name(&o, n)
        case .ref(let r): asc(&o, "\(r) 0 R")
        case .str(let s): text(&o, hide?(s.b) ?? s.b)
        case .arr(let a): o.append(91); for (i, x) in a.l.enumerated() { if i > 0 { o.append(32) }; value(&o, x, hide) }; o.append(93)
        case .dict(let d): dict(&o, d, hide)
        case .stream(let s): dict(&o, s.d, hide)
        }
    }
    static func dict(_ o: inout Bytes, _ d: Dict, _ hide: ((Bytes) -> Bytes)? = nil) {
        asc(&o, "<<")
        for (k, x) in d.pairs {
            switch x { case .null: continue; case .name, .str, .arr, .dict: name(&o, k); default: name(&o, k); o.append(32) }
            value(&o, x, hide)
        }
        asc(&o, ">>")
    }
    private static func name(_ o: inout Bytes, _ s: String) {
        o.append(47)
        for u in s.unicodeScalars { let c = UInt8(truncatingIfNeeded: u.value); if c <= 32 || c >= 127 || c == 35 || Lexer.delim(c) { asc(&o, "#" + PdfCore.hex([c]).uppercased()) } else { o.append(c) } }
    }
    private static func text(_ o: inout Bytes, _ b: Bytes) {
        if b.contains(where: { $0 < 32 || $0 > 126 }) { asc(&o, "<" + PdfCore.hex(b) + ">"); return }
        o.append(40); for c in b { if c == 40 || c == 41 || c == 92 { o.append(92) }; o.append(c) }; o.append(41)
    }
}
