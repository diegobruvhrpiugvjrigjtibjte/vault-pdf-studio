import CommonCrypto
import CryptoKit
import Foundation

func randomBytes(_ n: Int) -> Bytes { var g = SystemRandomNumberGenerator(); return (0..<n).map { _ in UInt8.random(in: 0...255, using: &g) } }

/// Password protection of PDFs: reads every version (RC4, AES-128, AES-256), writes only AES-256 (revision 6).
public final class Crypt {
    private var key = Bytes(), old = false, stm = "RC4", str = "RC4" // old: key made again for each object
    private(set) var plainMeta = false
    private static let pad: Bytes = [0x28, 0xBF, 0x4E, 0x5E, 0x4E, 0x75, 0x8A, 0x41, 0x64, 0x00, 0x4E, 0x56, 0xFF, 0xFA, 0x01, 0x08, 0x2E, 0x2E, 0x00, 0xB6, 0xD0, 0x68, 0x3E, 0x80, 0x2F, 0x0C, 0xA9, 0xFE, 0x64, 0x53, 0x69, 0x7A]
    private init() {}

    private static func rc4(_ key: Bytes, _ d: Bytes) -> Bytes {
        var s = (0..<256).map { UInt8($0) }, j = 0
        for i in 0..<256 { j = (j + Int(s[i]) + Int(key[i % key.count])) & 255; s.swapAt(i, j) }
        var o = d, a = 0, b = 0
        for k in 0..<d.count { a = (a + 1) & 255; b = (b + Int(s[a])) & 255; s.swapAt(a, b); o[k] = d[k] ^ s[(Int(s[a]) + Int(s[b])) & 255] }
        return o
    }
    /// nil when the padding or the length are wrong.
    private static func aes(_ key: Bytes, _ iv: Bytes?, _ d: Bytes, enc: Bool, pad: Bool) -> Bytes? {
        var o = Bytes(repeating: 0, count: d.count + 16), n = 0; let room = o.count
        let opt = (pad ? kCCOptionPKCS7Padding : 0) | (iv == nil ? kCCOptionECBMode : 0)
        let r = CCCrypt(CCOperation(enc ? kCCEncrypt : kCCDecrypt), CCAlgorithm(kCCAlgorithmAES), CCOptions(opt), key, key.count, iv ?? Bytes(repeating: 0, count: 16), d, d.count, &o, room, &n)
        guard r == kCCSuccess else { return nil }; o.removeSubrange(n...); return o
    }
    private static func md5(_ b: Bytes) -> Bytes { Bytes(Insecure.MD5.hash(data: b)) }

