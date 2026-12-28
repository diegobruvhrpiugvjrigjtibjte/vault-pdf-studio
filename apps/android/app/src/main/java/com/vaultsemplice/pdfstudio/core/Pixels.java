package com.vaultsemplice.pdfstudio.core;

import java.util.stream.IntStream;

/** A picture in memory: red, green, blue, opacity. */
public record Pixels(int w, int h, byte[] rgba) {
    /** Smaller, with every point of the original counted. */
    public Pixels scale(int w2, int h2) {
        if (w2 == w && h2 == h) return this; int nw = Math.max(1, w2), nh = Math.max(1, h2); var s = rgba; var mid = new float[nw * h * 4]; var o = new byte[nw * nh * 4]; var px = plan(w, nw); var py = plan(h, nh);
        IntStream.range(0, h).parallel().forEach(y -> { for (int x = 0; x < nw; x++) { var k = px[x].k; int a = px[x].a; float r = 0, g = 0, b = 0, q = 0; for (int j = 0; j < k.length; j++) { int p = (y * w + a + j) * 4; float al = (s[p + 3] & 255) * k[j]; r += (s[p] & 255) * al; g += (s[p + 1] & 255) * al; b += (s[p + 2] & 255) * al; q += al; } int d = (y * nw + x) * 4; mid[d] = r; mid[d + 1] = g; mid[d + 2] = b; mid[d + 3] = q; } });
        IntStream.range(0, nh).parallel().forEach(y -> { var k = py[y].k; int a = py[y].a; for (int x = 0; x < nw; x++) { float r = 0, g = 0, b = 0, q = 0; for (int j = 0; j < k.length; j++) { int p = ((a + j) * nw + x) * 4; float f = k[j]; r += mid[p] * f; g += mid[p + 1] * f; b += mid[p + 2] * f; q += mid[p + 3] * f; } int d = (y * nw + x) * 4; if (q > 0) { o[d] = by(r / q); o[d + 1] = by(g / q); o[d + 2] = by(b / q); } o[d + 3] = by(q); } });
        return new Pixels(nw, nh, o);
    }
    private static byte by(float v) { return (byte) Math.min(255, Math.max(0, v + 0.5f)); }
    private record Row(int a, float[] k) { }
    private static Row[] plan(int from, int to) {
        double k = (double) from / to, r = Math.max(1, k); var o = new Row[to];
        for (int i = 0; i < to; i++) { double c = (i + 0.5) * k, t = 0; int a = Math.max(0, (int) Math.floor(c - r)), z = Math.min(from - 1, (int) Math.ceil(c + r)); var f = new float[z - a + 1]; for (int j = a; j <= z; j++) { double v = Math.max(0, 1 - Math.abs(j + 0.5 - c) / r); f[j - a] = (float) v; t += v; } if (t == 0) { f[Math.min(f.length - 1, Math.max(0, (int) c - a))] = 1; t = 1; } for (int j = 0; j < f.length; j++) f[j] /= (float) t; o[i] = new Row(a, f); } return o;
    }
}
