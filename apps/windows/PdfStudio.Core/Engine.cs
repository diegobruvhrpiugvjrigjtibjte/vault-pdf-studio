using System.Globalization;
using System.IO.Compression;
using System.Text;
using System.Text.RegularExpressions;

namespace PdfStudio;

/// <summary>A page of the new document. S: which file it comes from, -1 for a blank page or a picture; N: its number there. Img: the page is only this picture.</summary>
public sealed class PageJob { public int S, N, Rot; public List<Item> Items = []; public List<TextEdit> Edits = []; public byte[]? Img; public double W, H; }
public sealed record CleanOpts { public bool Info = true, Js = true, Files = true, Exif = true, Comments, Links; public static CleanOpts None => new() { Info = false, Js = false, Files = false, Exif = false }; }
public sealed record LockOpts(string Open, string Owner = "", bool Print = true, bool Copy = true, bool Edit = true);
public sealed record LayoutOpts(int Up = 1, string Paper = "a4", double Margin = 0);
public sealed class BuildOpts { public CleanOpts Clean = new(); public bool Flatten, Pack; public Marks? Marks; public (int dpi, double q)? Shrink; public LockOpts? Lock; public LayoutOpts? Layout; }
public sealed class Job
{
    public List<Doc> Sources = []; public List<PageJob> Pages = []; public Dictionary<string, byte[]> Assets = []; public BuildOpts Opts = new(); public List<(string name, List<int> list)>? Groups; public long MaxBytes;
    public Dictionary<string, string> Vars = [];
}
public sealed record OutFile(string Name, List<int> Pages, byte[] Bytes);
public sealed class Report
{
    public Dictionary<string, string> Info = []; public List<(string k, string v)> Xmp = []; public List<string> Authors = [], Links = [], Files = [], Cameras = []; public bool HasXmp, Id, Bookmarks;
    public int Scripts, Actions, Photos, Exif, Gps, Comments, Fields, Filled, Layers, HiddenLayers, Signatures, Pages;
}

/// <summary>The whole work: pages, drawings, removal of hidden data, compression, password.</summary>
public static class Engine
{
    public static ISystem Sys = null!;
    public static string Rgb(string h) { int n = Regex.IsMatch(h ?? "", "^#[0-9a-fA-F]{6}$") ? Convert.ToInt32(h![1..], 16) : 0; return $"{Put.Num(Math.Round((n >> 16) / 255.0, 4))} {Put.Num(Math.Round(((n >> 8) & 255) / 255.0, 4))} {Put.Num(Math.Round((n & 255) / 255.0, 4))}"; }
    static Name N(string s) => new(s);
    static double Sin(double d) => Math.Sin(d * Math.PI / 180); static double Cos(double d) => Math.Cos(d * Math.PI / 180);

    /// <summary>Opens a file: what can be repaired is repaired, the password that was typed is taken away.</summary>
    public static Doc Open(byte[] b, string password = "") => Doc.Load(b, password);

