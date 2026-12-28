import CZlib
import Foundation

/// The compressions used inside a PDF.
enum Filters {
    static let most = 1 << 30 // a tiny file must not be able to fill the memory

    static func inflate(_ b: Bytes) throws -> Bytes {
        let head = b.count >= 2 && b[0] & 15 == 8 && (Int(b[0]) << 8 | Int(b[1])) % 31 == 0
        var at = head ? 2 : 0
        while true {
            let (o, ok) = try raw(b, at)
            if ok || !o.isEmpty || at == 2 { return o } // what could be read is kept
            at = min(2, b.count); if at < 2 { return o }
        }
    }
    private static func raw(_ b: Bytes, _ at: Int) throws -> (Bytes, Bool) {
        var z = z_stream(), o = Bytes(); if b.count <= at { return (o, true) }
        guard inflateInit2_(&z, -15, ZLIB_VERSION, Int32(MemoryLayout<z_stream>.size)) == Z_OK else { return (o, false) }
        defer { inflateEnd(&z) }
        o.reserveCapacity(min(most, b.count * 4)); var k = Bytes(repeating: 0, count: 1 << 17), code = Z_OK
        try b.withUnsafeBufferPointer { p in
            z.next_in = UnsafeMutablePointer(mutating: p.baseAddress! + at); z.avail_in = UInt32(b.count - at)
            repeat {
                let size = k.count
                k.withUnsafeMutableBufferPointer { q in z.next_out = q.baseAddress!; z.avail_out = UInt32(size); code = CZlib.inflate(&z, Z_NO_FLUSH) }
                let n = size - Int(z.avail_out); o.append(contentsOf: k[0..<n]); if o.count > most { throw PdfFail("memory") }
                if n == 0 && code != Z_STREAM_END { break }
            } while code == Z_OK
        }
        return (o, code == Z_STREAM_END || code == Z_OK || code == Z_BUF_ERROR)
    }
    static func deflate(_ b: Bytes, best: Bool = false) -> Bytes {
        var n = compressBound(UInt(b.count)); var o = Bytes(repeating: 0, count: Int(n))
        _ = compress2(&o, &n, b, UInt(b.count), best ? 9 : 6); o.removeSubrange(Int(n)...); return o
    }
    static func lzw(_ b: Bytes, _ early: Int) throws -> Bytes {
        var o = Bytes(); o.reserveCapacity(b.count * 3); var pre = [Int](repeating: -1, count: 4097), last = Bytes(repeating: 0, count: 4097), len = [Int](repeating: 0, count: 4097)
        for i in 0..<256 { last[i] = UInt8(i); len[i] = 1 }
        var next = 258, bits = 9, old = -1, acc = 0, n = 0
        for x in b {
            acc = acc << 8 | Int(x); n += 8; if n < bits { continue }
            let c = (acc >> (n - bits)) & ((1 << bits) - 1); n -= bits; acc &= (1 << n) - 1
            if c == 256 { next = 258; bits = 9; old = -1; continue }
            if c == 257 { break }
            if old < 0 { if c > 255 { break }; o.append(UInt8(c)); old = c; continue }
            if c > next { break }
            let l = len[c < next ? c : old], at = o.count; var q = c < next ? c : old
            o.append(contentsOf: repeatElement(0, count: l)); var i = l - 1; while i >= 0, q >= 0 { o[at + i] = last[q]; q = pre[q]; i -= 1 }
            guard l > 0 else { break }
            let first = o[at]; if c == next { o.append(first) }
            if next < 4096 { pre[next] = old; last[next] = first; len[next] = len[old] + 1; next += 1 }
            old = c; let lim = next + early; bits = lim >= 2048 ? 12 : lim >= 1024 ? 11 : lim >= 512 ? 10 : 9
            if o.count > most { throw PdfFail("memory") }
        }
        return o
    }
    static func a85(_ b: Bytes) -> Bytes {
        var o = Bytes(), v: UInt32 = 0, n = 0
        for c in b {
            if c == 126 { break }; if Lexer.white(c) { continue }
            if c == 122, n == 0 { o.append(contentsOf: [0, 0, 0, 0]); continue }; if c < 33 || c > 117 { continue }
            v = v &* 85 &+ UInt32(c - 33); n += 1
            if n == 5 { for k in 0..<4 { o.append(UInt8(truncatingIfNeeded: v >> UInt32(24 - 8 * k))) }; v = 0; n = 0 }
        }
        if n > 1 { for _ in n..<5 { v = v &* 85 &+ 84 }; for k in 0..<(n - 1) { o.append(UInt8(truncatingIfNeeded: v >> UInt32(24 - 8 * k))) } }
        return o
    }
    static func ahex(_ b: Bytes) -> Bytes {
        var o = Bytes(), h = -1
        for c in b { if c == 62 { break }; let x = Lexer.hex(c); if x < 0 { continue }; if h < 0 { h = x } else { o.append(UInt8(h * 16 + x)); h = -1 } }
        if h >= 0 { o.append(UInt8(h * 16)) }; return o
    }
    static func runLength(_ b: Bytes) -> Bytes {
        var o = Bytes(), i = 0
        while i < b.count {
            let n = Int(b[i]); i += 1; if n == 128 { break }
            if n < 128 { let z = min(b.count, i + n + 1); o.append(contentsOf: b[i..<z]); i = z } else if i < b.count { o.append(contentsOf: repeatElement(b[i], count: 257 - n)); i += 1 }
        }
        return o
    }
    static func unpredict(_ src: Bytes, _ pred: Int, _ colors: Int, _ bpc: Int, _ cols: Int) -> Bytes {
        if pred < 2 { return src }
        if !(1...64).contains(colors) || !(1...32).contains(bpc) || !(1...(1 << 26)).contains(cols) { return src }
        let px = max(1, colors * bpc / 8), line = (colors * bpc * cols + 7) / 8
        if pred == 2 {
            var b = src; if bpc == 8 { var y = 0; while y + line <= b.count { var i = px; while i < line { b[y + i] = b[y + i] &+ b[y + i - px]; i += 1 }; y += line } }
            return b
        }
        let rows = (src.count + line) / (line + 1); var o = Bytes(repeating: 0, count: rows * line)
        src.withUnsafeBufferPointer { b in o.withUnsafeMutableBufferPointer { o in
            for y in 0..<rows {
                var s = y * (line + 1); let t = b[s]; s += 1; let at = y * line, n = min(line, b.count - s); if n <= 0 { break }
                for i in 0..<n {
                    let A = i >= px ? Int(o[at + i - px]) : 0, B = y > 0 ? Int(o[at + i - line]) : 0, Q = i >= px && y > 0 ? Int(o[at + i - line - px]) : 0; var p = 0
                    switch t { case 1: p = A; case 2: p = B; case 3: p = (A + B) >> 1; case 4: let e = A + B - Q, pa = abs(e - A), pb = abs(e - B), pc = abs(e - Q); p = pa <= pb && pa <= pc ? A : pb <= pc ? B : Q; default: break }
                    o[at + i] = b[s + i] &+ UInt8(p)
                }
            }
        } }
        return o
    }
}
