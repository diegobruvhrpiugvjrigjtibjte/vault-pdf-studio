using System.Text;
using System.Text.RegularExpressions;

namespace PdfStudio;

/// <summary>The look shared by letters that are written together.</summary>
public sealed class Style
{
    public PdfFont F = null!; public int Op; public double Size, Hs = 1, Al = 1, Lw = 1, Tc, Tw; public double[] Mat = [1, 0, 0, 1]; public string Color = "#000000"; public int Tr;
    string? _key;
    public string Key => _key ??= string.Join(',', F.Id, Size.ToString("0.00"), Color, Tr, Al, string.Join(',', Mat.Select(x => x.ToString("0.000"))));
}
/// <summary>A letter with its place on the page.</summary>
public sealed class Glyph
{
    public int K, I, Count, Code, Len; public string U = ""; public double W, Skip, X, Y, Adv, Body, S, T; public Style St = null!; public bool Dead, V; public int Sk;
}
/// <summary>Letters to write. Font: the number of an instruction that uses it, or the name of a standard font. Items: double or string.</summary>
public sealed class Piece { public double[] M = []; public int Tr; public double Lw, Op = 1, Size; public string Color = "#000000"; public object Font = ""; public List<object> Items = []; }
public sealed record Cut(int K, int From, int To, int Count, double Skip);
/// <summary>A change to the text of a page.</summary>
public sealed class TextEdit { public string Id = Core.Uid(); public int Total; public List<Cut> Cuts = []; public List<Piece> Puts = []; }

public static class PageText
{
    static double[] Mul(double[] m, double[] n) => [m[0] * n[0] + m[1] * n[2], m[0] * n[1] + m[1] * n[3], m[2] * n[0] + m[3] * n[2], m[2] * n[1] + m[3] * n[3], m[4] * n[0] + m[5] * n[2] + n[4], m[4] * n[1] + m[5] * n[3] + n[5]];
    /// <summary>The bytes of a picture written inside the page are not instructions.</summary>
    static void SkipPicture(Lexer lx)
    {
        var s = lx.B; while (true) { var x = lx.Read(); if (x == Lexer.End || x is Lexer.Word { V: "ID" }) break; } int i = lx.I + 1;
        for (; i + 2 < s.Length; i++) if (Lexer.White(s[i]) && s[i + 1] == 'E' && s[i + 2] == 'I' && (i + 3 >= s.Length || Lexer.White(s[i + 3]))) { bool text = true; for (int q = i + 3; q < Math.Min(s.Length, i + 13); q++) if (s[q] > 126 || (s[q] < 32 && !Lexer.White(s[q]))) text = false; if (text) break; }
        lx.I = Math.Min(s.Length, i + 3);
    }
    /// <summary>How many saved states a page leaves open, and how many it closes without having opened them.</summary>
    public static (int open, int under) Balance(byte[] s)
    {
        var lx = new Lexer(s); int open = 0, under = 0; try { for (;;) { var t = lx.Read(); if (t == Lexer.End) break; if (t is not Lexer.Word w) continue; if (w.V == "q") open++; else if (w.V == "Q") { if (open > 0) open--; else under++; } else if (w.V == "BI") SkipPicture(lx); } } catch (PdfFail) { } return (open, under);
    }
    sealed class State { public double[] Ctm = [1, 0, 0, 1, 0, 0]; public double Tc, Tw, Th = 1, Lead, Rise, Fs, Al = 1, Lw = 1; public int Tr; public object? Font; public string Color = "#000000"; public object? Cs; public State Copy() => (State)MemberwiseClone(); }
    public sealed record Show(int K, string Op, List<object?> Args, object? Font);
    sealed class Marked { public int A, Z; public List<object?> Args = []; public bool Done; }
    sealed class Run { public byte[] Text = []; public bool Changed; public Dict Res = []; public int Open, Under; }