    // ================================================================ pages from one or more documents
    static readonly string[] NotCopied = ["Type", "Pages", "AcroForm", "OCProperties"], Telling = ["StructTreeRoot", "MarkInfo", "Outlines", "Dests", "PageLabels", "Threads", "OpenAction"];
    /// <summary>A new document with these pages. Nothing of the pages left out comes with them. n -1: a page of its own, made by make.</summary>
    static (Doc doc, bool lost) Take(List<(Doc? d, int n, Func<Doc, Dict>? make)> list, bool whole)
    {
        var o = Doc.Blank(); var src = list.Where(x => x.d != null).Select(x => x.d!).Distinct().ToList(); var pages = src.ToDictionary(d => d, d => d.PageList()); var imp = new Dictionary<Doc, Importer>(); var refs = new List<Ref>(); var used = new HashSet<(Doc, int)>(); var owner = new Dictionary<int, Doc>();
        foreach (var d in src) imp[d] = new Importer(d, o, [.. list.Where(x => x.d == d).Select(x => pages[d][x.n].R.N)]);
        foreach (var (d, n, make) in list)
        {
            if (d == null) { refs.Add(o.Add(make!(o))); continue; } var r = (Ref)imp[d].Copy(pages[d][n].R)!; if (used.Add((d, n))) { refs.Add(r); owner[r.N] = d; continue; }
            var p = new Dict((Dict)o.Of(r)!); var me = o.Add(p); owner[me.N] = d; if (o.A(p, "Annots") is { } an) p["Annots"] = new Arr(an.Where(x => o.Nm(o.D(x), "Subtype") != "Popup").Select(x => { if (o.D(x) is not { } ad) return null; var c = new Dict(ad); c.Remove("Popup"); c.Remove("NM"); if (c.ContainsKey("P")) c["P"] = me; var cr = o.Add(c); if (o.Sub(c, "Parent") is { } up && o.A(up, "Kids") is { } kd) up["Kids"] = new Arr(kd) { cr }; return (object?)cr; }).Where(x => x != null)); refs.Add(me);
        }
        o.SetPages(refs); var one = src.Count == 1 ? src[0] : null; bool lost = one == null || used.Count < pages[one].Count; var cat = o.Root;
        if (one != null && whole)
        {
            bool same = list.Count == pages[one].Count && list.Select((x, i) => x.d == one && x.n == i).All(x => x);
            foreach (var (k, v) in one.Root) if (!NotCopied.Contains(k) && !(lost && Telling.Contains(k)) && !(k == "PageLabels" && !same)) { var c = imp[one].Copy(v); if (c != null) cat[k] = c; }
            if (lost && o.Sub(cat, "Names") is { } nm) { nm = new Dict(nm); nm.Remove("Dests"); cat["Names"] = nm; } if (imp[one].Copy(one.Trailer.Raw("Info")) is { } info) o.Trailer["Info"] = info;
        }
        if (lost || !whole) foreach (var (_, p) in o.PageList()) { p.Remove("StructParents"); p.Remove("B"); }
        Layers(o, src, imp); Form(o, src, imp, owner, one != null && whole); return (o, lost && src.Count > 0 && one != null);
    }
    /// <summary>What was hidden in a document must stay hidden in the new one.</summary>
    static void Layers(Doc o, List<Doc> src, Dictionary<Doc, Importer> imp)
    {
        var all = src.Select(d => d.Raw(d.Root, "OCProperties") is { } v ? o.D(imp[d].Copy(v)) : null).OfType<Dict>().ToList(); if (all.Count == 0) return; if (all.Count == 1) { o.Root["OCProperties"] = all[0]; return; }
        Dict top = [], def = new() { ["Name"] = Str.Of("") }; Arr ocgs = [], order = []; var parts = new Dictionary<string, Arr> { ["OFF"] = [], ["ON"] = [], ["AS"] = [], ["RBGroups"] = [], ["Locked"] = [] };
        foreach (var p in all) { var l = o.A(p, "OCGs") ?? []; ocgs.AddRange(l); var d = o.Sub(p, "D") ?? []; order.AddRange(o.A(d, "Order") ?? l); foreach (var (k, a) in parts) if (o.A(d, k) is { } x) a.AddRange(x); if (o.Nm(d, "BaseState") == "OFF") { var on = o.A(d, "ON") ?? []; parts["OFF"].AddRange(l.Where(x => !on.Contains(x))); } }
        foreach (var (k, a) in parts) if (a.Count > 0) def[k] = a; def["Order"] = order; top["OCGs"] = ocgs; top["D"] = def; o.Root["OCProperties"] = top;
    }
    static object? Raw(this Doc _, Dict d, string k) => d.Raw(k);
    /// <summary>The form is built again from the boxes that are really on the pages.</summary>
    static void Form(Doc o, List<Doc> src, Dictionary<Doc, Importer> imp, Dictionary<int, Doc> owner, bool single)
    {
        var keep = new HashSet<int>(); var kidsOf = new Dictionary<int, HashSet<int>>(); var roots = new List<int>(); Ref? Own(object? v) { for (int i = 0; v is Ref r && i < 20; i++) { if (o.Objs.GetValueOrDefault(r.N) is Ref q) v = q; else return r; } return null; }
        foreach (var (_, p) in o.PageList())
        {
            if (o.A(p, "Annots") is not { } an) continue; for (int i = 0; i < an.Count; i++) { if (o.D(an[i]) is not { } d || o.Nm(d, "Subtype") != "Widget") continue; if (Own(an[i]) is not { } r) an[i] = r = o.Add(d); int at = r.N; keep.Add(at); for (int k = 0; k < 40; k++) { if (o.Of(new Ref(at, 0)) is not Dict f || Own(f.Raw("Parent")) is not { } up || o.D(up) == null) break; if (!kidsOf.TryGetValue(up.N, out var s)) kidsOf[up.N] = s = []; s.Add(at); at = up.N; } if (!roots.Contains(at)) roots.Add(at); }
        }
        foreach (var (n, s) in kidsOf) if (o.Of(new Ref(n, 0)) is Dict f) f["Kids"] = new Arr((o.A(f, "Kids") ?? []).Where(x => Own(x) is { } r && s.Remove(r.N)).Concat(s.ToArray().Select(x => (object?)new Ref(x, 0))));
        if (roots.Count == 0) return; Dict af = [], dr = []; var names = new HashSet<string>(); bool need = false; object? da = null; long sig = 0;
        foreach (var d in src)
        {
            if (d.Sub(d.Root, "AcroForm") is not { } f) continue; need |= d.Get(f, "NeedAppearances") is true; da ??= f.Raw("DA"); sig |= d.Int(f, "SigFlags");
            if (o.D(imp[d].Copy(f.Raw("DR"))) is { } r) foreach (var (k, v) in r) { if (o.D(v) is not { } vd) { dr.TryAdd(k, v); continue; } if (o.D(dr.Raw(k)) is not { } have) dr[k] = have = []; foreach (var (q, x) in vd) have.TryAdd(q, x); }
            if (single) foreach (var k in new[] { "XFA", "CO", "Q" }) if (imp[d].Copy(f.Raw(k)) is { } v) af[k] = v;
        }
        foreach (var n in roots) { var f = (Dict)o.Of(new Ref(n, 0))!; var t = o.Text(f, "T"); if (t == "") continue; var u = t; for (int k = 2; !names.Add(u); k++) u = t + "+" + k; if (u != t) f["T"] = Str.Of(u); }
        af["Fields"] = new Arr(roots.Select(n => (object?)new Ref(n, 0))); if (dr.Count > 0) af["DR"] = dr; if (da is Str ds) af["DA"] = new Str(ds.B); if (need) af["NeedAppearances"] = true; if (sig != 0) af["SigFlags"] = sig; o.Root["AcroForm"] = o.Add(af);
    }

    // ================================================================ what is hidden
    static readonly HashSet<string> Risky = ["JavaScript", "Launch", "SubmitForm", "ImportData", "GoToR", "GoToE", "Rendition", "RichMediaExecute"];
    static bool IsJpeg(Doc o, Dict d) => o.Get(d, "Filter") switch { Name { V: "DCTDecode" } => true, Arr { Count: 1 } a => o.Of(a[0]) is Name { V: "DCTDecode" }, _ => false };
    static object? Deep(Doc o, Dict? d, string k) { for (int i = 0; d != null && i < 40; i++) { if (o.Get(d, k) is { } v) return v; d = o.Sub(d, "Parent"); } return null; } // values that a form field takes from its parent
    static string Say(object? v) => v switch { Str s => s.Text, Name n => n.V, _ => "" };
    static string Cut(string s, int n) => s.Length > n ? s[..n] : s;

