using System.Globalization;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using VaultKit;

namespace PdfStudio;

/// <summary>What was added to a page, drawn in the same way on the screen and in the pictures.</summary>
public static class Paint
{
    public static readonly string[] Lines = ["rect", "oval", "line", "arrow", "pen"];
    static SolidColorBrush Brush(string c) { var b = new SolidColorBrush(Ui.Hex(c == "" ? "#000000" : c)); b.Freeze(); return b; }
    static FormattedText Row(string s, Item it, Brush b) => new(s, CultureInfo.InvariantCulture, FlowDirection.LeftToRight, new Typeface(WinSystem.Fonts.GetValueOrDefault(it.Font, WinSystem.Fonts["sans"]), FontStyles.Normal, it.Bold ? FontWeights.Bold : FontWeights.Normal, FontStretches.Normal), it.Size, b, 1);
    /// <summary>The box of a text, as large as its words.</summary>
    public static void Fit(Item it) { var l = it.Text.Replace("\r", "").Split('\n'); it.W = Math.Max(it.Size, l.Max(s => Row(s, it, Brushes.Black).WidthIncludingTrailingWhitespace)) + 1; it.H = it.Size * 1.2 * l.Length; }
    public static Geometry Shape(Item it)
    {
        var g = new StreamGeometry(); using (var c = g.Open()) { var l = Core.Shape(it); for (int i = 0; i < l.Count; i++) { var (k, p) = l[i]; if (k == 'M') c.BeginFigure(new Point(p[0], p[1]), false, it.T is "rect" or "oval"); else if (k == 'L') c.LineTo(new Point(p[0], p[1]), true, true); else if (k == 'C') c.BezierTo(new Point(p[0], p[1]), new Point(p[2], p[3]), new Point(p[4], p[5]), true, true); else if (k == 'Q') c.QuadraticBezierTo(new Point(p[0], p[1]), new Point(p[2], p[3]), true, true); } }
        g.Freeze(); return g;
    }
    static readonly Pen Dash = MakeDash(); static Pen MakeDash() { var p = new Pen(Brush("#1f5eff"), 1) { DashStyle = new DashStyle([5, 3], 0) }; p.Freeze(); return p; }
    static readonly Brush LinkFill = MakeFill(); static Brush MakeFill() { var b = new SolidColorBrush(Color.FromArgb(20, 31, 94, 255)); b.Freeze(); return b; }