    /// <summary>Goes through a page as it is drawn. on: may return what replaces an instruction that shows text. glyphs: gets every letter.</summary>
    static (Run r, int count, Dict was) Walk(Doc doc, Dict page, Func<Show, string?>? on, List<Glyph>? glyphs)
    {
        int count = 0; var fonts = new Dictionary<object, PdfFont>();
        PdfFont? FontOf(object? raw) { if (raw == null || doc.D(raw) is not { } d) return null; object key = raw is Ref q ? q : d; if (!fonts.TryGetValue(key, out var f)) fonts[key] = f = PdfFont.Read(doc, d, "f" + fonts.Count); return f; }
        string Hex(double r, double g, double b) { static int C(double x) => (int)Math.Round(Math.Clamp(x, 0, 1) * 255); return $"#{C(r):x2}{C(g):x2}{C(b):x2}"; }
        string Cmyk(double c, double m, double y, double k) => Hex((1 - c) * (1 - k), (1 - m) * (1 - k), (1 - y) * (1 - k));
        string Colour(object? cs, List<object?> a)
        {
            var n = a.Where(x => x is long or double).Select(x => doc.Num(x)).ToArray(); var v = doc.Of(cs); string kind = (v as Name)?.V ?? (v is Arr { Count: > 0 } l ? (doc.Of(l[0]) as Name)?.V ?? "" : "");
            if (kind == "Pattern" || n.Length == 0) return "#000000"; if (kind is "Separation" or "DeviceN") { double t = 1 - n.Max(); return Hex(t, t, t); } if (kind == "Indexed") return "#000000"; if (kind == "Lab") { double t = n[0] / 100; return Hex(t, t, t); }
            return n.Length >= 4 ? Cmyk(n[0], n[1], n[2], n[3]) : n.Length == 3 ? Hex(n[0], n[1], n[2]) : Hex(n[0], n[0], n[0]);
        }
        Run Go(byte[] s, Dict res, State st, int deep)
        {
            var lx = new Lexer(s); var args = new List<object?>(); var stack = new Stack<State>(); var marks = new List<Marked>(); var swaps = new SortedDictionary<int, (int z, byte[] t)>(); var own = res; int under = 0, from = -1;
            double[] tm = [1, 0, 0, 1, 0, 0], tl = tm; void Move(double x, double y) { tl = Mul([1, 0, 0, 1, x, y], tl); tm = tl; } double N(int i) => i < args.Count ? doc.Num(args[i]) : 0; Name? Nm() => args.OfType<Name>().FirstOrDefault();
            for (;;)
            {
                lx.Skip(); int a = lx.I; object? t; try { t = lx.Read(); } catch (PdfFail) { break; } if (t == Lexer.End) break;
                if (t is not Lexer.Word w) { if (args.Count == 0) from = a; args.Add(t); if (args.Count > 60000) args.Clear(); continue; }
                if (args.Count == 0) from = a; var nm = Nm();
                switch (w.V)
                {
                    case "q": stack.Push(st.Copy()); break;
                    case "Q": if (stack.Count > 0) st = stack.Pop(); else under++; break;
                    case "cm": if (args.Count >= 6) st.Ctm = Mul([N(0), N(1), N(2), N(3), N(4), N(5)], st.Ctm); break;
                    case "BT": tm = tl = [1, 0, 0, 1, 0, 0]; break;
                    case "Tm": tm = tl = [N(0), N(1), N(2), N(3), N(4), N(5)]; break;
                    case "Td": Move(N(0), N(1)); break;
                    case "TD": st.Lead = -N(1); Move(N(0), N(1)); break;
                    case "T*": Move(0, -st.Lead); break;
                    case "TL": st.Lead = N(0); break; case "Tc": st.Tc = N(0); break; case "Tw": st.Tw = N(0); break; case "Tz": st.Th = N(0) / 100; break; case "Ts": st.Rise = N(0); break; case "Tr": st.Tr = (int)N(0); break; case "w": st.Lw = N(0); break;
                    case "Tf": st.Font = nm == null ? null : doc.Sub(res, "Font")?.Raw(nm.V); st.Fs = N(args.Count - 1); break;
                    case "gs": if (nm != null && doc.Sub(doc.Sub(res, "ExtGState"), nm.V) is { } g) { if (g.ContainsKey("ca")) st.Al = doc.Num(g.Raw("ca"), 1); if (g.ContainsKey("LW")) st.Lw = doc.Num(g.Raw("LW"), 1); if (doc.A(g, "Font") is { Count: > 1 } gf) { st.Font = gf[0]; st.Fs = doc.Num(gf[1]); } } break;
                    case "g": st.Cs = null; st.Color = Hex(N(0), N(0), N(0)); break; case "rg": st.Cs = null; st.Color = Hex(N(0), N(1), N(2)); break; case "k": st.Cs = null; st.Color = Cmyk(N(0), N(1), N(2), N(3)); break;
                    case "cs": st.Cs = nm == null ? null : doc.Sub(res, "ColorSpace")?.Raw(nm.V) ?? nm; st.Color = "#000000"; break; case "sc" or "scn": st.Color = Colour(st.Cs, args); break;
                    case "BDC" or "BMC": marks.Add(new Marked { A = from, Z = lx.I, Args = [.. args] }); break;
                    case "EMC": if (marks.Count > 0) marks.RemoveAt(marks.Count - 1); break;
                    case "BI":
                    {
                        SkipPicture(lx); break;
                    }
                    case "Tj" or "TJ" or "'" or "\"":
                    {
                        if (w.V == "\"") { st.Tw = N(0); st.Tc = N(1); } if (w.V is "'" or "\"") Move(0, -st.Lead); int k = count++;
                        if (glyphs != null) tm = Letters(glyphs, st, tm, args, w.V, k, FontOf(st.Font));
                        var r = on?.Invoke(new Show(k, w.V, args, st.Font));
                        if (r != null)
                        {
                            swaps[from] = (lx.I, Encoding.Latin1.GetBytes(r));
                            foreach (var m in marks.Where(m => !m.Done)) // the spoken description would still tell the old words
                            {
                                m.Done = true; if (m.Args.Count < 2) continue; if (m.Args[1] is Dict pd && (pd.ContainsKey("ActualText") || pd.ContainsKey("Alt") || pd.ContainsKey("E"))) { var c = new Dict(pd); c.Remove("ActualText"); c.Remove("Alt"); c.Remove("E"); var o = new MemoryStream(); Put.Value(o, m.Args[0]); o.WriteByte(32); Put.Value(o, c); o.Write(" BDC"u8); swaps[m.A] = (m.Z, o.ToArray()); }
                                else if (m.Args[1] is Name pn && doc.Sub(doc.Sub(res, "Properties"), pn.V) is { } po) { po.Remove("ActualText"); po.Remove("Alt"); po.Remove("E"); }
                            }
                        }
                        break;
                    }
                    case "Do" when deep < 12 && nm != null && doc.Get(doc.Sub(res, "XObject"), nm.V) is PdfStream x && doc.Nm(x.D, "Subtype") == "Form":
                    {
                        var mine = doc.Sub(x.D, "Resources"); var inner = st.Copy(); if (doc.Nums(x.D.Raw("Matrix"), 6) is { } mx) inner.Ctm = Mul(mx, inner.Ctm); var r = Go(doc.Data(x) ?? [], mine ?? res, inner, deep + 1);
                        if (r.Changed) // a copy, because the same object may be used elsewhere
                        {
                            var nd = new Dict(x.D); foreach (var q in new[] { "Metadata", "PieceInfo", "LastModified", "StructParent", "StructParents" }) nd.Remove(q); nd["Resources"] = r.Res; string name = "VPx" + Core.Uid(); var rf = doc.Add(Doc.Pack(nd, r.Text));
                            if (own == res) own = new Dict(res); own["XObject"] = new Dict(doc.Sub(own, "XObject") ?? []) { [name] = rf }; swaps[from] = (lx.I, Encoding.Latin1.GetBytes($"/{name} Do"));
                        }
                        break;
                    }
                }
                args = [];
            }
            if (swaps.Count == 0) return new Run { Text = s, Res = own, Open = stack.Count, Under = under };
            var bo = new MemoryStream(); int at = 0; foreach (var (a, (z, t)) in swaps) { bo.Write(s, at, a - at); bo.WriteByte(32); bo.Write(t); bo.WriteByte(32); at = z; } bo.Write(s, at, s.Length - at); return new Run { Text = bo.ToArray(), Changed = true, Res = own, Open = stack.Count, Under = under };
        }
        var was = doc.Sub(page, "Resources") ?? []; var run = Go(doc.Content(page), was, new State(), 0); return (run, count, was);
    }

