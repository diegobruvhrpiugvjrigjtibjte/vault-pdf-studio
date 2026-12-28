namespace PdfStudio;

/// <summary>A picture in memory: red, green, blue, opacity.</summary>
public sealed record Pixels(int W, int H, byte[] Rgba)
{
    /// <summary>Smaller, with every point of the original counted.</summary>
    public Pixels Scale(int w, int h)
    {
        if (w == W && h == H) return this; w = Math.Max(1, w); h = Math.Max(1, h); var s = Rgba; var mid = new float[w * H * 4]; double kx = (double)W / w, ky = (double)H / h;
        static (int a, int z, float[] k)[] Plan(int from, int to, double k) { var o = new (int, int, float[])[to]; double r = Math.Max(1, k); for (int i = 0; i < to; i++) { double c = (i + 0.5) * k; int a = Math.Max(0, (int)Math.Floor(c - r)), z = Math.Min(from - 1, (int)Math.Ceiling(c + r)); var f = new float[z - a + 1]; double t = 0; for (int j = a; j <= z; j++) { double v = Math.Max(0, 1 - Math.Abs(j + 0.5 - c) / r); f[j - a] = (float)v; t += v; } if (t == 0) { f[Math.Min(f.Length - 1, Math.Max(0, (int)c - a))] = 1; t = 1; } for (int j = 0; j < f.Length; j++) f[j] = (float)(f[j] / t); o[i] = (a, z, f); } return o; }
        var px = Plan(W, w, kx); var py = Plan(H, h, ky); var o = new byte[w * h * 4];
        Parallel.For(0, H, y => { for (int x = 0; x < w; x++) { var (a, z, k) = px[x]; float r = 0, g = 0, b = 0, q = 0; for (int j = a; j <= z; j++) { int p = (y * W + j) * 4; float f = k[j - a], al = s[p + 3] * f; r += s[p] * al; g += s[p + 1] * al; b += s[p + 2] * al; q += al; } int d = (y * w + x) * 4; mid[d] = r; mid[d + 1] = g; mid[d + 2] = b; mid[d + 3] = q; } });
        Parallel.For(0, h, y => { var (a, z, k) = py[y]; for (int x = 0; x < w; x++) { float r = 0, g = 0, b = 0, q = 0; for (int j = a; j <= z; j++) { int p = (j * w + x) * 4; float f = k[j - a]; r += mid[p] * f; g += mid[p + 1] * f; b += mid[p + 2] * f; q += mid[p + 3] * f; } int d = (y * w + x) * 4; if (q > 0) { o[d] = (byte)Math.Clamp(r / q + 0.5f, 0, 255); o[d + 1] = (byte)Math.Clamp(g / q + 0.5f, 0, 255); o[d + 2] = (byte)Math.Clamp(b / q + 0.5f, 0, 255); } o[d + 3] = (byte)Math.Clamp(q + 0.5f, 0, 255); } });
        return new Pixels(w, h, o);
    }
}
/// <summary>What the operating system does for the engine: pictures and letters that the standard fonts do not have.</summary>
public interface ISystem
{
    /// <summary>A picture file, already turned the right way; null when it cannot be read.</summary>
    Pixels? Decode(ReadOnlyMemory<byte> file, bool turn = true);
    byte[] Jpeg(Pixels p, double quality);
    byte[] Png(Pixels p);
    /// <summary>The text of an item drawn k times bigger.</summary>
    Pixels Text(Item it, double k);
}
