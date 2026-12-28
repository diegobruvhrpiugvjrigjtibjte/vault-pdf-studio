using System.Globalization;
using System.Numerics;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;

namespace PdfStudio;

/// <summary>Something added to a page. x, y: its centre, from the top left corner of the page before it is turned.</summary>
public sealed class Item
{
    public string Id = Core.Uid(), T = "text", Text = "", Color = "#000000", Font = "sans", Align = "left", Img = "", Url = "";
    public double X, Y, W, H, A, Size = 12, Op = 1, Line = 2;
    public bool Bold;
    public List<(double x, double y)>? Pts;
    public Item Copy(bool fresh = false) { var n = (Item)MemberwiseClone(); if (Pts != null) n.Pts = [.. Pts]; if (fresh) n.Id = Core.Uid(); return n; }
}
public sealed record NumMark { public bool On; public string Style = "plain", Pos = "bc", Color = "#333333"; public double Size = 10; public int From = 1, Start = 1; }
public sealed record HeadMark { public bool On; public string Text = "", Pos = "tl", Color = "#333333"; public double Size = 9; }
public sealed record WaterMark { public bool On; public string Text = "", Color = "#1f5eff"; public double Op = 0.18; public bool Tile = true; }
public sealed record Marks { public NumMark Num = new(); public HeadMark Head = new(); public WaterMark Water = new(); public Marks Copy() => new() { Num = Num with { }, Head = Head with { }, Water = Water with { } }; }

/// <summary>Small pieces shared by the engine and by the interface.</summary>
public static partial class Core
{
    public const int MaxPages = 3000, MaxItems = 300, MaxText = 4000;
    public const long MaxBytes = 300_000_000;
    public static string Uid() => Convert.ToHexStringLower(RandomNumberGenerator.GetBytes(8));

    /// <summary>"1-3, 5, 8-" becomes groups of pages counted from 0; null when something is wrong.</summary>
    public static List<List<int>>? Ranges(string text, int n)
    {
        var o = new List<List<int>>();
        foreach (var raw in Regex.Split(text, "[,;\n]+"))
        {
            var s = Regex.Replace(raw, @"\s+", ""); if (s == "") continue;
            var m = Regex.Match(s, @"^(\d{0,9})(?:([-–])(\d{0,9}))?$"); if (!m.Success || (m.Groups[1].Value == "" && m.Groups[3].Value == "")) return null;
            int a = m.Groups[1].Value != "" ? int.Parse(m.Groups[1].Value) : 1, b = m.Groups[2].Success ? (m.Groups[3].Value != "" ? int.Parse(m.Groups[3].Value) : n) : a;
            if (a < 1 || b < 1 || a > n || b > n) return null;
            o.Add(a <= b ? [.. Enumerable.Range(a - 1, b - a + 1)] : [.. Enumerable.Range(b - 1, a - b + 1).Reverse()]);
        }
        return o.Count > 0 ? o : null;
    }
    public static string Spell(IEnumerable<int> list)
    {
        var l = list.Order().ToList(); var o = new List<string>();
        for (int i = 0; i < l.Count; i++) { int a = l[i]; while (i + 1 < l.Count && l[i + 1] == l[i] + 1) i++; o.Add(l[i] == a ? $"{a + 1}" : $"{a + 1}-{l[i] + 1}"); }
        return string.Join(", ", o);
    }

    public static int Turn(int r) => (r % 360 + 360) % 360;
    public static bool Flat(int r) => r is 90 or 270;
    public static (double x, double y) ToView(double x, double y, int r, double w, double h) => r == 90 ? (h - y, x) : r == 180 ? (w - x, h - y) : r == 270 ? (y, w - x) : (x, y);
    public static (double x, double y) FromView(double x, double y, int r, double w, double h) => r == 90 ? (y, h - x) : r == 180 ? (w - x, h - y) : r == 270 ? (w - y, x) : (x, y);