    static double[] Letters(List<Glyph> o, State st, double[] tm, List<object?> args, string op, int k, PdfFont? f)
    {
        if (f == null) return tm; if (f.Op < 0) f.Op = k; var parts = op == "TJ" ? (args.OfType<Arr>().FirstOrDefault() ?? []) : [args.OfType<Str>().LastOrDefault()];
        double[] m = Mul(tm, st.Ctm), trm = Mul([st.Fs * st.Th, 0, 0, st.Fs, 0, st.Rise], m); double size = Math.Sqrt(trm[2] * trm[2] + trm[3] * trm[3]), unit = Math.Sqrt(trm[0] * trm[0] + trm[1] * trm[1]), along = Math.Sqrt(m[0] * m[0] + m[1] * m[1]), x = 0, z = size == 0 ? 1 : size; if (unit == 0) unit = 1; int n = 0, first = o.Count;
        var style = new Style { F = f, Op = k, Size = size, Mat = [trm[0] / z, trm[1] / z, trm[2] / z, trm[3] / z], Hs = unit / z, Color = st.Color, Al = st.Al, Tr = st.Tr == 2 ? 2 : 0, Lw = st.Lw * Math.Sqrt(st.Ctm[2] * st.Ctm[2] + st.Ctm[3] * st.Ctm[3]), Tc = st.Tc * st.Th * along, Tw = st.Tw * st.Th * along };
        foreach (var e in parts)
        {
            if (e is long or double) { x -= Convert.ToDouble(e) / 1000 * st.Fs * st.Th; continue; } if (e is not Str s) continue;
            foreach (var (code, len) in f.Codes(s.B))
            {
                double w = f.Width(code), gap = st.Tc + (len == 1 && code == 32 ? st.Tw : 0), adv = (w / 1000 * st.Fs + gap) * st.Th; var u = f.Letter(code); if (u != "") f.Seen.TryAdd(u, (code, w));
                o.Add(new Glyph { K = k, I = n++, U = u, Code = code, Len = len, W = w, Skip = w + (st.Fs != 0 ? gap / st.Fs * 1000 : 0), X = m[0] * x + m[2] * st.Rise + m[4], Y = m[1] * x + m[3] * st.Rise + m[5], Adv = adv * along * Math.Sign(st.Fs * st.Th == 0 ? 1 : st.Fs * st.Th), Body = w / 1000 * unit, St = style, Dead = st.Tr is 3 or 7 || f.Type3 || f.Vertical || size == 0 }); x += adv;
            }
        }
        for (int i = first; i < o.Count; i++) o[i].Count = n; return Mul([1, 0, 0, 1, x, 0], tm);
    }