    public static Report Inspect(Doc o)
    {
        var r = new Report { Id = o.Trailer.ContainsKey("ID"), Bookmarks = o.Root.ContainsKey("Outlines") }; if (o.Sub(o.Trailer, "Info") is { } info) foreach (var (k, v) in info) { var s = Say(o.Of(v)); if (!string.IsNullOrWhiteSpace(s)) r.Info[k] = Cut(s, 200); }
        var seen = new HashSet<string>(); void Url(string u) { if (u != "" && r.Links.Count < 200 && !r.Links.Contains(u = Cut(u, 300))) r.Links.Add(u); }
        o.Every((d, own) =>
        {
            string type = o.Nm(d, "Type"), S = o.Nm(d, "S");
            if (type == "Metadata" && own is PdfStream m) { var x = Encoding.UTF8.GetString(o.Data(m) ?? []); if (Regex.IsMatch(x, "<x:xmpmeta|<rdf:RDF")) r.HasXmp = true; foreach (Match q in Regex.Matches(x, @"<(xmp:CreatorTool|pdf:Producer|xmpMM:DocumentID|xmpMM:InstanceID|photoshop:\w+|stEvt:softwareAgent|xmp:MetadataDate)>([^<]{1,160})<")) if (r.Xmp.Count < 30 && seen.Add(q.Value)) r.Xmp.Add((q.Groups[1].Value, q.Groups[2].Value)); }
            if (type == "Filespec" || (d.ContainsKey("EF") && type == "")) { var f = o.Text(d, "UF"); if (f == "") f = o.Text(d, "F"); if (f == "") f = "?"; if (!r.Files.Contains(f)) r.Files.Add(f); }
            if (S == "JavaScript") r.Scripts++; else if (Risky.Contains(S)) r.Actions++; if (S == "URI") Url(o.Text(d, "URI")); if (type == "OCG") r.Layers++; if (d.ContainsKey("ByteRange")) r.Signatures++;
            if (o.Nm(d, "Subtype") == "Image" && own is PdfStream p) { r.Photos++; if (IsJpeg(o, d)) { var e = Core.Exif(p.Raw.Span); if (e.Any) r.Exif++; if (e.Gps) r.Gps++; if (e.Camera != "" && !r.Cameras.Contains(e.Camera)) r.Cameras.Add(e.Camera); } }
        });
        var pages = o.PageList(); r.Pages = pages.Count;
        foreach (var (_, p) in pages) foreach (var x in o.A(p, "Annots") ?? []) if (o.D(x) is { } d) { var sub = o.Nm(d, "Subtype"); if (sub == "Link") Url(o.Text(o.Sub(d, "A"), "URI")); else if (sub == "Widget") { r.Fields++; if (Say(Deep(o, d, "V")) is not ("" or "Off")) r.Filled++; } else if (sub != "Popup") { r.Comments++; var who = o.Text(d, "T"); if (who != "" && !r.Authors.Contains(who)) r.Authors.Add(who); } }
        r.HiddenLayers = o.A(o.Sub(o.Sub(o.Root, "OCProperties"), "D"), "OFF")?.Count ?? 0; return r;
    }

    static void Clean(Doc o, CleanOpts c)
    {
        var cat = o.Root; bool Bad(object? a) { if (o.D(a) is not { } d) return false; if (Risky.Contains(o.Nm(d, "S"))) return true; d.Remove("Next"); return false; }
        if (c.Info) { o.Trailer.Remove("Info"); o.Trailer.Remove("ID"); cat.Remove("SpiderInfo"); foreach (var (n, x) in o.Objs.ToArray()) if (o.Nm(x as Dict ?? (x as PdfStream)?.D, "Type") == "Metadata") o.Objs[n] = null; o.Every((d, _) => { d.Remove("Metadata"); if (d.Remove("PieceInfo")) d.Remove("LastModified"); }); }
        var names = o.Sub(cat, "Names");
        if (c.Js) { names?.Remove("JavaScript"); if (Bad(cat.Raw("OpenAction"))) cat.Remove("OpenAction"); if (o.Sub(cat, "AcroForm") is { } af) { af.Remove("XFA"); af.Remove("CO"); } o.Every((d, _) => { d.Remove("AA"); if (d.ContainsKey("A") && Bad(d.Raw("A"))) d.Remove("A"); }); }
        if (c.Files) { names?.Remove("EmbeddedFiles"); cat.Remove("Collection"); o.Every((d, _) => d.Remove("AF")); }
        if (c.Exif) foreach (var x in o.Objs.Values.ToArray()) if (x is PdfStream s && IsJpeg(o, s.D)) s.Raw = Core.CleanJpeg(s.Raw);
        foreach (var (_, p) in o.PageList())
        {
            if (c.Info) p.Remove("Thumb"); if (o.A(p, "Annots") is not { } an) continue; var keep = new Arr();
            foreach (var x in an)
            {
                if (o.D(x) is not { } d) continue; var sub = o.Nm(d, "Subtype"); bool web = sub == "Link" && o.Nm(o.Sub(d, "A"), "S") == "URI"; d.Remove("Popup"); if (sub == "Popup") continue; // these windows point to the original comment, with its author; readers make their own
                if ((c.Files && sub == "FileAttachment") || (c.Links && web) || (c.Comments && sub is not ("Link" or "Widget"))) continue; if (c.Info) { if (sub != "Widget") d.Remove("T"); d.Remove("M"); d.Remove("CreationDate"); d.Remove("NM"); } keep.Add(x);
            }
            if (keep.Count > 0) p["Annots"] = keep; else p.Remove("Annots");
        }
    }

