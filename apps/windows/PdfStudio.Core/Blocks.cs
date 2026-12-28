using System.Text;
using System.Text.RegularExpressions;

namespace PdfStudio;

public sealed class Line { public List<Glyph> G = [], Twin = []; public double S0, S1, T, Size, Word; public string Main = "", Face = "", Color = "", Text = ""; }
public readonly record struct Rect4(double X, double Y, double W, double H, double A);
/// <summary>A paragraph that can be changed. S goes along the line, T is the height of the baseline.</summary>
public sealed class Block
{
    public List<Line> Lines = []; public double Th, Size, Lead, Left, Right, Indent, Limit, Gap; public string Align = "left", Text = ""; public List<Style> Styles = []; public List<(char c, int s)> Chars = []; public List<int> Starts = []; public int Main; public bool Locked; public Rect4 Box;
    public List<(int s, string text)> Runs() { var o = new List<(int, string)>(); foreach (var (c, s) in Chars) if (o.Count > 0 && o[^1].Item1 == s) o[^1] = (s, o[^1].Item2 + c); else o.Add((s, c.ToString())); return o; }
}
public sealed class PageBlocks { public List<Block> List = []; public int Total, Scan; public double[] View = []; }
public sealed class Look { public double? Size; public string? Color, Align, Font; public bool Bold, Italic; }
public sealed class Change { public List<Cut> Cuts = []; public List<Piece> Puts = []; public HashSet<string> Other = [], None = []; public int More; }
/// <summary>A piece of text of a page with the place of every letter, for searching.</summary>
public sealed class TextRow { public string Text = ""; public List<(int at, Glyph g)> G = []; public double Th; }

/// <summary>From the letters of a page to lines and paragraphs that can be changed, and back.</summary>
public static class Blocks
{
    static bool Blank(string u) => string.IsNullOrWhiteSpace(u);
    static T Most<T, Q>(IEnumerable<Q> l, Func<Q, T> f) where T : notnull => l.GroupBy(f).MaxBy(g => g.Count())!.Key;
    static readonly Regex Bullet = new(@"^\s*([^\p{L}\p{N}\s]|\(?[\p{L}\p{N}]{1,3}[.)])\s*$");

    static IEnumerable<(double th, List<Glyph> g)> Directions(IEnumerable<Glyph> l) => l.GroupBy(g => Math.Round(Math.Atan2(g.St.Mat[1], g.St.Mat[0]) * 360 / Math.PI) / 2).Select(q =>
    { double th = q.Key * Math.PI / 180, c = Math.Cos(th), s = Math.Sin(th); foreach (var g in q) { g.S = g.X * c + g.Y * s; g.T = -g.X * s + g.Y * c; } return (th, q.ToList()); });
    static List<List<Glyph>> Rows(List<Glyph> gl)
    {
        var rows = new List<(double t, List<Glyph> l)>(); foreach (var g in gl.OrderByDescending(g => g.T)) if (rows.Count > 0 && rows[^1].t - g.T < 0.12 * Math.Max(4, g.St.Size)) rows[^1].l.Add(g); else rows.Add((g.T, [g]));
        return [.. rows.Select(r => r.l.OrderBy(g => g.S).ThenBy(g => g.K).ThenBy(g => g.I).ToList())];
    }

    /// <summary>The text of a page as one reads it, also when it is invisible (scans with recognised text).</summary>
    public static List<TextRow> Text(List<Glyph> glyphs)
    {
        var o = new List<TextRow>();
        foreach (var (th, gl) in Directions(glyphs.Where(g => g.U != "" && !g.St.F.Vertical && g.St.Size > 0)))
            foreach (var l in Rows(gl))
            {
                var r = new TextRow { Th = th }; var s = new StringBuilder(); Glyph? p = null;
                foreach (var g in l)
                {
                    if (p != null && p.U == g.U && !Blank(g.U) && g.S - p.S < 0.12 * g.St.Size) { r.G.Add((r.G[^1].at, g)); continue; }
                    if (p != null) { double gap = g.S - (p.S + Math.Max(p.Body, p.Adv)); if (gap > 1.5 * g.St.Size) s.Append("  "); else if (gap > 0.17 * g.St.Size && !Blank(g.U) && !Blank(p.U)) s.Append(' '); }
                    r.G.Add((s.Length, g)); s.Append(g.U); p = g;
                }
                r.Text = s.ToString(); o.Add(r);
            }
        return o;
    }