    static string Fill(string s, IReadOnlyDictionary<string, string> v) => Regex.Replace(s, @"\{(n|N|date|file)\}", m => v.TryGetValue(m.Groups[1].Value, out var x) ? x : m.Value);
    /// <summary>Numbers, heading and watermark of a page. w, h: the page before it is turned; r: how much it is turned.</summary>
    public static List<Item> MarksOf(Marks o, int i, int total, double w, double h, int r, IReadOnlyDictionary<string, string> vars)
    {
        double W = Flat(r) ? h : w, H = Flat(r) ? w : h; var l = new List<Item>();
        void Put(double x, double y, double bw, double bh, double ang, Item it) { (it.X, it.Y) = FromView(x, y, r, w, h); it.W = bw; it.H = bh; it.A = ang - r; it.Id = "m" + l.Count; l.Add(it); }
        void Line(string text, string pos, double size, string color)
        {
            if (text == "") return; double m = Math.Max(14, Math.Min(W, H) * 0.045), lh = size * 1.2;
            Put(W / 2, pos[0] == 't' ? m + lh / 2 : H - m - lh / 2, W - 2 * m, lh, 0, new Item { Text = text, Size = size, Color = color, Align = pos[1] == 'l' ? "left" : pos[1] == 'c' ? "center" : "right" });
        }
        var v = new Dictionary<string, string>(vars) { ["n"] = $"{i + 1}", ["N"] = $"{total}" };
        if (o.Num.On && i + 1 >= o.Num.From)
        {
            int n = i + 1 - o.Num.From + o.Num.Start, N = total - o.Num.From + o.Num.Start;
            Line(o.Num.Style switch { "of" => $"{n} / {N}", "dash" => $"- {n} -", "zero" => n.ToString("000000"), _ => $"{n}" }, o.Num.Pos, o.Num.Size, o.Num.Color);
        }
        if (o.Head.On) Line(Fill(o.Head.Text, v), o.Head.Pos, o.Head.Size, o.Head.Color);
        if (o.Water.On && o.Water.Text.Trim() != "")
        {
            var text = Fill(o.Water.Text.Trim().Replace("\r", ""), v); if (text.Length > 300) text = text[..300]; var lines = text.Split('\n'); int longest = Math.Max(4, lines.Max(x => x.Length)), rows = lines.Length;
            Item Look(double size) => new() { Text = text, Color = o.Water.Color, Op = o.Water.Op, Bold = true, Align = "center", Size = size };
            if (o.Water.Tile)
            {
                double size = Math.Max(8, Math.Min(W, H) * 0.034), bw = size * 0.62 * longest + size * 3, bh = size * 1.2 * rows + size * 4, D = Math.Sqrt(W * W + H * H), c = Math.Cos(Math.PI / 6), s = Math.Sin(Math.PI / 6); int row = 0;
                for (double y = -D / 2; y < D / 2 && l.Count < 400; y += bh, row++) for (double x = -D / 2 + row % 2 * bw / 2; x < D / 2; x += bw) { double px = W / 2 + x * c + y * s, py = H / 2 - x * s + y * c; if (px > -bw / 2 && px < W + bw / 2 && py > -bw / 2 && py < H + bw / 2) Put(px, py, bw, size * 1.2 * rows, -30, Look(size)); }
            }
            else { double D = Math.Sqrt(W * W + H * H), size = Math.Max(10, Math.Min(D * 0.72 / (longest * 0.6), H * 0.16)); Put(W / 2, H / 2, D, size * 1.2 * rows, -Math.Atan2(H, W) * 180 / Math.PI, Look(size)); }
        }
        return l;
    }

    // ---------------------------------------------------------------- JPEG: the hidden data is dropped without touching the picture
    static List<(int m, int a, int z)>? Segments(ReadOnlySpan<byte> b)
    {
        if (b.Length < 4 || b[0] != 0xFF || b[1] != 0xD8) return null; var o = new List<(int, int, int)>(); int i = 2;
        while (i + 4 <= b.Length)
        {
            if (b[i] != 0xFF) return null; while (i + 1 < b.Length && b[i + 1] == 0xFF) i++; if (i + 4 > b.Length) return null;
            int m = b[i + 1]; if (m is 0xDA or 0xD9) { o.Add((m, i, b.Length)); return o; }
            int n = (b[i + 2] << 8) | b[i + 3]; if (n < 2 || i + 2 + n > b.Length) return null; o.Add((m, i, i + 2 + n)); i += 2 + n;
        }
        return null;
    }
    static bool Secret(int m) => m is 0xE1 or 0xFE or (>= 0xE3 and <= 0xEF and not 0xEE); // colours (APP2, APP14) stay
    public static ReadOnlyMemory<byte> CleanJpeg(ReadOnlyMemory<byte> b)
    {
        var s = Segments(b.Span); if (s == null || !s.Any(x => Secret(x.m))) return b;
        var o = new MemoryStream(); o.Write([0xFF, 0xD8]); foreach (var (m, a, z) in s) if (!Secret(m)) o.Write(b.Span[a..z]); return o.ToArray();
    }
    public sealed class ExifInfo { public bool Any, Gps; public string Make = "", Model = "", Date = "", Artist = ""; public int Orientation = 1; public string Camera => string.Join(" ", new[] { Make, Model }.Where(x => x != "")); }
    public static ExifInfo Exif(ReadOnlySpan<byte> b)
    {
        var r = new ExifInfo(); var s = Segments(b); if (s == null) return r;
        foreach (var (m, a, z) in s)
        {
            if (m != 0xE1) continue; r.Any = true; var e = b[a..z]; if (e.Length < 20 || !e[4..8].SequenceEqual("Exif"u8)) continue; var t = e[10..]; bool le = t[0] == 'I';
            int U(ReadOnlySpan<byte> t, int o, int n) { if (o < 0 || o + n > t.Length) return 0; int v = 0; for (int k = 0; k < n; k++) v |= t[o + k] << (8 * (le ? k : n - 1 - k)); return v; }
            int d = U(t, 4, 4), c = Math.Min(100, U(t, d, 2));
            for (int i = 0; i < c; i++)
            {
                int p = d + 2 + i * 12, tag = U(t, p, 2), len = U(t, p + 4, 4), at = len > 4 ? U(t, p + 8, 4) : p + 8; string Txt(ReadOnlySpan<byte> t) { var q = new StringBuilder(); for (int k = 0; k < Math.Min(len, 80) && at + k >= 0 && at + k < t.Length && t[at + k] != 0; k++) q.Append((char)t[at + k]); return q.ToString().Trim(); }
                switch (tag) { case 0x112: r.Orientation = Math.Clamp(U(t, p + 8, 2), 1, 8); break; case 0x10F: r.Make = Txt(t); break; case 0x110: r.Model = Txt(t); break; case 0x132: r.Date = Txt(t); break; case 0x13B: r.Artist = Txt(t); break; case 0x8825: r.Gps = true; break; }
            }
            break;
        }
        return r;
    }