    // ================================================================ drawing
    static readonly Dictionary<string, string[]> Faces = new() { ["sans"] = ["Helvetica", "Helvetica-Bold"], ["serif"] = ["Times-Roman", "Times-Bold"], ["mono"] = ["Courier", "Courier-Bold"] };
    public static double TextWidth(string s, string font, bool bold, double size) => s.Sum(c => PdfFont.StdWidth(font, bold, false, c.ToString())) * size / 1000;
    sealed class Painter(Doc o, Dictionary<string, byte[]> assets)
    {
        readonly Dictionary<string, Ref> _made = [];
        Ref Once(string k, Func<object> f) => _made.TryGetValue(k, out var r) ? r : _made[k] = o.Add(f());
        readonly Dictionary<string, (Ref r, int w, int h)> _pics = [];
        public (Ref r, int w, int h) Picture(string key, Func<(PdfStream s, int w, int h)> f) { if (!_pics.TryGetValue(key, out var p)) { var (s, w, h) = f(); _pics[key] = p = (o.Add(s), w, h); } return p; }
        public (PdfStream, int, int) FromFile(ReadOnlyMemory<byte> b)
        {
            if (b.Length > 3 && b.Span[0] == 0xFF && b.Span[1] == 0xD8 && Core.Exif(b.Span).Orientation == 1)
            {
                var c = Core.CleanJpeg(b); var s = c.Span; int i = 2; while (i + 9 < s.Length && s[i] == 0xFF) { int m = s[i + 1], n = (s[i + 2] << 8) | s[i + 3]; if (m == 0xFF) { i++; continue; } if (m is >= 0xC0 and <= 0xCF and not (0xC4 or 0xC8 or 0xCC)) { int h = (s[i + 5] << 8) | s[i + 6], w = (s[i + 7] << 8) | s[i + 8], k = s[i + 9]; if (s[i + 4] != 8 || w == 0 || h == 0 || k is not (1 or 3 or 4)) break; var d = Head(w, h, k == 1 ? "DeviceGray" : k == 3 ? "DeviceRGB" : "DeviceCMYK"); d["Filter"] = N("DCTDecode"); if (k == 4) d["Decode"] = Arr.Nums(1, 0, 1, 0, 1, 0, 1, 0); return (new PdfStream(d, c), w, h); } i += 2 + n; }
            }
            return FromPixels(Sys.Decode(b) ?? throw new PdfFail("picture"));
        }
        static Dict Head(int w, int h, string cs) => new() { ["Type"] = N("XObject"), ["Subtype"] = N("Image"), ["Width"] = (long)w, ["Height"] = (long)h, ["ColorSpace"] = N(cs), ["BitsPerComponent"] = 8L };
        public (PdfStream, int, int) FromPixels(Pixels p)
        {
            var c = new byte[p.W * p.H * 3]; var a = new byte[p.W * p.H]; bool clear = false; for (int i = 0; i < a.Length; i++) { c[i * 3] = p.Rgba[i * 4]; c[i * 3 + 1] = p.Rgba[i * 4 + 1]; c[i * 3 + 2] = p.Rgba[i * 4 + 2]; if ((a[i] = p.Rgba[i * 4 + 3]) != 255) clear = true; }
            var d = Head(p.W, p.H, "DeviceRGB"); if (clear) d["SMask"] = o.Add(Doc.Pack(Head(p.W, p.H, "DeviceGray"), a)); return (Doc.Pack(d, c), p.W, p.H);
        }

        /// <summary>Adds drawings over a page without touching what is already there.</summary>
        public void Page(Dict page, IEnumerable<Item> items)
        {
            var (ax, ay, _, ah) = o.Area(page); var res = new Dict(o.Sub(page, "Resources") ?? []); var kinds = new Dictionary<string, Dict>(); var b = new StringBuilder(); var names = new Dictionary<int, string>(); var links = new Arr();
            string Use(string kind, Ref r) { if (names.TryGetValue(r.N, out var n)) return "/" + n; if (!kinds.TryGetValue(kind, out var d)) kinds[kind] = d = new Dict(o.Sub(res, kind) ?? []); n = "VPs" + Core.Uid(); names[r.N] = n; d[n] = r; return "/" + n; }
            string Gs(double op, string bm = "") => op >= 1 && bm == "" ? "" : Use("ExtGState", Once($"gs{op}{bm}", () => { var g = new Dict { ["Type"] = N("ExtGState"), ["ca"] = op, ["CA"] = op }; if (bm != "") g["BM"] = N(bm); return g; })) + " gs ";
            foreach (var it in items)
            {
                double cs = Cos(-it.A), sn = Sin(-it.A), cx = ax + it.X, cy = ay + ah - it.Y; (double x, double y) At(double lx, double ly) => (cx + lx * cs + ly * sn, cy + lx * sn - ly * cs); string P(double lx, double ly) { var (x, y) = At(lx, ly); return $"{Put.Num(x)} {Put.Num(y)}"; }
                string Mat(double lx, double ly, double w = 1, double h = 1) => $"{Put.Num(cs * w)} {Put.Num(sn * w)} {Put.Num(-sn * h)} {Put.Num(cs * h)} {P(lx, ly)}"; void Pic(Ref r) => b.Append($"q {Gs(it.Op)}{Mat(-it.W / 2, it.H / 2, it.W, it.H)} cm {Use("XObject", r)} Do Q\n");
                switch (it.T)
                {
                    case "text":
                    {
                        var rows = it.Text.Replace("\r", "").Split('\n'); if (!rows.All(PdfFont.Latin)) { var key = $"t{it.Text}|{it.Size}|{it.Font}|{it.Bold}|{it.Color}|{it.Align}|{it.W}"; Pic(Picture(key, () => FromPixels(Sys.Text(it, Math.Min(6, Math.Max(2, 1800 / Math.Max(it.W, it.H)))))).r); break; } // letters outside the standard fonts: a sharp picture
                        var face = Faces.GetValueOrDefault(it.Font, Faces["sans"])[it.Bold ? 1 : 0]; var f = Once("f" + face, () => PageText.StdFont(face)); b.Append($"q {Gs(it.Op)}{Rgb(it.Color)} rg BT {Use("Font", f)} {Put.Num(it.Size)} Tf ");
                        for (int k = 0; k < rows.Length; k++) { if (rows[k] == "") continue; double w = TextWidth(rows[k], it.Font, it.Bold, it.Size), x = it.Align == "right" ? it.W / 2 - w : it.Align == "center" ? -w / 2 : -it.W / 2; b.Append($"{Mat(x, -it.H / 2 + k * it.Size * 1.2 + it.Size * 0.95)} Tm <{Convert.ToHexStringLower(PdfFont.WinAnsi(rows[k]))}> Tj "); } b.Append("ET Q\n"); break;
                    }
                    case "image": if (assets.TryGetValue(it.Img, out var file)) Pic(Picture("i" + it.Img, () => FromFile(file)).r); break;
                    case "mark": b.Append($"q {Gs(1, "Multiply")}{Rgb(it.Color == "" ? "#ffe04d" : it.Color)} rg {P(-it.W / 2, -it.H / 2)} m {P(it.W / 2, -it.H / 2)} l {P(it.W / 2, it.H / 2)} l {P(-it.W / 2, it.H / 2)} l h f Q\n"); break;
                    case "link": { var url = Core.Link(it.Url); if (url == "") break; var c = new[] { At(-it.W / 2, -it.H / 2), At(it.W / 2, -it.H / 2), At(it.W / 2, it.H / 2), At(-it.W / 2, it.H / 2) }; links.Add(o.Add(new Dict { ["Type"] = N("Annot"), ["Subtype"] = N("Link"), ["Rect"] = Arr.Nums(c.Min(v => v.x), c.Min(v => v.y), c.Max(v => v.x), c.Max(v => v.y)), ["Border"] = Arr.Nums(0, 0, 0), ["F"] = 4L, ["A"] = new Dict { ["Type"] = N("Action"), ["S"] = N("URI"), ["URI"] = Str.Of(url) } })); break; }
                    case "rect" or "oval" or "line" or "arrow" or "pen":
                        b.Append($"q {Rgb(it.Color)} RG {Put.Num(it.Line > 0 ? it.Line : 2)} w {(it.T is "rect" or "oval" ? 0 : 1)} J {(it.T == "rect" ? 0 : 1)} j\n"); (double x, double y) at = (0, 0);
                        foreach (var (k, p) in Core.Shape(it)) { switch (k) { case 'M': b.Append(P(p[0], p[1])).Append(" m "); break; case 'L': b.Append(P(p[0], p[1])).Append(" l "); break; case 'C': b.Append($"{P(p[0], p[1])} {P(p[2], p[3])} {P(p[4], p[5])} c "); break; case 'Q': b.Append($"{P(at.x + 2 * (p[0] - at.x) / 3, at.y + 2 * (p[1] - at.y) / 3)} {P(p[2] + 2 * (p[0] - p[2]) / 3, p[3] + 2 * (p[1] - p[3]) / 3)} {P(p[2], p[3])} c "); break; case 'Z': b.Append("h "); break; } if (p.Length > 1) at = (p[^2], p[^1]); }
                        b.Append("\nS\nQ\n"); break;
                }
            }
            if (links.Count > 0) page["Annots"] = new Arr((o.A(page, "Annots") ?? []).Concat(links)); if (b.Length == 0) return; foreach (var (k, d) in kinds) res[k] = d; page["Resources"] = res; Over(o, page, b.ToString());
        }
    }
    /// <summary>Instructions added after the ones of the page, with the graphics as they were at the start.</summary>
    static void Over(Doc o, Dict page, string s)
    {
        var (open, under) = PageText.Balance(o.Content(page)); Ref S(string x) => o.Add(Doc.Pack([], Encoding.Latin1.GetBytes(x))); var l = new Arr { S(string.Concat(Enumerable.Repeat("q ", under + 1)) + "\n") };
        if (o.Of(page.Raw("Contents")) is Arr a) l.AddRange(a); else if (page.Raw("Contents") is { } c && o.Of(c) != null) l.Add(c); l.Add(S("\n" + string.Concat(Enumerable.Repeat("Q ", open + 1)) + "\n" + s)); page["Contents"] = l;
    }