    /// The key of the file, or an error with code "password" when the password is wrong.
    static func open(_ doc: Doc, _ e: Dict, _ id: Bytes, _ password: String) throws -> Crypt {
        if let f = doc.get(e, "Filter").name, f != "Standard" { throw PdfFail("password", "unknown protection") }
        let V = doc.int(e, "V"), R = doc.int(e, "R"); var bits = doc.int(e, "Length", 40); if bits < 40 { bits *= 8 }
        func B(_ k: String) -> Bytes { doc.get(e, k).str?.b ?? [] }
        let O = B("O"), U = B("U"), P = UInt32(truncatingIfNeeded: doc.int(e, "P")), meta = doc.get(e, "EncryptMetadata").bool != false
        let c = Crypt(); c.plainMeta = !meta
        if V >= 4 {
            func M(_ k: String) -> String {
                let n = doc.get(e, k).name ?? "Identity"; if n == "Identity" { return n }
                switch doc.get(doc.sub(doc.sub(e, "CF"), n), "CFM").name { case "AESV2", "AESV3": return "AES"; case "None": return "Identity"; default: return "RC4" }
            }
            c.stm = M("StmF"); c.str = M("StrF"); if V == 4 { bits = 128 }
        }
        if V == 1 { bits = 40 }
        if R >= 5 {
            let ue = B("UE"), oe = B("OE"), zero = Bytes(repeating: 0, count: 16); if U.count < 48 || O.count < 48 || ue.count < 32 || oe.count < 32 { throw PdfFail("damaged") }
            for pw in [utf8(password), utf8(password.precomposedStringWithCompatibilityMapping)] {
                if hash(R, pw, U[32..<40], []) == Bytes(U[0..<32]), let k = aes(hash(R, pw, U[40..<48], []), zero, Bytes(ue[0..<32]), enc: false, pad: false) { c.key = k; return c }
                if hash(R, pw, O[32..<40], U[0..<48]) == Bytes(O[0..<32]), let k = aes(hash(R, pw, O[40..<48], U[0..<48]), zero, Bytes(oe[0..<32]), enc: false, pad: false) { c.key = k; return c }
            }
            throw PdfFail("password")
        }
        c.old = true; if O.count < 32 || U.count < 32 { throw PdfFail("damaged") }; let n = min(16, max(5, bits / 8))
        func keyOf(_ pw: Bytes) -> Bytes {
            var x = pw + O[0..<32]; for s in [0, 8, 16, 24] { x.append(UInt8(truncatingIfNeeded: P >> UInt32(s))) }; x += id; if R >= 4 && !meta { x += [255, 255, 255, 255] }
            var k = md5(x); if R >= 3 { for _ in 0..<50 { k = md5(Bytes(k[0..<n])) } }; return Bytes(k[0..<n])
        }
        func good(_ k: Bytes) -> Bool {
            if R == 2 { return rc4(k, pad) == Bytes(U[0..<32]) }
            var x = rc4(k, md5(pad + id)); for i in 1...19 { x = rc4(k.map { $0 ^ UInt8(i) }, x) }; return x == Bytes(U[0..<16])
        }
        for raw in [latinBytes(password), Bytes(password.utf8)] {
            let pw = Bytes((raw + pad).prefix(32)); var k = keyOf(pw); if good(k) { c.key = k; return c }
            var h = md5(pw); if R >= 3 { for _ in 0..<50 { h = md5(h) } }; h = Bytes(h[0..<n]) // owner password: it hides the one of the user
            var u = Bytes(O[0..<32]); if R == 2 { u = rc4(h, u) } else { for i in stride(from: 19, through: 0, by: -1) { u = rc4(h.map { $0 ^ UInt8(i) }, u) } }
            k = keyOf(u); if good(k) { c.key = k; return c }
        }
        throw PdfFail("password")
    }
    private static func utf8(_ s: String) -> Bytes { Bytes(s.utf8.prefix(127)) }
    private static func hash(_ r: Int, _ pw: Bytes, _ salt: ArraySlice<UInt8>, _ u: ArraySlice<UInt8>) -> Bytes {
        var k = Bytes(SHA256.hash(data: pw + salt + u)); if r < 6 { return k }
        var i = 0
        while true {
            let one = pw + k + u; var all = Bytes(); all.reserveCapacity(one.count * 64); for _ in 0..<64 { all += one }
            let e = aes(Bytes(k[0..<16]), Bytes(k[16..<32]), all, enc: true, pad: false) ?? [0]; let m = e.prefix(16).reduce(0) { $0 + Int($1) } % 3
            k = m == 0 ? Bytes(SHA256.hash(data: e)) : m == 1 ? Bytes(SHA384.hash(data: e)) : Bytes(SHA512.hash(data: e))
            if i >= 63, Int(e[e.count - 1]) <= i - 31 { return Bytes(k[0..<32]) }; i += 1
        }
    }
    func decrypt(_ d: Bytes, _ num: Int, _ gen: Int, text: Bool) -> Bytes {
        let how = text ? str : stm; if how == "Identity" { return d }; var k = key
        if old { var x = key + [UInt8(num & 255), UInt8(num >> 8 & 255), UInt8(num >> 16 & 255), UInt8(gen & 255), UInt8(gen >> 8 & 255)]; if how == "AES" { x += Bytes("sAlT".utf8) }; k = Bytes(Crypt.md5(x)[0..<min(16, key.count + 5)]) }
        if how == "RC4" { return Crypt.rc4(k, d) }
        if d.count < 32 { return [] }; let len = d.count / 16 * 16, body = Bytes(d[16..<len]), iv = Bytes(d[0..<16])
        return Crypt.aes(k, iv, body, enc: false, pad: true) ?? Crypt.aes(k, iv, body, enc: false, pad: false) ?? []
    }
    func encrypt(_ d: Bytes) -> Bytes { let iv = randomBytes(16); return iv + (Crypt.aes(key, iv, d, enc: true, pad: true) ?? []) }

    /// A new AES-256 protection: the key and the dictionary that goes in the file.
    static func create(_ open: String, _ owner: String, print: Bool, copy: Bool, edit: Bool) -> (Crypt, Dict) {
        let key = randomBytes(32), us = randomBytes(16), os = randomBytes(16), up = utf8(open.precomposedStringWithCompatibilityMapping), op = utf8(owner.precomposedStringWithCompatibilityMapping), zero = Bytes(repeating: 0, count: 16)
        let U = hash(6, up, us[0..<8], []) + us, UE = aes(hash(6, up, us[8...], []), zero, key, enc: true, pad: false)!
        let O = hash(6, op, os[0..<8], U[...]) + os, OE = aes(hash(6, op, os[8...], U[...]), zero, key, enc: true, pad: false)!
        var p: Int32 = -4; if !print { p &= ~(4 | 2048) }; if !copy { p &= ~16 }; if !edit { p &= ~(8 | 32 | 256 | 1024) }; p |= 512 // reading aloud is always allowed
        let q = UInt32(bitPattern: p), perm: Bytes = [UInt8(q & 255), UInt8(q >> 8 & 255), UInt8(q >> 16 & 255), UInt8(q >> 24), 255, 255, 255, 255, 84, 97, 100, 98] + randomBytes(4)
        let cf = Dict(["CFM": .name("AESV3"), "AuthEvent": .name("DocOpen"), "Length": .int(32)])
        let d = Dict(["Filter": .name("Standard"), "V": .int(5), "R": .int(6), "Length": .int(256), "P": .int(Int(p)), "U": .str(Str(U)), "UE": .str(Str(UE)), "O": .str(Str(O)), "OE": .str(Str(OE)),
                      "Perms": .str(Str(aes(key, nil, perm, enc: true, pad: false)!)), "CF": .dict(Dict(["StdCF": .dict(cf)])), "StmF": .name("StdCF"), "StrF": .name("StdCF")])
        let c = Crypt(); c.key = key; c.stm = "AES"; c.str = "AES"; return (c, d)
    }
}
