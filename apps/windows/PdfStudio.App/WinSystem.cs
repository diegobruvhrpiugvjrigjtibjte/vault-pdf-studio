using System.Globalization;
using System.IO;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace PdfStudio;

/// <summary>Pictures and letters, with what Windows already has.</summary>
public sealed class WinSystem : ISystem
{
    public static readonly Dictionary<string, FontFamily> Fonts = new() { ["sans"] = new("Arial, Segoe UI Symbol, Segoe UI Emoji"), ["serif"] = new("Times New Roman, Segoe UI Symbol"), ["mono"] = new("Courier New, Segoe UI Symbol") };
    public Pixels? Decode(ReadOnlyMemory<byte> file, bool turn = true)
    {
        BitmapSource f; try { var d = BitmapDecoder.Create(new MemoryStream(file.ToArray()), BitmapCreateOptions.PreservePixelFormat | BitmapCreateOptions.IgnoreColorProfile, BitmapCacheOption.OnLoad); f = d.Frames[0]; } catch (Exception e) when (e is NotSupportedException or IOException or ArgumentException or COMException or OverflowException or InvalidOperationException) { return null; }
        if (turn) { var m = Core.Exif(file.Span).Orientation switch { 2 => (0, true), 3 => (180, false), 4 => (180, true), 5 => (270, true), 6 => (90, false), 7 => (90, true), 8 => (270, false), _ => (0, false) }; if (m != (0, false)) { var g = new TransformGroup(); if (m.Item2) g.Children.Add(new ScaleTransform(-1, 1)); if (m.Item1 != 0) g.Children.Add(new RotateTransform(m.Item1)); f = new TransformedBitmap(f, g); } }
        return Read(f);
    }
    public static Pixels Read(BitmapSource f)
    {
        if (f.Format != PixelFormats.Bgra32) f = new FormatConvertedBitmap(f, PixelFormats.Bgra32, null, 0); int w = f.PixelWidth, h = f.PixelHeight; var b = new byte[w * h * 4]; f.CopyPixels(b, w * 4, 0); Swap(b); return new Pixels(w, h, b);
    }
    static void Swap(byte[] b) { for (int i = 0; i < b.Length; i += 4) (b[i], b[i + 2]) = (b[i + 2], b[i]); }
    public static BitmapSource Show(Pixels p) { var b = (byte[])p.Rgba.Clone(); Swap(b); var s = BitmapSource.Create(p.W, p.H, 96, 96, PixelFormats.Bgra32, null, b, p.W * 4); s.Freeze(); return s; }
    static byte[] Save(BitmapEncoder e, BitmapSource s) { e.Frames.Add(BitmapFrame.Create(s)); var m = new MemoryStream(); e.Save(m); return m.ToArray(); }
    public byte[] Jpeg(Pixels p, double q)
    {
        var b = new byte[p.W * p.H * 3]; for (int i = 0, j = 0; i < p.Rgba.Length; i += 4, j += 3) { int a = p.Rgba[i + 3]; b[j] = (byte)((p.Rgba[i + 2] * a + 255 * (255 - a)) / 255); b[j + 1] = (byte)((p.Rgba[i + 1] * a + 255 * (255 - a)) / 255); b[j + 2] = (byte)((p.Rgba[i] * a + 255 * (255 - a)) / 255); }
        return Core.CleanJpeg(Save(new JpegBitmapEncoder { QualityLevel = (int)Math.Clamp(Math.Round(q * 100), 1, 100) }, BitmapSource.Create(p.W, p.H, 96, 96, PixelFormats.Bgr24, null, b, p.W * 3))).ToArray();
    }
    public byte[] Png(Pixels p) => Save(new PngBitmapEncoder(), Show(p));
    public Pixels Text(Item it, double k)
    {
        int w = Math.Max(1, (int)Math.Ceiling(it.W * k)), h = Math.Max(1, (int)Math.Ceiling(it.H * k)); var v = new DrawingVisual(); var brush = new SolidColorBrush((Color)ColorConverter.ConvertFromString(it.Color == "" ? "#000000" : it.Color)); var face = new Typeface(Fonts.GetValueOrDefault(it.Font, Fonts["sans"]), FontStyles.Normal, it.Bold ? FontWeights.Bold : FontWeights.Normal, FontStretches.Normal);
        using (var c = v.RenderOpen())
        {
            c.PushTransform(new ScaleTransform(k, k)); int i = 0; foreach (var row in it.Text.Replace("\r", "").Split('\n')) { var t = new FormattedText(row, CultureInfo.InvariantCulture, FlowDirection.LeftToRight, face, it.Size, brush, 1); double x = it.Align == "right" ? it.W - t.WidthIncludingTrailingWhitespace : it.Align == "center" ? (it.W - t.WidthIncludingTrailingWhitespace) / 2 : 0; c.DrawText(t, new Point(x, i++ * it.Size * 1.2 + it.Size * 0.95 - t.Baseline)); }
        }
        var r = new RenderTargetBitmap(w, h, 96, 96, PixelFormats.Pbgra32); r.Render(v); return Read(r);
    }
}