    public static PageBlocks Find(Doc doc, Dict page)
    {
        var (glyphs, total) = PageText.Read(doc, page); var (vx, vy, vw, vh) = doc.Area(page); double[] view = [vx, vy, vx + vw, vy + vh]; var res = new PageBlocks { Total = total, View = view, Scan = glyphs.Count(g => g.Dead && !Blank(g.U)) };
        foreach (var (th, gl) in Directions(glyphs.Where(g => !g.Dead && (g.U != "" || g.W != 0))))
        {
            var segs = new List<Line>();
            foreach (var row in Rows(gl))
            {
                Line? cur = null; double end = 0; int blanks = 0; void Flush() { if (cur != null) { while (cur.G.Count > 0 && Blank(cur.G[^1].U)) cur.G.RemoveAt(cur.G.Count - 1); if (cur.G.Count > 0) segs.Add(cur); } cur = null; }
                foreach (var g in row)
                {
                    double z = g.St.Size; bool blank = Blank(g.U); if (cur != null) { var p = cur.G[^1]; if (!blank && p.U == g.U && g.S - p.S < 0.12 * z && g.S >= p.S) { cur.Twin.Add(g); continue; } } // the same letter drawn twice to look bold
                    double gap = g.S - end; if (cur != null && (gap > 1.05 * z || (gap > 0.35 * z && !blank && Bullet.IsMatch(string.Concat(cur.G.Select(x => x.U)))) || gap < -0.9 * z || (blank && ++blanks > 3) || Math.Abs(z / cur.G[0].St.Size - 1) > 0.6)) Flush();
                    if (!blank) blanks = 0; if (cur == null) { if (blank) continue; cur = new Line { T = g.T }; } else if (gap > 0.17 * z && !blank && !Blank(cur.G[^1].U)) cur.G.Add(new Glyph { U = " ", V = true, S = end, T = g.T, Body = gap, St = cur.G[^1].St });
                    cur.G.Add(g); end = Math.Max(g.S + g.Body, g.S + g.Adv);
                }
                Flush();
            }
            foreach (var l in segs)
            {
                var real = l.G.Where(g => !g.V).ToList(); var last = l.G[^1]; l.S0 = l.G[0].S; l.S1 = last.S + last.Body; l.Main = Most(real, g => g.St.Key); var s = real.First(g => g.St.Key == l.Main).St; l.Size = s.Size; l.Face = s.F.Id; l.Color = s.Color; l.Text = string.Concat(l.G.Select(g => g.U)); int w = l.G.FindIndex(g => Blank(g.U)); l.Word = (w < 0 ? last.S + last.Body : l.G[w].S) - l.S0;
            }
            var pars = new List<List<Line>>(); segs = [.. segs.OrderByDescending(l => l.T).ThenBy(l => l.S0)];
            foreach (var l in segs)
            {
                List<Line>? best = null;
                for (int i = pars.Count - 1; i >= 0 && best == null; i--)
                {
                    var p = pars[i]; var z = p[^1]; double d = z.T - l.T; if (d > 2.2 * l.Size + 40) break;
                    if (Regex.IsMatch(l.Text, "^[•▪◦‣●■–—]") || Math.Abs(z.Size / l.Size - 1) > 0.04 || z.Face != l.Face || z.Color != l.Color || d < 0.85 * l.Size || d > 1.9 * l.Size || z.Text.Length < 30) continue; if (p.Count > 1 && Math.Abs((p[^2].T - z.T) / d - 1) > 0.07) continue;
                    double near = 0.4 * l.Size; bool lined = p.Count > 1 ? Math.Abs(p[1].S0 - l.S0) < near : Math.Abs(z.S0 - l.S0) < 3.5 * l.Size, middle = Math.Abs((z.S0 + z.S1) / 2 - (l.S0 + l.S1) / 2) < near; if (!lined && !middle) continue;
                    double right = Math.Max(z.S1, segs.Where(x => Math.Abs(x.S0 - l.S0) < 3 * l.Size && Math.Abs(x.T - l.T) < 40 * l.Size).Max(x => x.S1)); if (z.S1 + 0.2 * l.Size + l.Word < right - 0.3 * l.Size) continue;
                    if (segs.Any(x => x != l && x != z && x.T < z.T - 0.2 * l.Size && x.T > l.T + 0.2 * l.Size && x.S0 < l.S1 && x.S1 > l.S0)) continue; best = p;
                }
                if (best != null) best.Add(l); else pars.Add([l]);
            }
            foreach (var p in pars) res.List.Add(Make(p, th, view, segs));
        }
        return res;
    }