    /// <summary>r: how much the page is turned as it is seen; back: the picture of the page, for the highlighter that lets the words through.</summary>
    public static void Items(DrawingContext d, IEnumerable<Item> items, IReadOnlyDictionary<string, Asset> pics, double w, double h, int r, BitmapSource? back)
    {
        var l = items as IReadOnlyCollection<Item> ?? [.. items]; double W = Core.Flat(r) ? h : w, H = Core.Flat(r) ? w : h; foreach (var it in l) if (it.T == "mark") Mark(d, it, w, h, r, W, H, back);
        foreach (var it in l)
        {
            if (it.T == "mark") continue; var (x, y) = Core.ToView(it.X, it.Y, r, w, h); d.PushTransform(new MatrixTransform(Turn(it.A + r, x, y))); bool dim = it.Op < 1; if (dim) d.PushOpacity(it.Op); var box = new Rect(-it.W / 2, -it.H / 2, Math.Max(0, it.W), Math.Max(0, it.H));
            if (it.T == "text") { var b = Brush(it.Color); int n = 0; foreach (var s in it.Text.Replace("\r", "").Split('\n')) { var t = Row(s, it, b); double tw = t.WidthIncludingTrailingWhitespace, tx = it.Align == "right" ? it.W / 2 - tw : it.Align == "center" ? -tw / 2 : -it.W / 2; d.DrawText(t, new Point(tx, -it.H / 2 + n++ * it.Size * 1.2 + it.Size * 0.95 - t.Baseline)); } }
            else if (it.T == "image") { if (pics.TryGetValue(it.Img, out var a)) d.DrawImage(a.Look, box); }
            else if (it.T == "link") d.DrawRoundedRectangle(LinkFill, Dash, box, 2, 2);
            else if (Lines.Contains(it.T)) { bool sharp = it.T is "rect" or "oval"; var cap = sharp ? PenLineCap.Flat : PenLineCap.Round; d.DrawGeometry(null, new Pen(Brush(it.Color), it.Line <= 0 ? 2 : it.Line) { LineJoin = it.T == "rect" ? PenLineJoin.Miter : PenLineJoin.Round, StartLineCap = cap, EndLineCap = cap }, Shape(it)); }
            else d.DrawRectangle(Brushes.Black, null, box);
            if (dim) d.Pop(); d.Pop();
        }
    }
    public static Matrix Turn(double a, double x, double y) { var m = new Matrix(); m.Rotate(a); m.Translate(x, y); return m; }
    /// <summary>The highlighter: the colour of the page multiplied by the one of the pen, so the words stay as dark as they are.</summary>
    static void Mark(DrawingContext d, Item it, double w, double h, int r, double W, double H, BitmapSource? back)
    {
        var (x, y) = Core.ToView(it.X, it.Y, r, w, h); double t = (it.A + r) * Math.PI / 180, c = Math.Abs(Math.Cos(t)), q = Math.Abs(Math.Sin(t)), bw = it.W * c + it.H * q, bh = it.W * q + it.H * c; var col = Ui.Hex(it.Color); double kx = back == null ? 0 : back.PixelWidth / W, ky = back == null ? 0 : back.PixelHeight / H;
        int x0 = (int)Math.Floor(Math.Max(0, (x - bw / 2) * kx)), y0 = (int)Math.Floor(Math.Max(0, (y - bh / 2) * ky)), x1 = back == null ? 0 : (int)Math.Ceiling(Math.Min(back.PixelWidth, (x + bw / 2) * kx)), y1 = back == null ? 0 : (int)Math.Ceiling(Math.Min(back.PixelHeight, (y + bh / 2) * ky));
        var clip = new RectangleGeometry(new Rect(-it.W / 2, -it.H / 2, it.W, it.H));
        if (back == null || x1 <= x0 || y1 <= y0) { var b = new SolidColorBrush(col) { Opacity = .45 }; b.Freeze(); d.PushTransform(new MatrixTransform(Turn(it.A + r, x, y))); d.DrawRectangle(b, null, clip.Rect); d.Pop(); return; }
        int pw = x1 - x0, ph = y1 - y0; var px = new byte[pw * ph * 4]; new CroppedBitmap(back.Format == PixelFormats.Bgr32 || back.Format == PixelFormats.Bgra32 ? back : new FormatConvertedBitmap(back, PixelFormats.Bgr32, null, 0), new Int32Rect(x0, y0, pw, ph)).CopyPixels(px, pw * 4, 0); for (int i = 0; i < px.Length; i += 4) { px[i] = (byte)(px[i] * col.B / 255); px[i + 1] = (byte)(px[i + 1] * col.G / 255); px[i + 2] = (byte)(px[i + 2] * col.R / 255); }
        var pic = BitmapSource.Create(pw, ph, 96, 96, PixelFormats.Bgr32, null, px, pw * 4); pic.Freeze(); var shape = clip.Clone(); shape.Transform = new MatrixTransform(Turn(it.A + r, x, y)); shape.Freeze(); d.PushClip(shape); d.DrawImage(pic, new Rect(x0 / kx, y0 / ky, pw / kx, ph / ky)); d.Pop();
    }

    public static byte[] Flat(BitmapSource? back, List<Item> items, IReadOnlyDictionary<string, Asset> pics, double pw, double ph, int w, int h, bool gray, double q)
    {
        var v = new DrawingVisual(); RenderOptions.SetBitmapScalingMode(v, BitmapScalingMode.HighQuality); using (var d = v.RenderOpen()) { d.DrawRectangle(Brushes.White, null, new Rect(0, 0, w, h)); if (back != null) d.DrawImage(back, new Rect(0, 0, w, h)); d.PushTransform(new ScaleTransform(w / pw, h / ph)); Items(d, items, pics, pw, ph, 0, back); }
        var r = new RenderTargetBitmap(w, h, 96, 96, PixelFormats.Pbgra32); r.Render(v); var p = WinSystem.Read(r); if (gray) { var b = p.Rgba; for (int i = 0; i < b.Length; i += 4) b[i] = b[i + 1] = b[i + 2] = (byte)Math.Round(0.3 * b[i] + 0.59 * b[i + 1] + 0.11 * b[i + 2]); } return Engine.Sys.Jpeg(p, q);
    }
}