    // ================================================================ forms and comments become plain page
    static void Flatten(Doc o)
    {
        var form = o.Sub(o.Root, "AcroForm"); bool need = o.Get(form, "NeedAppearances") is true; var paint = new Painter(o, []);
        foreach (var (_, p) in o.PageList())
        {
            if (o.A(p, "Annots") is not { } an) continue; var keep = new Arr(); var b = new StringBuilder(); var res = new Dict(o.Sub(p, "Resources") ?? []); var xo = new Dict(o.Sub(res, "XObject") ?? []);
            foreach (var x in an)
            {
                if (o.D(x) is not { } d) continue; var sub = o.Nm(d, "Subtype"); if (sub == "Popup") continue; if (sub == "Link") { keep.Add(x); continue; } bool w = sub == "Widget"; long fl = o.Int(d, "F"); if ((fl & (2 | 32)) != 0) { if (!w) keep.Add(x); continue; }
                var ap = o.Get(o.Sub(d, "AP"), "N"); object? raw = o.Sub(d, "AP")?.Raw("N"); if (ap is Dict states) { var k = o.Nm(d, "AS"); if (k == "") k = Say(Deep(o, d, "V")); raw = states.Raw(k); ap = o.Of(raw); }
                if (w && Say(Deep(o, d, "FT")) is "Tx" or "Ch" && (need || ap is not PdfStream) && Field(o, form, d, paint) is { } made) { raw = made; ap = o.Of(made); } if (ap is not PdfStream s) { if (!w) keep.Add(x); continue; }
                if (o.Nums(d.Raw("Rect"), 4) is not { } r || o.Nums(s.D.Raw("BBox"), 4) is not { } bb) continue; var m = o.Nums(s.D.Raw("Matrix"), 6) ?? [1, 0, 0, 1, 0, 0]; if (raw is not Ref rf) rf = o.Add(s);
                var pt = new[] { (bb[0], bb[1]), (bb[2], bb[1]), (bb[2], bb[3]), (bb[0], bb[3]) }.Select(q => (x: q.Item1 * m[0] + q.Item2 * m[2] + m[4], y: q.Item1 * m[1] + q.Item2 * m[3] + m[5])).ToArray(); double x0 = pt.Min(q => q.x), x1 = pt.Max(q => q.x), y0 = pt.Min(q => q.y), y1 = pt.Max(q => q.y); if (x1 - x0 <= 0 || y1 - y0 <= 0) continue;
                double rx = Math.Min(r[0], r[2]), ry = Math.Min(r[1], r[3]), sx = Math.Abs(r[2] - r[0]) / (x1 - x0), sy = Math.Abs(r[3] - r[1]) / (y1 - y0); s.D["Type"] = N("XObject"); s.D["Subtype"] = N("Form"); s.D.TryAdd("Resources", new Dict(o.Sub(form, "DR") ?? [])); var n = "VPa" + Core.Uid(); xo[n] = rf; b.Append($"q {Put.Num(sx)} 0 0 {Put.Num(sy)} {Put.Num(rx - x0 * sx)} {Put.Num(ry - y0 * sy)} cm /{n} Do Q\n");
            }
            if (keep.Count > 0) p["Annots"] = keep; else p.Remove("Annots"); if (b.Length > 0) { res["XObject"] = xo; p["Resources"] = res; Over(o, p, b.ToString()); }
        }
        o.Root.Remove("AcroForm");
    }
    /// <summary>The look of a text box whose program left it to the reader.</summary>
    static Ref? Field(Doc o, Dict? form, Dict d, Painter paint)
    {
        var v = Deep(o, d, "V"); var text = v is Arr l ? string.Join("\n", l.Select(x => Say(o.Of(x)))) : v is PdfStream vs ? Encoding.UTF8.GetString(o.Data(vs) ?? []) : Say(v); if (text == "" || o.Nums(d.Raw("Rect"), 4) is not { } r) return null; long ff = Deep(o, d, "Ff") is long q ? q : 0; if ((ff & 8192) != 0) text = new string('*', text.Length); bool many = (ff & 4096) != 0 && Say(Deep(o, d, "FT")) == "Tx";
        double w = Math.Abs(r[2] - r[0]), h = Math.Abs(r[3] - r[1]); var da = Say(Deep(o, d, "DA")); if (da == "") da = o.Text(form, "DA"); double size = 0; var col = "0 g"; var m = Regex.Match(da, @"/([^\s/]+)\s+(-?[\d.]+)\s+Tf"); if (m.Success) double.TryParse(m.Groups[2].Value, NumberStyles.Float, CultureInfo.InvariantCulture, out size); m = Regex.Match(da, @"(?:[\d.]+\s+){1,4}(?:g|rg|k)\b"); if (m.Success) col = m.Value;
        text = text.Replace("\r\n", "\n").Replace('\r', '\n'); if (!many) text = text.Replace('\n', ' '); if (size <= 0) { size = many ? Math.Min(12, h * 0.7) : Math.Clamp(h * 0.68, 4, 12); if (!many) while (size > 4 && TextWidth(text, "sans", false, size) > w - 4) size -= 0.5; } var res = new Dict(); var b = new StringBuilder("/Tx BMC q "); var rows = new List<string>();
        foreach (var para in text.Split('\n')) { if (!many) { rows.Add(para); continue; } var cur = ""; foreach (var word in para.Split(' ')) { var t = cur == "" ? word : cur + " " + word; if (cur != "" && TextWidth(t, "sans", false, size) > w - 4) { rows.Add(cur); cur = word; } else cur = t; } rows.Add(cur); }
        b.Append($"1 1 {Put.Num(Math.Max(0, w - 2))} {Put.Num(Math.Max(0, h - 2))} re W n "); long al = Deep(o, d, "Q") is long qa ? qa : o.Int(form, "Q");
        if (rows.All(PdfFont.Latin))
        {
            res["Font"] = new Dict { ["VPt"] = PageText.StdFont("Helvetica") }; b.Append($"BT {col} /VPt {Put.Num(size)} Tf "); double y = many ? h - 2 - size * 0.95 : (h - size) / 2 + size * 0.22, px = 0, py = 0;
            foreach (var row in rows) { double tw = TextWidth(row, "sans", false, size), x = al == 1 ? (w - tw) / 2 : al == 2 ? w - 2 - tw : 2; b.Append($"{Put.Num(x - px)} {Put.Num(y - py)} Td <{Convert.ToHexStringLower(PdfFont.WinAnsi(row))}> Tj "); px = x; py = y; y -= size * 1.2; } b.Append("ET ");
        }
        else { var it = new Item { Text = string.Join("\n", rows), Size = size, W = w - 4, H = Math.Max(1, h - 2), Align = al == 1 ? "center" : al == 2 ? "right" : "left" }; var p = paint.Picture("f" + Core.Uid(), () => paint.FromPixels(Sys.Text(it, Math.Min(6, Math.Max(2, 1800 / Math.Max(it.W, it.H)))))).r; res["XObject"] = new Dict { ["VPi"] = p }; b.Append($"{Put.Num(it.W)} 0 0 {Put.Num(it.H)} 2 {Put.Num(many ? 1 : 1 - Math.Max(0, (h - size * 1.2) / 2))} cm /VPi Do "); }
        return o.Add(Doc.Pack(new Dict { ["Type"] = N("XObject"), ["Subtype"] = N("Form"), ["BBox"] = Arr.Nums(0, 0, w, h), ["Resources"] = res }, Encoding.Latin1.GetBytes(b + "Q EMC")));
    }