    // ---------------------------------------------------------------- personal data recognised by its shape
    static bool Luhn(string s) { var d = s.Where(char.IsAsciiDigit).Select(c => c - '0').Reverse().ToArray(); int t = 0; for (int i = 0; i < d.Length; i++) { int x = d[i]; if (i % 2 == 1) { x *= 2; if (x > 9) x -= 9; } t += x; } return d.Length >= 13 && t % 10 == 0; }
    static bool Iban(string s) { var x = Regex.Replace(s, @"\s", "").ToUpperInvariant(); if (x.Length is < 15 or > 34) return false; int m = 0; foreach (var c in x[4..] + x[..4]) { int v = c is >= 'A' and <= 'Z' ? c - 55 : c - '0'; m = v > 9 ? (m * 100 + v) % 97 : (m * 10 + v) % 97; } return m == 1; }
    static readonly Dictionary<string, (Regex re, Func<string, bool>? ok, bool trim)> Kinds = new()
    {
        ["email"] = (new(@"[\p{L}0-9._%+-]+@[\p{L}0-9.-]+\.\p{L}{2,}"), null, false),
        ["phone"] = (new(@"(?<![\p{L}0-9])(?:(?:\+|00)[0-9]{1,3}[ .\-/]?)?(?:\([0-9]{1,4}\)[ .\-/]?)?[0-9](?:[ .\-/]?[0-9]){7,12}(?![\p{L}0-9])"), s => Regex.IsMatch(s, @"^(\+|00|3|0|\()") && !Regex.IsMatch(s, @"^[0-9]{1,2}[./-][0-9]{1,2}[./-][0-9]{4}$"), false),
        ["iban"] = (new(@"(?<![A-Za-z0-9])[A-Z]{2}[0-9]{2}(?: ?[A-Z0-9]){11,30}(?![A-Za-z0-9])"), Iban, true),
        ["card"] = (new(@"(?<![0-9])[0-9](?:[ -]?[0-9]){12,18}(?![0-9])"), Luhn, false),
        ["cf"] = (new(@"(?<![A-Za-z0-9])[A-Z]{6}[0-9LMNPQRSTUV]{2}[ABCDEHLMPRST][0-9LMNPQRSTUV]{2}[A-Z][0-9LMNPQRSTUV]{3}[A-Z](?![A-Za-z0-9])", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant), null, false),
        ["date"] = (new(@"(?<![0-9])(?:0?[1-9]|[12][0-9]|3[01])[./-](?:0?[1-9]|1[0-2])[./-](?:19|20)[0-9]{2}(?![0-9])"), null, false),
    };
    public static List<(int a, int z)> Find(string text, IEnumerable<string> kinds, string? word = null)
    {
        var o = new List<(int a, int z)>();
        foreach (var k in kinds)
        {
            if (!Kinds.TryGetValue(k, out var f)) continue;
            foreach (Match m in f.re.Matches(text)) { var s = m.Value; if (f.trim) while (s.Length > 14 && !f.ok!(s)) s = s[..^1].TrimEnd(); if (f.ok == null || f.ok(s)) o.Add((m.Index, m.Index + s.Length)); }
        }
        if (!string.IsNullOrWhiteSpace(word)) { var w = word.Trim(); for (int i = 0; (i = text.IndexOf(w, i, StringComparison.OrdinalIgnoreCase)) >= 0; i += w.Length) o.Add((i, i + w.Length)); }
        o.Sort(); var r = new List<(int a, int z)>(); foreach (var x in o) if (r.Count > 0 && x.a <= r[^1].z) r[^1] = (r[^1].a, Math.Max(r[^1].z, x.z)); else r.Add(x); return r;
    }