    static Block Make(List<Line> lines, double th, double[] view, List<Line> segs)
    {
        double c = Math.Cos(th), q = Math.Sin(th), z = lines[0].Size; int n = lines.Count; var b = new Block { Lines = lines, Th = th, Size = z }; static double Mid(Line l) => (l.S0 + l.S1) / 2; bool Same(Func<Line, double> f, IEnumerable<Line> l) { var a = l.Select(f).ToList(); return a.All(x => Math.Abs(x - a[0]) < 0.35 * z + 0.4); }
        b.Lead = n > 1 ? (lines[0].T - lines[^1].T) / (n - 1) : z * 1.2; b.Left = (n > 1 ? lines.Skip(1) : lines).Min(l => l.S0); b.Right = lines.Max(l => l.S1); b.Indent = lines[0].S0 - b.Left;
        double[] corners = [view[0] * c + view[1] * q, view[2] * c + view[1] * q, view[0] * c + view[3] * q, view[2] * c + view[3] * q]; double lo = corners.Min(), hi = corners.Max();
        if (n > 1) { bool left = Same(l => l.S0, lines.Skip(1)); b.Align = !left && Same(Mid, lines) ? "center" : !left && Same(l => l.S1, lines) ? "right" : (n > 2 ? Same(l => l.S1, lines.SkipLast(1)) : segs.Count(l => Math.Abs(l.S1 - lines[0].S1) < 0.5) > 2) ? "justify" : "left"; }
        else { b.Align = Math.Abs(Mid(lines[0]) - (lo + hi) / 2) < 1.5 && lines[0].S0 - lo > 0.14 * (hi - lo) ? "center" : "left"; b.Indent = 0; }
        if (b.Align is "center" or "right") { b.Left = lines.Min(l => l.S0); b.Indent = 0; }
        double pad = Math.Min(36, Math.Max(6, b.Left - lo)), next = segs.Where(x => !lines.Contains(x) && x.S0 >= b.Right && lines.Any(l => Math.Abs(x.T - l.T) < z * 0.8)).Select(x => x.S0 - 0.6 * z).Append(hi - pad).Min(); b.Limit = n > 1 ? b.Right : Math.Max(b.Right, next);
        if (n == 1 && b.Align == "center") { double m = Mid(lines[0]), h = Math.Max(b.Right - m, Math.Min(m - lo, hi - m) - pad); b.Left = m - h; b.Limit = m + h; }
        var keys = new Dictionary<string, int>();
        for (int i = 0; i < n; i++)
        {
            b.Starts.Add(b.Chars.Count); var g = lines[i].G; var last = g[^1]; var nx = i + 1 < n ? lines[i + 1] : null; bool soft = nx != null && last.U == "-" && g.Count > 2 && Regex.IsMatch(g[^2].U, @"\p{L}") && Regex.IsMatch(nx.G[0].U, @"^\p{Ll}"); if (soft) g = g[..^1];
            foreach (var x in g) { if (!keys.TryGetValue(x.St.Key, out int k)) { keys[x.St.Key] = k = b.Styles.Count; b.Styles.Add(x.St); } x.Sk = k; foreach (var ch in x.U) b.Chars.Add((ch, k)); }
            int sk = g[^1].Sk; if (soft) b.Chars.Add(('\u00ad', sk)); else if (nx != null) b.Chars.Add((' ', sk));
        }
        b.Text = string.Concat(b.Chars.Select(x => x.c)); b.Main = Math.Max(0, b.Styles.FindIndex(s => s.Key == lines[0].Main)); b.Locked = b.Styles.Any(s => s.F.Op < 0);
        double top = lines[0].T + 0.95 * z, low = lines[^1].T - 0.28 * z, s0 = lines.Min(l => l.S0), w = b.Right - s0, sm = s0 + w / 2, tm = (top + low) / 2; b.Box = new(sm * c - tm * q - view[0], view[3] - (sm * q + tm * c), w, top - low, -th * 180 / Math.PI);
        var gaps = lines.SelectMany(l => l.G).Where(g => g.U == " ").Select(g => g.Body).Order().ToList(); b.Gap = gaps.Count > 0 ? gaps[gaps.Count / 2] : 0.27 * z; return b;
    }