    // ================================================================ lighter pictures; one is replaced only when the new one is really lighter
    static int Channels(Doc o, Dict d) { var cs = o.Get(d, "ColorSpace"); if (cs is Name n) return n.V == "DeviceRGB" ? 3 : n.V == "DeviceGray" ? 1 : 0; if (cs is not Arr { Count: > 1 } a) return 0; return (o.Of(a[0]) as Name)?.V switch { "ICCBased" => (int)o.Int(o.D(a[1]), "N"), "CalRGB" => 3, "CalGray" => 1, _ => 0 }; }
    static void Shrink(Doc o, int dpi, double q, Action<int, int>? tell, CancellationToken stop)
    {
        double most = o.PageList().Max(p => { var a = o.Area(p.P); return Math.Max(a.w, a.h); }) / 72; int cap = (int)Math.Max(200, Math.Round(Math.Min(most, 40) * dpi)), done = 0; var list = o.Objs.Values.OfType<PdfStream>().Where(s => o.Nm(s.D, "Subtype") == "Image").ToList(); var masks = list.Select(s => o.Get(s.D, "SMask")).OfType<PdfStream>().ToHashSet();
        foreach (var s in list)
        {
            stop.ThrowIfCancellationRequested(); tell?.Invoke(done++, list.Count); var d = s.D; if (masks.Contains(s) || s.Raw.Length < 8000 || d.ContainsKey("Mask") || d.ContainsKey("Decode") || o.Get(d, "ImageMask") is true) continue; int n = Channels(o, d); if (n is not (1 or 3)) continue; Pixels? p;
            if (IsJpeg(o, d)) { try { p = Sys.Decode(Core.CleanJpeg(s.Raw), false); } catch (Exception e) when (e is not OutOfMemoryException) { continue; } }
            else
            {
                int w = (int)o.Int(d, "Width"), h = (int)o.Int(d, "Height"); if (o.Int(d, "BitsPerComponent") != 8 || w <= 0 || h <= 0 || (long)w * h > 200_000_000) continue; byte[]? b; try { b = o.Data(s); } catch (Exception e) when (e is PdfFail or InvalidDataException) { continue; } if (b == null || b.Length < (long)w * h * n) continue;
                var px = new byte[w * h * 4]; for (int i = 0; i < w * h; i++) { px[i * 4] = b[i * n]; px[i * 4 + 1] = b[i * n + (n == 3 ? 1 : 0)]; px[i * 4 + 2] = b[i * n + (n == 3 ? 2 : 0)]; px[i * 4 + 3] = 255; } p = new Pixels(w, h, px);
            }
            if (p == null) continue; double k = Math.Min(1, (double)cap / Math.Max(p.W, p.H)); p = p.Scale((int)Math.Round(p.W * k), (int)Math.Round(p.H * k)); var j = Sys.Jpeg(p, q); if (j.Length > s.Raw.Length * 0.92) continue;
            d.Remove("DecodeParms"); d.Remove("Metadata"); d["Filter"] = N("DCTDecode"); d["Width"] = (long)p.W; d["Height"] = (long)p.H; d["BitsPerComponent"] = 8L; if (n != 3) d["ColorSpace"] = N("DeviceRGB"); s.Raw = j;
        }
    }