    public static (List<Glyph> glyphs, int total) Read(Doc doc, Dict page) { var l = new List<Glyph>(); var (_, n, _) = Walk(doc, page, null, l); return (l, n); }

    static string Hx(IEnumerable<byte> b) => "<" + Convert.ToHexStringLower([.. b]) + ">";
    /// <summary>The letters go away, the space they took stays: what follows on the same line does not move.</summary>
    static string Without(Show o, List<Cut> cuts, PdfFont f)
    {
        var strs = o.Op == "TJ" ? (o.Args.OfType<Arr>().FirstOrDefault() ?? []) : [o.Args.OfType<Str>().LastOrDefault()]; var body = new List<string>(); int n = 0;
        foreach (var x in strs)
        {
            if (x is long or double) { body.Add(Put.Num(Convert.ToDouble(x))); continue; } if (x is not Str s) continue; var keep = new List<byte>(); int at = 0;
            foreach (var (_, len) in f.Codes(s.B))
            {
                var c = cuts.Find(q => n >= q.From && n < q.To); if (c == null) keep.AddRange(s.B.AsSpan(at, len)); else { if (keep.Count > 0) { body.Add(Hx(keep)); keep.Clear(); } if (n == c.From) body.Add(Put.Num(c.Skip)); } n++; at += len;
            }
            if (keep.Count > 0) body.Add(Hx(keep));
        }
        if (n != cuts[0].Count) throw new PdfFail("edit"); string A(int i) => Put.Num(o.Args[i] is { } v ? Convert.ToDouble(v) : 0);
        return (o.Op == "'" ? "T* " : o.Op == "\"" ? $"{A(0)} Tw {A(1)} Tc T* " : "") + $"[{string.Join(' ', body)}] TJ";
    }
    public static Dict StdFont(string name) => name is "Symbol" or "ZapfDingbats" ? new Dict { ["Type"] = new Name("Font"), ["Subtype"] = new Name("Type1"), ["BaseFont"] = new Name(name) } : new Dict { ["Type"] = new Name("Font"), ["Subtype"] = new Name("Type1"), ["BaseFont"] = new Name(name), ["Encoding"] = new Name("WinAnsiEncoding") };