    // ---------------------------------------------------------------- writing
    static readonly Dictionary<string, string[]> Std = new() { ["sans"] = ["Helvetica", "Helvetica-Bold", "Helvetica-Oblique", "Helvetica-BoldOblique"], ["serif"] = ["Times-Roman", "Times-Bold", "Times-Italic", "Times-BoldItalic"], ["mono"] = ["Courier", "Courier-Bold", "Courier-Oblique", "Courier-BoldOblique"] };
    sealed class Lt { public string U = "", Hex = ""; public int N = 1, K = -1; public double W, A, S, T; public bool Gap, None; public string? StdF; public Style St = null!; public Lt Copy() => (Lt)MemberwiseClone(); }
    static string HexOf(int code, int len) => code.ToString("x" + len * 2);
    static Lt Letter(Style st, string text, int i, Look o, string? std = null)
    {
        var f = st.F;
        if (o.Font == null && std == null) for (int n = 3; n > 0; n--)
        {
            if (i + n > text.Length) continue; var u = text.Substring(i, n); if (n > 1 && !Regex.IsMatch(u, "^f[fil]+$") && !f.Seen.ContainsKey(u)) continue; bool seen = f.Seen.TryGetValue(u, out var sc); int code; double w;
            if (seen) (code, w) = sc; else { if (f.Unit == 0 || !f.Map.TryGetValue(u, out code)) continue; w = f.Width(code); }
            if (w == 0) { if (u != " ") continue; break; } return new Lt { U = u, N = n, W = w, Hex = HexOf(code, f.Wide ? 2 : 1), St = st };
        }
        var c = std ?? (char.IsHighSurrogate(text[i]) && i + 1 < text.Length ? text.Substring(i, 2) : text[i].ToString()); var fam = o.Font ?? f.Fam; bool b = o.Font != null ? o.Bold : f.Bold, it = o.Font != null ? o.Italic : f.Italic; if (c == " ") return new Lt { U = c, Gap = true, St = st };
        int sw = PdfFont.StdWidth(fam, b, it, c); return sw > 0 ? new Lt { U = c, N = c.Length, W = sw, StdF = Std[fam][(b ? 1 : 0) + (it ? 2 : 0)], St = st } : new Lt { U = c, N = c.Length, None = true, St = st };
    }
    static List<Cut> CutsOf(IEnumerable<Glyph> l)
    {
        var o = new List<Cut>(); foreach (var g in l.Where(g => !g.V).GroupBy(g => g.K)) { Cut? c = null; foreach (var x in g.OrderBy(x => x.I)) if (c != null && c.To == x.I) o[^1] = c = c with { To = x.I + 1, Skip = c.Skip - x.Skip }; else o.Add(c = new Cut(x.K, x.I, x.I + 1, x.Count, -x.Skip)); } return o;
    }
    static List<Piece> Emit(IEnumerable<Lt> l, Block b, Look o, double k, double dx = 0, double dy = 0)
    {
        double c = Math.Cos(b.Th), q = Math.Sin(b.Th), at = 0, ct = 0; var r = new List<Piece>(); Piece? cur = null; string key = ""; bool part = false, word = false; int run = -1; // readers round widths with decimals: every word starts again from its exact place
        foreach (var g in l)
        {
            if (g.Gap) { word = true; continue; } var st = g.St; double size = st.Size * k, x = g.S + dx, t = g.T + dy; object font = g.StdF ?? (object)st.F.Op; var color = o.Color ?? st.Color; var mk = $"{font}|{size:0.000}|{color}|{st.Tr}|{st.Al}|{string.Join(',', st.Mat)}";
            if (cur == null || key != mk || Math.Abs(ct - t) > 0.01 || (part && (g.K < 0 ? word : g.K != run))) { part = false; cur = new Piece { M = [.. st.Mat, x * c - t * q, x * q + t * c], Tr = st.Tr, Lw = st.Lw * k, Color = color, Op = st.Al, Font = font, Size = size }; r.Add(cur); key = mk; ct = t; at = x; }
            double d = x - at; if (Math.Abs(d) > 0.003 * size) { cur.Items.Add(-d / (size * st.Hs) * 1000); at = x; } var v = g.StdF != null ? g.U : g.Hex; if (cur.Items.Count > 0 && cur.Items[^1] is string s) cur.Items[^1] = s + v; else cur.Items.Add(v); at += g.W / 1000 * size * st.Hs; word = g.U == " "; run = g.K; part |= g.W != Math.Floor(g.W);
        }
        return r;
    }