    // ================================================================ same paper for all the pages, or several pages on one sheet
    public static readonly Dictionary<string, (double w, double h)> Paper = new() { ["a4"] = (595.28, 841.89), ["a5"] = (419.53, 595.28), ["a3"] = (841.89, 1190.55), ["letter"] = (612, 792), ["legal"] = (612, 1008) };
    static Doc Layout(Doc src, LayoutOpts o)
    {
        var outd = Doc.Blank(); var imp = new Importer(src, outd, []); var pages = src.PageList(); int n = Math.Max(1, o.Up); var (pw, ph) = Paper.GetValueOrDefault(o.Paper, Paper["a4"]); int cols = n == 2 ? 2 : (int)Math.Round(Math.Sqrt(n)), rows = n / cols; var refs = new List<Ref>();
        foreach (var set in pages.Chunk(n))
        {
            var dim = set.Select(p => { var a = src.Area(p.P); int r = src.Turn(p.P); return (a, r, w: Core.Flat(r) ? a.h : a.w, h: Core.Flat(r) ? a.w : a.h); }).ToArray(); bool wide = n == 2 ? dim[0].w <= dim[0].h : dim[0].w > dim[0].h; double W = wide ? ph : pw, H = wide ? pw : ph; int c = n == 2 && !wide ? 1 : cols, l = n == 2 && !wide ? 2 : rows; double gap = n > 1 ? 10 : o.Margin, cw = (W - gap * (c + 1)) / c, ch = (H - gap * (l + 1)) / l; var xo = new Dict(); var b = new StringBuilder();
            for (int k = 0; k < set.Length; k++)
            {
                var (a, r, w, h) = dim[k]; var body = src.Content(set[k].P); if (body.Length == 0) continue; double s = Math.Min(cw / w, ch / h), x = gap + k % c * (cw + gap) + (cw - w * s) / 2, y = H - gap - k / c * (ch + gap) - (ch + h * s) / 2; if (r is 90 or 180) y += h * s; if (r is 180 or 270) x += w * s;
                var d = new Dict { ["Type"] = N("XObject"), ["Subtype"] = N("Form"), ["BBox"] = Arr.Nums(a.x, a.y, a.x + a.w, a.y + a.h), ["Matrix"] = Arr.Nums(1, 0, 0, 1, -a.x, -a.y), ["Resources"] = imp.Copy(set[k].P.Raw("Resources")) ?? new Dict() }; if (imp.Copy(set[k].P.Raw("Group")) is { } g) d["Group"] = g; var name = "P" + k; xo[name] = outd.Add(Doc.Pack(d, body)); b.Append($"q {Put.Num(Cos(-r) * s)} {Put.Num(Sin(-r) * s)} {Put.Num(-Sin(-r) * s)} {Put.Num(Cos(-r) * s)} {Put.Num(x)} {Put.Num(y)} cm /{name} Do Q\n");
            }
            refs.Add(outd.Add(new Dict { ["Type"] = N("Page"), ["MediaBox"] = Arr.Nums(0, 0, W, H), ["Resources"] = new Dict { ["XObject"] = xo }, ["Contents"] = outd.Add(Doc.Pack([], Encoding.ASCII.GetBytes(b.ToString()))) }));
        }
        outd.SetPages(refs); Layers(outd, [src], new() { [src] = imp }); return outd;
    }

