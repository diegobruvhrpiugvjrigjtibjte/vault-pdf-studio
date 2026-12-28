package com.vaultsemplice.pdfstudio.core;

import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** The compressions used inside a PDF. */
public final class Filters {
    private Filters() { }
    private static final long MOST = 1L << 29; // a tiny file must not be able to fill the memory

    public static byte[] inflate(byte[] b) { return inflate(b, 0, b.length); }
    public static byte[] inflate(byte[] b, int from, int len) {
        int skip = len >= 2 && (b[from] & 15) == 8 && (((b[from] & 255) << 8) | (b[from + 1] & 255)) % 31 == 0 ? 2 : 0; var o = new Bytes.Out(Math.max(1024, Math.min(len * 3, 1 << 24)));
        for (int turn = 0; turn < 2; turn++) {
            o.reset(); var z = new Inflater(true);
            try {
                z.setInput(b, from + skip, len - skip); var k = new byte[65536];
                while (!z.finished()) { int n = z.inflate(k); if (n == 0 && (z.needsInput() || z.needsDictionary())) break; o.write(k, 0, n); if (o.size() > MOST) throw new PdfFail("memory"); }
                break;
            } catch (DataFormatException e) { if (o.size() > 0 || skip == 2) break; skip = Math.min(2, len); } // what could be read is kept
            finally { z.end(); }
        }
        return o.toByteArray();
    }
    public static byte[] deflate(byte[] b) { return deflate(b, false); }
    public static byte[] deflate(byte[] b, boolean best) { return deflate(b, 0, b.length, best); }
    public static byte[] deflate(byte[] b, int at, int len, boolean best) {
        var z = new Deflater(best ? 9 : 6); try { z.setInput(b, at, len); z.finish(); var o = new Bytes.Out(Math.max(256, len / 2)); var k = new byte[65536]; while (!z.finished()) o.write(k, 0, z.deflate(k)); return o.toByteArray(); } finally { z.end(); }
    }
    public static byte[] lzw(byte[] b, int early) {
        var o = new Bytes.Out(b.length * 3 + 16); var pre = new int[4097]; var last = new byte[4097]; var len = new int[4097]; var tmp = new byte[4100];
        for (int i = 0; i < 256; i++) { last[i] = (byte) i; len[i] = 1; pre[i] = -1; }
        int next = 258, bits = 9, old = -1, acc = 0, n = 0;
        for (byte x : b) {
            acc = (acc << 8) | (x & 255); n += 8;
            if (n < bits) continue;
            int c = (acc >> (n - bits)) & ((1 << bits) - 1); n -= bits; acc &= (1 << n) - 1;
            if (c == 256) { next = 258; bits = 9; old = -1; continue; }
            if (c == 257) break;
            if (old < 0) { if (c > 255) break; o.write(c); old = c; continue; }
            if (c > next) break; int from = c < next ? c : old, l = len[from], q = from;
            for (int i = l - 1; i >= 0; i--) { tmp[i] = last[q]; q = pre[q]; }
            o.write(tmp, 0, l); byte first = tmp[0]; if (c == next) o.write(first);
            if (next < 4096) { pre[next] = old; last[next] = first; len[next] = len[old] + 1; next++; }
            old = c; int lim = next + early; bits = lim >= 2048 ? 12 : lim >= 1024 ? 11 : lim >= 512 ? 10 : 9;
            if (o.size() > MOST) throw new PdfFail("memory");
        }
        return o.toByteArray();
    }
    public static byte[] a85(byte[] b) {
        var o = new Bytes.Out(b.length); int v = 0, n = 0;
        for (byte c : b) {
            if (c == '~') break;
            if (Lexer.white(c)) continue;
            if (c == 'z' && n == 0) { o.put(new byte[4]); continue; }
            if (c < '!' || c > 'u') continue;
            v = v * 85 + (c - 33);
            if (++n == 5) { o.u4(v); v = 0; n = 0; }
        }
        if (n > 1) { for (int i = n; i < 5; i++) v = v * 85 + 84; for (int i = 0; i < n - 1; i++) o.write(v >>> (24 - 8 * i)); }
        return o.toByteArray();
    }
    public static byte[] ahex(byte[] b) {
        var o = new Bytes.Out(b.length / 2 + 1); int h = -1;
        for (byte c : b) { if (c == '>') break; int x = Lexer.hex(c); if (x < 0) continue; if (h < 0) h = x; else { o.write(h * 16 + x); h = -1; } }
        if (h >= 0) o.write(h * 16); return o.toByteArray();
    }
    public static byte[] runLength(byte[] b) {
        var o = new Bytes.Out(b.length * 2);
        for (int i = 0; i < b.length; ) { int n = b[i++] & 255; if (n == 128) break; if (n < 128) { for (int k = 0; k <= n && i < b.length; k++) o.write(b[i++]); } else if (i < b.length) { for (int k = 0; k < 257 - n; k++) o.write(b[i]); i++; } }
        return o.toByteArray();
    }
    public static byte[] unpredict(byte[] b, int pred, int colors, int bpc, int cols) {
        if (pred < 2) return b;
        if (colors < 1 || colors > 64 || bpc < 1 || bpc > 32 || cols < 1 || cols > 1 << 26) return b;
        int px = Math.max(1, colors * bpc / 8), line = (int) (((long) colors * bpc * cols + 7) / 8);
        if (pred == 2) {
            if (bpc == 8) for (int y = 0; y + line <= b.length; y += line) for (int i = px; i < line; i++) b[y + i] += b[y + i - px];
            return b;
        }
        int rows = (int) (((long) b.length + line) / (line + 1)); var o = new byte[Math.multiplyExact(rows, line)];
        for (int y = 0; y < rows; y++) {
            int s = y * (line + 1), t = b[s++], at = y * line, n = Math.min(line, b.length - s);
            for (int i = 0; i < n; i++) {
                int l = i >= px ? o[at + i - px] & 255 : 0, u = y > 0 ? o[at + i - line] & 255 : 0, p = 0;
                switch (t) {
                    case 1 -> p = l;
                    case 2 -> p = u;
                    case 3 -> p = (l + u) >> 1;
                    case 4 -> { int q = i >= px && y > 0 ? o[at + i - line - px] & 255 : 0, e = l + u - q, pa = Math.abs(e - l), pb = Math.abs(e - u), pc = Math.abs(e - q); p = pa <= pb && pa <= pc ? l : pb <= pc ? u : q; }
                    default -> { }
                }
                o[at + i] = (byte) (b[s + i] + p);
            }
        }
        return o;
    }
}