    /// <summary>The paragraph with other words or another look; null when nothing changes.</summary>
    public static Change? Rewrite(Block b, IEnumerable<(int s, string text)> list, Look? look = null)
    {
        var o = look ?? new Look(); var chars = new List<(char c, int s)>(); foreach (var (s, t) in list) foreach (var ch in t.Replace("\r", "")) chars.Add((ch == '\u00a0' ? ' ' : ch, s >= 0 && s < b.Styles.Count ? s : b.Main)); while (chars.Count > 0 && char.IsWhiteSpace(chars[^1].c)) chars.RemoveAt(chars.Count - 1);
        var text = string.Concat(chars.Select(x => x.c)); double k = o.Size is { } os ? os / b.Styles[b.Main].Size : 1; var align = o.Align ?? b.Align; bool restyle = Math.Abs(k - 1) > 1e-3 || o.Color != null || (o.Align != null && o.Align != b.Align) || o.Font != null; int from = 0;
        if (!restyle)
        {
            int same = 0; while (same < text.Length && same < b.Chars.Count && chars[same] == b.Chars[same]) same++; if (same == text.Length && same == b.Chars.Count) return null;
            while (from + 1 < b.Lines.Count) { int s = b.Starts[from + 1], w = b.Text.AsSpan(s).IndexOfAny(" \t\n\u00ad"); if (same < (w >= 0 ? s + w + 1 : b.Chars.Count + 1)) break; from++; }
        }
        double Wide(Lt g) => g.Gap ? b.Gap * k : g.W / 1000 * g.St.Size * k * g.St.Hs + (align == "justify" ? 0 : g.St.Tc * k + (g.U == " " ? g.St.Tw * k : 0)); var res = new Change(); var words = new List<(List<Lt>? l, Lt? sp, bool nl)>(); var softs = new Dictionary<List<Lt>, Lt>(); List<Lt>? cw = null;
        for (int i = from < b.Starts.Count ? b.Starts[from] : 0; i < text.Length;)
        {
            var st = b.Styles[chars[i].s]; char ch = text[i]; if (ch == '\n') { words.Add((null, null, true)); cw = null; i++; continue; } if (ch == '\u00ad') { if (cw != null) { var h = Letter(st, "-", 0, o); if (!h.None) { h.A = Wide(h); softs[cw] = h; } } cw = null; i++; continue; }
            var g = Letter(st, text, i, o);
            if (g.None) { string? alt = g.U switch { "\t" => " ", "′" => "'", "‐" or "‑" or "−" => "-", _ => null }; if (alt != null) { g = Letter(st, alt, 0, o); g.N = 1; } else { res.None.Add(g.U); i += g.N; continue; } }
            if (g.StdF != null && o.Font == null) res.Other.Add(g.U); g.A = Wide(g); i += g.N; if (g.U == " ") { words.Add((null, g, false)); cw = null; } else { if (cw == null) words.Add((cw = [], null, false)); cw.Add(g); if (ch == '-' && cw.Count > 1) cw = null; }
        }
        for (int j = 0; j < words.Count; j++) // a word is never half in one font and half in another
        {
            var l = words[j].l; if (l == null || !l.Any(g => g.StdF != null) || l.All(g => g.StdF != null)) continue; var n = new List<Lt>(); bool bad = false; foreach (var g in l) { if (g.StdF != null) { n.Add(g); continue; } foreach (var u in g.U) { var h = Letter(g.St, u.ToString(), 0, o, u.ToString()); if (h.None) bad = true; h.A = Wide(h); n.Add(h); } } if (bad) continue; if (softs.Remove(l, out var sf)) softs[n] = sf; words[j] = (n, null, false);
        }
        var lines = new List<(List<Lt> l, double w, bool hard)>(); var line = new List<Lt>(); double lw = 0; Lt? soft = null; var sp = new List<Lt>(); double Room(int i) => (b.Limit - b.Left - (i == 0 && align is not ("center" or "right") ? b.Indent : 0)) * 1.002 + 0.05; void Close(bool hard) { lines.Add((line, lw, hard)); line = []; lw = 0; sp = []; soft = null; }
        foreach (var (l, s, nl) in words)
        {
            if (nl) { Close(true); continue; } if (s != null) { sp.Add(s); continue; } double gap = sp.Sum(y => y.A), w = l!.Sum(g => g.A);
            if (line.Count > 0 && lw + gap + w > Room(from + lines.Count)) { if (sp.Count == 0 && soft != null) { line.Add(soft.Copy()); lw += soft.A; } Close(false); } else if (line.Count > 0 || (sp.Count > 0 && lines.Count == 0 && from == 0)) { line.AddRange(sp); lw += gap; }
            line.AddRange(l!); lw += w; soft = softs.GetValueOrDefault(l!); sp = [];
        }
        Close(true); while (lines.Count > 0 && lines[^1].l.Count == 0) lines.RemoveAt(lines.Count - 1); double Base(int i) => k == 1 && i < b.Lines.Count ? b.Lines[i].T : k == 1 ? b.Lines[^1].T - (i - b.Lines.Count + 1) * b.Lead : b.Lines[0].T - i * b.Lead * k; var done = new List<Lt>();
        for (int j = 0; j < lines.Count; j++)
        {
            var (l, w, hard) = lines[j]; int i = from + j; double full = b.Limit - b.Left, ind = i == 0 && align is "left" or "justify" && i == 0 ? b.Indent : 0, s = align == "center" ? b.Left + (full - w) / 2 : align == "right" ? b.Limit - w : b.Left + ind, extra = 0; if (align == "justify" && !hard) { int n = l.Count(g => g.U == " "); double d = n > 0 ? (full - ind - w) / n : 0; if (n > 0 && d < 1.5 * b.Size * k && d > -0.1 * b.Size) extra = d; }
            foreach (var g in l) { var x = g.Copy(); x.S = s; x.T = Base(i); done.Add(x); s += g.A + (g.U == " " ? extra : 0); }
        }
        res.Cuts = CutsOf(b.Lines.Skip(from).SelectMany(l => l.G.Concat(l.Twin))); res.Puts = Emit(done, b, o, k); res.More = from + lines.Count - b.Lines.Count; return res;
    }
    public static Change Shift(Block b, double dx, double dy)
    {
        double c = Math.Cos(b.Th), q = Math.Sin(b.Th); return new Change { Cuts = Gone(b).Cuts, Puts = Emit(b.Lines.SelectMany(l => l.G).Select(g => new Lt { St = g.St, K = g.V ? -1 : g.K, S = g.S, T = g.T, W = g.W, U = g.U, Gap = g.V, Hex = g.V ? "" : HexOf(g.Code, g.Len) }), b, new Look(), 1, dx * c + dy * q, -dx * q + dy * c) };
    }
    public static Change Gone(Block b) => new() { Cuts = CutsOf(b.Lines.SelectMany(l => l.G.Concat(l.Twin))) };
    public static TextEdit Edit(PageBlocks p, IEnumerable<Change> l) => new() { Total = p.Total, Cuts = [.. l.SelectMany(x => x.Cuts)], Puts = [.. l.SelectMany(x => x.Puts)] };