    // ================================================================ the whole job
    public static List<OutFile> Build(Job job, Action<string, int, int>? tell = null, CancellationToken stop = default)
    {
        var o = job.Opts; tell?.Invoke("pages", 0, 0); var list = new List<(Doc?, int, Func<Doc, Dict>?)>();
        foreach (var p in job.Pages)
        {
            if (p.S >= 0 && p.Img == null) { list.Add((job.Sources[p.S], p.N, null)); continue; }
            list.Add((null, 0, d => { var g = new Dict { ["Type"] = N("Page"), ["MediaBox"] = Arr.Nums(0, 0, p.W, p.H), ["Resources"] = new Dict() }; if (p.Img != null) { var im = d.Add(new Painter(d, []).FromFile(p.Img).Item1); g["Resources"] = new Dict { ["XObject"] = new Dict { ["Im"] = im } }; g["Contents"] = d.Add(Doc.Pack([], Encoding.ASCII.GetBytes($"q {Put.Num(p.W)} 0 0 {Put.Num(p.H)} 0 0 cm /Im Do Q"))); } return g; }));
        }
        var (doc, _) = Take(list, true); var all = doc.PageList(); int total = all.Count; if (total != job.Pages.Count) throw new PdfFail("damaged");
        for (int i = 0; i < total; i++) { stop.ThrowIfCancellationRequested(); var p = job.Pages[i]; int r = Core.Turn(doc.Turn(all[i].P) + p.Rot); if (r == 0) all[i].P.Remove("Rotate"); else all[i].P["Rotate"] = (long)r; if (p.Edits.Count > 0 && p.Img == null) PageText.Apply(doc, all[i].P, p.Edits); }
        if (o.Flatten) Flatten(doc); tell?.Invoke("write", 0, 0); Clean(doc, o.Clean); var paint = new Painter(doc, job.Assets);
        for (int i = 0; i < total; i++) { stop.ThrowIfCancellationRequested(); var a = doc.Area(all[i].P); var items = job.Pages[i].Items.Where(x => x.T != "hide").Concat(o.Marks == null ? [] : Core.MarksOf(o.Marks, i, total, a.w, a.h, doc.Turn(all[i].P), job.Vars)).ToList(); if (items.Count > 0) paint.Page(all[i].P, items); }
        if (o.Shrink is { } sh) Shrink(doc, sh.dpi, sh.q, (a, b) => tell?.Invoke("pictures", a, b), stop);

        Doc Part(List<int> l) => Take([.. l.Select(i => ((Doc?)doc, i, (Func<Doc, Dict>?)null))], false).doc; var sets = job.Groups ?? [("", [.. Enumerable.Range(0, total)])]; var files = new List<OutFile>();
        if (job.MaxBytes > 0) // sizes of the single pages, then groups that surely stay below
        {
            sets = []; List<int>? cur = null; double sum = 0; for (int i = 0; i < total; i++) { stop.ThrowIfCancellationRequested(); long s = Part([i]).Save().LongLength; if (cur == null || sum + s > job.MaxBytes * 0.98) { sets.Add(("", cur = [])); sum = 0; } cur.Add(i); sum += s; }
        }
        for (int g = 0; g < sets.Count; g++)
        {
            stop.ThrowIfCancellationRequested(); tell?.Invoke("save", g, sets.Count); var (name, l) = sets[g]; bool full = l.Count == total && l.Select((v, i) => v == i).All(x => x); var d = full ? doc : Part(l); if (o.Layout != null) d = Layout(d, o.Layout); byte[] b;
            if (o.Lock is { } k)
            {
                bool limited = !k.Print || !k.Copy || !k.Edit; var owner = k.Owner != "" ? k.Owner : limited ? Core.Uid() + Core.Uid() : k.Open; b = d.Save(o.Pack, Crypt.Create(k.Open, owner, k.Print, k.Copy, k.Edit));
                if (Doc.Load(b, k.Open).PageList().Count != d.PageList().Count) throw new PdfFail("lock"); bool refused = false; try { Doc.Load(b); } catch (PdfFail e) when (e.Code == "password") { refused = true; } if (!refused) throw new PdfFail("lock"); // opened again with the password, refused without it
            }
            else b = d.Save(o.Pack); files.Add(new OutFile(name, l, b));
        }
        return files;
    }

    /// <summary>One page on its own, with the changes made to its text.</summary>
    public static Doc Single(Doc src, int n, IEnumerable<TextEdit> edits) { var d = Take([(src, n, null)], true).doc; PageText.Apply(d, d.PageList()[0].P, edits); return d; }

    /// <summary>A copy to be drawn on the screen: boxes of forms and comments are already part of the page.</summary>
    public static byte[] View(Doc src) { var d = Take([.. src.PageList().Select((_, i) => ((Doc?)src, i, (Func<Doc, Dict>?)null))], true).doc; Flatten(d); return d.Save(); }

    /// <summary>Pictures become one page each.</summary>
    public static Doc Pictures(IEnumerable<byte[]> list)
    {
        var d = Doc.Blank(); var own = new Painter(d, []); var refs = new List<Ref>();
        foreach (var b in list) { var (s, pw, ph) = own.FromFile(b); int most = Math.Max(pw, ph); double k = Math.Min(1, 1190.0 / most) * (most < 400 ? 1 : 0.75), w = Math.Max(20, pw * k), h = Math.Max(20, ph * k); refs.Add(d.Add(new Dict { ["Type"] = N("Page"), ["MediaBox"] = Arr.Nums(0, 0, w, h), ["Resources"] = new Dict { ["XObject"] = new Dict { ["Im"] = d.Add(s) } }, ["Contents"] = d.Add(Doc.Pack([], Encoding.ASCII.GetBytes($"q {Put.Num(w)} 0 0 {Put.Num(h)} 0 0 cm /Im Do Q"))) })); }
        d.SetPages(refs); return d;
    }

    public static byte[] Zip(IEnumerable<(string name, byte[] data)> files)
    {
        var m = new MemoryStream(); var used = new HashSet<string>(StringComparer.OrdinalIgnoreCase); using (var z = new ZipArchive(m, ZipArchiveMode.Create, true, Encoding.UTF8)) foreach (var (name, data) in files) { var n = name; for (int k = 2; !used.Add(n); k++) n = $"{Path.GetFileNameWithoutExtension(name)} ({k}){Path.GetExtension(name)}"; var e = z.CreateEntry(n, Path.GetExtension(n) is ".txt" ? CompressionLevel.Optimal : CompressionLevel.NoCompression); e.LastWriteTime = new DateTimeOffset(1980, 1, 1, 0, 0, 0, TimeSpan.Zero); using var s = e.Open(); s.Write(data); } return m.ToArray();
    }
}
