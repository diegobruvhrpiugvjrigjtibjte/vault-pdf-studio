using System.IO.Compression;

namespace PdfStudio;

/// <summary>The compressions used inside a PDF.</summary>
public static class Filters
{
    const long Most = 1L << 30; // a tiny file must not be able to fill the memory

    public static byte[] Inflate(ReadOnlyMemory<byte> m)
    {
        var b = m.Span; int at = b.Length >= 2 && (b[0] & 15) == 8 && ((b[0] << 8) | b[1]) % 31 == 0 ? 2 : 0;
        var o = new MemoryStream();
        for (int turn = 0; turn < 2; turn++)
        {
            o.SetLength(0);
            try
            {
                using var z = new DeflateStream(new MemoryStream(m[at..].ToArray()), CompressionMode.Decompress); var k = new byte[81920];
                for (int n; (n = z.Read(k)) > 0;) { o.Write(k, 0, n); if (o.Length > Most) throw new PdfFail("memory"); }
                break;
            }
            catch (InvalidDataException) { if (o.Length > 0 || at == 2) break; at = Math.Min(2, b.Length); } // what could be read is kept
        }
        return o.ToArray();
    }
    public static byte[] Deflate(ReadOnlySpan<byte> b, bool best = false)
    {
        var o = new MemoryStream();
        using (var z = new ZLibStream(o, best ? CompressionLevel.SmallestSize : CompressionLevel.Optimal, true)) z.Write(b);
        return o.ToArray();
    }
    public static byte[] Lzw(ReadOnlySpan<byte> b, int early)
    {
        var o = new List<byte>(b.Length * 3); var pre = new int[4097]; var last = new byte[4097]; var len = new int[4097];
        for (int i = 0; i < 256; i++) { last[i] = (byte)i; len[i] = 1; pre[i] = -1; }
        int next = 258, bits = 9, old = -1, acc = 0, n = 0;
        foreach (var x in b)
        {
            acc = (acc << 8) | x; n += 8;
            if (n < bits) continue;
            int c = (acc >> (n - bits)) & ((1 << bits) - 1); n -= bits; acc &= (1 << n) - 1;
            if (c == 256) { next = 258; bits = 9; old = -1; continue; }
            if (c == 257) break;
            if (old < 0) { if (c > 255) break; o.Add((byte)c); old = c; continue; }
            int from = c < next ? c : old, l = len[from], at = o.Count; if (c > next) break;
            for (int i = 0; i < l; i++) o.Add(0);
            int q = from; for (int i = l - 1; i >= 0; i--) { o[at + i] = last[q]; q = pre[q]; }
            byte first = o[at]; if (c == next) o.Add(first);
            if (next < 4096) { pre[next] = old; last[next] = first; len[next] = len[old] + 1; next++; }
            old = c; int lim = next + early; bits = lim >= 2048 ? 12 : lim >= 1024 ? 11 : lim >= 512 ? 10 : 9;
            if (o.Count > Most) throw new PdfFail("memory");
        }
        return [.. o];
    }
    public static byte[] A85(ReadOnlySpan<byte> b)
    {
        var o = new List<byte>(); uint v = 0; int n = 0;
        foreach (var c in b)
        {
            if (c == '~') break;
            if (Lexer.White(c)) continue;
            if (c == 'z' && n == 0) { o.AddRange(new byte[4]); continue; }
            if (c < '!' || c > 'u') continue;
            v = unchecked(v * 85 + (uint)(c - 33));
            if (++n == 5) { o.Add((byte)(v >> 24)); o.Add((byte)(v >> 16)); o.Add((byte)(v >> 8)); o.Add((byte)v); v = 0; n = 0; }
        }
        if (n > 1) { for (int i = n; i < 5; i++) v = unchecked(v * 85 + 84); for (int i = 0; i < n - 1; i++) o.Add((byte)(v >> (24 - 8 * i))); }
        return [.. o];
    }
    public static byte[] AHex(ReadOnlySpan<byte> b)
    {
        var o = new List<byte>(); int h = -1;
        foreach (var c in b) { if (c == '>') break; int x = Lexer.Hex(c); if (x < 0) continue; if (h < 0) h = x; else { o.Add((byte)(h * 16 + x)); h = -1; } }
        if (h >= 0) o.Add((byte)(h * 16)); return [.. o];
    }
    public static byte[] RunLength(ReadOnlySpan<byte> b)
    {
        var o = new List<byte>();
        for (int i = 0; i < b.Length;) { int n = b[i++]; if (n == 128) break; if (n < 128) { for (int k = 0; k <= n && i < b.Length; k++) o.Add(b[i++]); } else if (i < b.Length) { for (int k = 0; k < 257 - n; k++) o.Add(b[i]); i++; } }
        return [.. o];
    }
    public static byte[] Unpredict(byte[] b, int pred, int colors, int bpc, int cols)
    {
        if (pred < 2) return b;
        if (colors is < 1 or > 64 || bpc is < 1 or > 32 || cols is < 1 or > 1 << 26) return b;
        int px = Math.Max(1, colors * bpc / 8), line = (int)(((long)colors * bpc * cols + 7) / 8);
        if (pred == 2)
        {
            if (bpc == 8) for (int y = 0; y + line <= b.Length; y += line) for (int i = px; i < line; i++) b[y + i] += b[y + i - px];
            return b;
        }
        int rows = (b.Length + line) / (line + 1); var o = new byte[(long)rows * line];
        for (int y = 0; y < rows; y++)
        {
            int s = y * (line + 1), t = b[s++], at = y * line, n = Math.Min(line, b.Length - s);
            for (int i = 0; i < n; i++)
            {
                int A = i >= px ? o[at + i - px] : 0, B = y > 0 ? o[at + i - line] : 0, Q = i >= px && y > 0 ? o[at + i - line - px] : 0, p = 0;
                switch (t) { case 1: p = A; break; case 2: p = B; break; case 3: p = (A + B) >> 1; break; case 4: int e = A + B - Q, pa = Math.Abs(e - A), pb = Math.Abs(e - B), pc = Math.Abs(e - Q); p = pa <= pb && pa <= pc ? A : pb <= pc ? B : Q; break; }
                o[at + i] = (byte)(b[s + i] + p);
            }
        }
        return o;
    }
}