    public static void Apply(Doc doc, Dict page, IEnumerable<TextEdit> edits)
    {
        var std = new Dictionary<string, Ref>(); bool any = false;
        foreach (var e in edits)
        {
            any = true; var cuts = e.Cuts.GroupBy(c => c.K).ToDictionary(g => g.Key, g => g.ToList()); var need = e.Puts.Select(p => p.Font).OfType<int>().ToHashSet(); var fonts = new Dictionary<int, object>(); var read = new Dictionary<object, PdfFont>();
            var (r, count, _) = Walk(doc, page, o =>
            {
                if (need.Contains(o.K) && o.Font != null) fonts[o.K] = o.Font; if (!cuts.TryGetValue(o.K, out var c)) return null; if (o.Font == null || doc.D(o.Font) is not { } fd) throw new PdfFail("edit"); if (!read.TryGetValue(o.Font, out var f)) read[o.Font] = f = PdfFont.Read(doc, fd, ""); return Without(o, c, f);
            }, null);
            if (count != e.Total) throw new PdfFail("edit");
            Dict res = new(r.Res), fo = new(doc.Sub(res, "Font") ?? []), gs = new(doc.Sub(res, "ExtGState") ?? []); var names = new Dictionary<object, string>(); var tail = new StringBuilder();
            string In(Dict d, object key, object v, string pre) { if (!names.TryGetValue(key, out var n)) { names[key] = n = pre + Core.Uid(); d[n] = v; } return n; }
            foreach (var p in e.Puts)
            {
                object f; IEnumerable<string> body;
                if (p.Font is int k) { f = fonts.TryGetValue(k, out var q) ? q : throw new PdfFail("edit"); body = p.Items.Select(x => x is string h ? "<" + h + ">" : Put.Num((double)x)); }
                else { var n = (string)p.Font; if (!std.TryGetValue(n, out var rf)) std[n] = rf = doc.Add(StdFont(n)); f = rf; body = p.Items.Select(x => x is string t ? Hx(PdfFont.WinAnsi(t)) : Put.Num((double)x)); }
                var rgb = Engine.Rgb(p.Color); tail.Append("q "); if (p.Op < 1) tail.Append($"/{In(gs, "op" + Put.Num(p.Op), new Dict { ["Type"] = new Name("ExtGState"), ["ca"] = p.Op, ["CA"] = p.Op }, "VPg")} gs ");
                tail.Append($"BT {rgb} rg {(p.Tr == 2 ? $"{rgb} RG {Put.Num(p.Lw > 0 ? p.Lw : 0.3)} w 2 Tr " : "0 Tr ")}/{In(fo, f, f, "VPf")} {Put.Num(p.Size)} Tf {string.Join(' ', p.M.Select(Put.Num))} Tm [{string.Join(' ', body)}] TJ ET Q\n");
            }
            res["Font"] = fo; res["ExtGState"] = gs; page["Resources"] = res; byte[] pre = Encoding.ASCII.GetBytes(string.Concat(Enumerable.Repeat("q ", r.Under + 1)) + "\n"), post = Encoding.ASCII.GetBytes("\n" + string.Concat(Enumerable.Repeat("Q ", r.Open + 1)) + "\n" + tail);
            page["Contents"] = doc.Add(Doc.Pack([], [.. pre, .. r.Text, .. post]));
        }
        if (any) doc.Every((d, _) => { if (d.Raw("Type") is Name { V: "StructElem" }) { d.Remove("ActualText"); d.Remove("Alt"); d.Remove("E"); } });
    }
}