    public static string FileName(string s)
    {
        s = Regex.Replace(s, @"\.(pdf|jpe?g|png|webp|gif|bmp|tiff?|heic)$", "", RegexOptions.IgnoreCase); s = Regex.Replace(s, @"[\u0000-\u001f<>:""/\\|?*]+", " "); s = Regex.Replace(s, @"\s+", " ").Trim('.', ' '); return s.Length > 100 ? s[..100] : s;
    }
    public static string Size(long n, bool it)
    {
        var (v, u) = n < 1000 ? ((double)n, "B") : n < 1e6 ? (n / 1e3, "KB") : (n / 1e6, "MB"); var s = v >= 100 || u == "B" ? Math.Round(v).ToString(CultureInfo.InvariantCulture) : v.ToString("0.0", CultureInfo.InvariantCulture);
        return (it ? s.Replace('.', ',') : s) + " " + u;
    }

    /// <summary>Lines, arrows, frames, ovals and strokes, around the centre of the item: the same for the screen and for the file.</summary>
    public static List<(char k, double[] p)> Shape(Item it)
    {
        double w = it.W / 2, h = it.H / 2, k = 0.5523;
        if (it.T == "rect") return [('M', [-w, -h]), ('L', [w, -h]), ('L', [w, h]), ('L', [-w, h]), ('Z', [])];
        if (it.T == "oval") return [('M', [w, 0]), ('C', [w, h * k, w * k, h, 0, h]), ('C', [-w * k, h, -w, h * k, -w, 0]), ('C', [-w, -h * k, -w * k, -h, 0, -h]), ('C', [w * k, -h, w, -h * k, w, 0]), ('Z', [])];
        if (it.T is "line" or "arrow") { double l = Math.Min(it.W, 6 + it.Line * 3); var o = new List<(char, double[])> { ('M', [-w, 0]), ('L', [w, 0]) }; if (it.T == "arrow") o.AddRange([('M', [w - l * 0.88, -l * 0.48]), ('L', [w, 0]), ('L', [w - l * 0.88, l * 0.48])]); return o; }
        var p = (it.Pts ?? []).Select(q => (x: q.x * it.W, y: q.y * it.H)).ToArray(); if (p.Length == 0) return []; var r = new List<(char, double[])> { ('M', [p[0].x, p[0].y]) };
        for (int i = 1; i < p.Length - 1; i++) r.Add(('Q', [p[i].x, p[i].y, (p[i].x + p[i + 1].x) / 2, (p[i].y + p[i + 1].y) / 2])); r.Add(('L', [p[^1].x, p[^1].y])); return r;
    }
    /// <summary>An address that can safely be put in a file, or nothing.</summary>
    public static string Link(string? s)
    {
        s = (s ?? "").Trim(); if (s == "") return "";
        if (Regex.IsMatch(s, @"^[^\s@/:]+@[^\s@/]+\.[^\s@/]+$")) s = "mailto:" + s; else if (Regex.IsMatch(s, @"^\+?[0-9][0-9\s().-]{5,}$")) return "tel:" + Regex.Replace(s, @"[^0-9+]", ""); else if (!Regex.IsMatch(s, "^(https?|mailto|tel):", RegexOptions.IgnoreCase)) { if (Regex.IsMatch(s, "^[a-z][a-z0-9+-]*:(?![0-9])", RegexOptions.IgnoreCase)) return ""; s = "https://" + s; }
        if (!Uri.TryCreate(s, UriKind.Absolute, out var u) || u.Scheme is not ("http" or "https" or "mailto" or "tel")) return "";
        if (u.Scheme.StartsWith("http") && !(u.Host.Contains('.') || u.Host == "localhost" || u.Host.StartsWith('['))) return "";
        var o = Regex.Replace(u.AbsoluteUri, @"[()\\]", m => "%" + ((int)m.Value[0]).ToString("x2")); return o.Length > 2000 ? o[..2000] : o;
    }
}