    /// <summary>Find and replace inside a paragraph: how many and the new pieces, or null.</summary>
    public static (int n, List<(int s, string text)> runs)? Swap(Block b, string word, string by, bool whole, bool exact)
    {
        var esc = Regex.Replace(Regex.Escape(Regex.Replace(word, @"\s+", " ")), @"(\\ | )", @"\s+"); var re = new Regex(whole ? $@"(?<![\p{{L}}\p{{N}}_]){esc}(?![\p{{L}}\p{{N}}_])" : esc, exact ? RegexOptions.CultureInvariant : RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);
        var flat = new StringBuilder(); var at = new List<int>(); for (int i = 0; i < b.Chars.Count; i++) if (b.Chars[i].c != '\u00ad') { flat.Append(b.Chars[i].c); at.Add(i); } var o = new List<(int, string)>(); int from = 0, n = 0;
        foreach (Match m in re.Matches(flat.ToString())) { if (m.Length == 0) continue; int a = at[m.Index], z = at[m.Index + m.Length - 1] + 1; for (int i = from; i < a; i++) o.Add((b.Chars[i].s, b.Chars[i].c.ToString())); o.Add((b.Chars[a].s, by)); from = z; n++; } if (n == 0) return null; for (int i = from; i < b.Chars.Count; i++) o.Add((b.Chars[i].s, b.Chars[i].c.ToString())); return (n, o);
    }
}
