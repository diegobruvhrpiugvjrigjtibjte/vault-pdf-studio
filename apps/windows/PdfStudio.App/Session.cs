using System.Globalization;
using System.IO;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using System.Windows.Media.Imaging;
using VaultKit;
using static VaultKit.Say;

namespace PdfStudio;

/// <summary>A page of the work: from which file, how it is turned, what was added to it.</summary>
public sealed class Pg { public string Id = Core.Uid(); public int S, N, R0, Rot; public double W, H; public List<Item> Items = []; public List<string> Edits = []; public bool Flat; public int Total => Core.Turn(R0 + Rot); public (double w, double h) Dims => Core.Flat(Total) ? (H, W) : (W, H); public bool Hides => Items.Any(x => x.T == "hide"); public string Ver => Edits.Count > 0 ? $"{S}:{N}:{string.Join('.', Edits)}" : $"{S}:{N}"; }
public sealed class LockSet { public bool On, Print = true, Copy = true, Edit = true; public string Open = ""; }
public sealed class Opts { public Marks Marks = new(); public CleanOpts Clean = new(); public bool Flatten, Flat, Small, Gray; public string Pack = "none", Paper = ""; public LockSet Lock = new(); public int Up = 1; public double Margin; }
public sealed class State { public string Name = ""; public List<Pg> Pages = []; public Opts Opts = new(); }
public sealed class Source { public string Name = "", Tag = "", Had = ""; public Doc Doc = null!; public Paper Paper = null!; public long Size; public int Count, Old; public bool Locked, Picture, Failed; public Report? Report; }
public sealed record Asset(byte[] Bytes, BitmapSource Look);
/// <summary>A piece of text with its place, from the top left corner of the page before it is turned.</summary>
public sealed record Bit(int At, string S, double X, double Y, double W, double H, double Ang, List<(int at, double x0, double x1)> Letters);

/// <summary>Everything that is open. Nothing is written on the disk until one saves.</summary>
public sealed class Session
{
    static readonly JsonSerializerOptions Json = new() { IncludeFields = true, IgnoreReadOnlyProperties = true };
    static readonly string[] Tags = ["#1f5eff", "#0f7b4f", "#b45309", "#a21caf", "#0e7490", "#be123c", "#4d7c0f", "#6d28d9"];
    public State S = new(); public readonly List<Source> Src = []; public readonly Dictionary<string, Asset> Assets = []; public HashSet<string> Sel = []; public int Cur; public string? Anchor; public bool Dirty;
    readonly List<byte[]> _past = [], _future = []; public (byte[] key, byte[] bytes)? Built; readonly Dictionary<string, TextEdit> _edits = [];
    /// <summary>One thread owns the documents, another draws the pages.</summary>
    public readonly Lane Heavy = new("documents"), Light = new("pages", true);
    public event Action? Changed;

    // ---------------------------------------------------------------- undo
    byte[] Snap() => JsonSerializer.SerializeToUtf8Bytes(S, Json);
    public bool CanUndo => _past.Count > 1; public bool CanRedo => _future.Count > 0;
    public void Commit() { var s = Snap(); if (_past.Count > 0 && s.AsSpan().SequenceEqual(_past[^1])) return; _past.Add(s); if (_past.Count > 80) _past.RemoveAt(0); _future.Clear(); Dirty = true; Built = null; Changed?.Invoke(); }
    void Restore(byte[] b) { S = JsonSerializer.Deserialize<State>(b, Json)!; var ids = S.Pages.Select(p => p.Id).ToHashSet(); Sel.IntersectWith(ids); Cur = Math.Clamp(Cur, 0, Math.Max(0, S.Pages.Count - 1)); Built = null; Dirty = true; }
    public bool Undo() { if (!CanUndo) return false; _future.Add(_past[^1]); _past.RemoveAt(_past.Count - 1); Restore(_past[^1]); return true; }
    public bool Redo() { if (!CanRedo) return false; _past.Add(_future[^1]); _future.RemoveAt(_future.Count - 1); Restore(_past[^1]); return true; }
    public Pg? Page => Cur < S.Pages.Count ? S.Pages[Cur] : null; public List<Pg> Chosen => [.. S.Pages.Where(p => Sel.Contains(p.Id))];
    public List<int> Files => [.. S.Pages.Select(p => p.S).Where(s => s >= 0).Distinct()];
    public Dictionary<string, string> Vars => new() { ["date"] = DateTime.Now.ToString("dd/MM/yyyy", CultureInfo.InvariantCulture), ["file"] = S.Name };
    public List<Item> MarksOf(Pg p, int i) => Core.MarksOf(S.Opts.Marks, i, S.Pages.Count, p.W, p.H, p.Total, Vars);

    // ---------------------------------------------------------------- opening
    static bool IsPdf(byte[] b) => b.AsSpan(0, Math.Min(1024, b.Length)).IndexOf("%PDF-"u8) >= 0;
    /// <summary>JPEG stays as it is, without its hidden data; the others are drawn again.</summary>
    static byte[] Picture(byte[] b)
    {
        bool jpg = b.Length > 2 && b[0] == 0xFF && b[1] == 0xD8; var p = Engine.Sys.Decode(b) ?? throw new PdfFail("damaged"); if (jpg && Core.Exif(b).Orientation == 1 && b.Length < 40_000_000) return Core.CleanJpeg(b).ToArray();
        double k = Math.Min(1, 6000.0 / Math.Max(p.W, p.H)); if (k < 1) p = p.Scale((int)Math.Round(p.W * k), (int)Math.Round(p.H * k)); return jpg ? Engine.Sys.Jpeg(p, 0.93) : Engine.Sys.Png(p);
    }
    /// <summary>Reads a file and puts its pages in place. PdfFail "password" when it needs one.</summary>
    public Task<Source> Add(string path, string password, int? at = null) { var info = new FileInfo(path); if (info.Length > Core.MaxBytes) throw new PdfFail("memory"); return Add(info.Name, () => File.ReadAllBytes(path), password, at); }
    public Task<Source> AddBytes(string name, byte[] data, string password) => Add(name, () => data, password, null);
    async Task<Source> Add(string name, Func<byte[]> read, string password, int? at)
    {
        int have = S.Pages.Count;
        var (s, pages) = await Heavy.Run(() =>
        {
            var raw = read(); var src = new Source { Name = name, Size = raw.Length }; if (IsPdf(raw)) { src.Doc = Engine.Open(raw, password); src.Locked = src.Doc.Locked; src.Old = src.Doc.Old; } else { src.Picture = true; var x = raw.Length > 2 && raw[0] == 0xFF ? Core.Exif(raw) : new(); src.Had = x.Gps ? "gps" : x.Any || x.Camera != "" ? "exif" : ""; src.Doc = Engine.Open(Engine.Pictures([Picture(raw)]).Save()); }
            var list = src.Doc.PageList(); if (list.Count == 0) throw new PdfFail("damaged"); if (have + list.Count > Core.MaxPages) throw new PdfFail("memory"); src.Count = list.Count; src.Paper = new Paper(Engine.View(src.Doc));
            var l = new List<Pg>(); for (int n = 0; n < list.Count; n++) { var a = src.Doc.Area(list[n].P); l.Add(new Pg { N = n, R0 = src.Doc.Turn(list[n].P), W = a.w, H = a.h }); } return (src, l);
        });
        int id = Src.Count; s.Tag = Tags[id % Tags.Length]; Src.Add(s); foreach (var p in pages) p.S = id; S.Pages.InsertRange(Math.Min(at ?? S.Pages.Count, S.Pages.Count), pages); if (S.Name == "") S.Name = Core.FileName(s.Name); return s;
    }
    public async Task Look(Source s) { if (s.Picture) return; try { s.Report = await Heavy.Run(() => Engine.Inspect(s.Doc)); } catch (Exception) { s.Failed = true; } }
    public bool Risk => Files.Any(i => Src[i].Report is { } r && (r.Info.Count > 0 || r.Gps > 0 || r.Files.Count > 0 || r.Scripts > 0));
    public void Close()
    {
        var old = Src.ToList(); var c = _copies.Values.ToList(); Src.Clear(); Assets.Clear(); _copies.Clear(); _blocks.Clear(); BlocksNow.Clear(); _edits.Clear(); lock (_shots) { _shots.Clear(); _order.Clear(); _room = 0; } S = new(); Sel.Clear(); _past.Clear(); _future.Clear(); Built = null; Cur = 0; Anchor = null; Dirty = false;
        Heavy.Run(() => { foreach (var s in old) s.Paper.Dispose(); foreach (var x in c) if (x.IsCompletedSuccessfully) x.Result.paper.Dispose(); }); Changed?.Invoke();
    }

    // ---------------------------------------------------------------- pages whose text was changed
    readonly Dictionary<string, Task<(Doc doc, Paper paper)>> _copies = []; readonly Dictionary<string, Task<PageBlocks>> _blocks = []; public readonly Dictionary<string, PageBlocks> BlocksNow = [];
    public List<TextEdit> EditsOf(Pg p) => [.. p.Edits.Select(k => _edits.GetValueOrDefault(k)).OfType<TextEdit>()];
    static async Task<T> Keep<T>(Dictionary<string, Task<T>> map, string k, Func<Task<T>> make, int max) { if (!map.TryGetValue(k, out var t)) { if (map.Count >= max) map.Remove(map.Keys.First()); map[k] = t = make(); } try { return await t; } catch { map.Remove(k); throw; } }
    Task<(Doc doc, Paper paper)> Copy(Pg p) { var src = Src[p.S]; int n = p.N; var edits = EditsOf(p); return Keep(_copies, p.Ver, () => Heavy.Run(() => { var d = Engine.Single(src.Doc, n, edits); return (d, new Paper(Engine.View(d))); }), 40); }
    /// <summary>The paragraphs of a page.</summary>
    public Task<PageBlocks> BlocksOf(Pg p) { var ver = p.Ver; return Keep(_blocks, ver, async () => { var src = Src[p.S].Doc; int n = p.N; PageBlocks b; if (p.Edits.Count == 0) b = await Heavy.Run(() => Blocks.Find(src, src.PageList()[n].P)); else { var (d, _) = await Copy(p); b = await Heavy.Run(() => Blocks.Find(d, d.PageList()[0].P)); } if (BlocksNow.Count > 40) BlocksNow.Remove(BlocksNow.Keys.First()); BlocksNow[ver] = b; return b; }, 40); }
    /// <summary>Writes the changes on the page; if it cannot, the page stays as it was.</summary>
    public async Task Change(Pg p, PageBlocks data, List<Change> list)
    {
        var e = Blocks.Edit(data, list); _edits[e.Id] = e; p.Edits.Add(e.Id); try { await Copy(p); } catch (Exception) { p.Edits.Remove(e.Id); _edits.Remove(e.Id); throw new PdfFail("edit"); }
    }

    // ---------------------------------------------------------------- pictures of the pages; the last ones are kept
    readonly Dictionary<string, Task<BitmapSource>> _shots = []; readonly LinkedList<string> _order = []; double _room;
    public Task<BitmapSource> Shot(Pg p, int width)
    {
        var (W, H) = p.Dims; int r = p.Total, h = Math.Max(1, (int)Math.Round(H / W * width)), n = p.N, turn = Core.Turn(r - p.R0) / 90; var src = Src[p.S].Paper; var key = $"{p.Ver}:{r}:{width}"; bool edited = p.Edits.Count > 0;
        lock (_shots)
        {
            if (_shots.TryGetValue(key, out var have)) { _order.Remove(key); _order.AddLast(key); return have; }
            var copy = edited ? Copy(p) : null; async Task<BitmapSource> Make() { var (paper, at) = copy != null ? ((await copy).paper, 0) : (src, n); return await Light.Run(() => Show(paper.Draw(at, width, h, turn), width, h)); }
            var t = Make(); _shots[key] = t; _order.AddLast(key); _room += (double)width * h; while (_room > 5e7 && _order.Count > 1) { var k = _order.First!.Value; _order.RemoveFirst(); if (_shots.Remove(k, out var o) && o.IsCompletedSuccessfully) _room -= (double)o.Result.PixelWidth * o.Result.PixelHeight; } return t;
        }
    }
    public BitmapSource? ShotNow(Pg p, int width) { lock (_shots) return _shots.TryGetValue($"{p.Ver}:{p.Total}:{width}", out var t) && t.IsCompletedSuccessfully ? t.Result : null; }
    static BitmapSource Show(byte[] bgra, int w, int h) { var s = BitmapSource.Create(w, h, 96, 96, System.Windows.Media.PixelFormats.Bgr32, null, bgra, w * 4); s.Freeze(); return s; }

    // ---------------------------------------------------------------- words
    public async Task<(string text, List<Bit> bits)> Words(Pg p)
    {
        if (p.S < 0) return ("", []); Doc d; int n; if (p.Edits.Count > 0) { d = (await Copy(p)).doc; n = 0; } else { d = Src[p.S].Doc; n = p.N; } return await Heavy.Run(() => Words(d, n));
    }
    static double Wide(Glyph g) => g.Body > 0 ? g.Body : Math.Max(0, g.Adv);
    static (string text, List<Bit> bits) Words(Doc d, int n)
    {
        var pg = d.PageList()[n].P; var a = d.Area(pg); var text = new StringBuilder(); var bits = new List<Bit>();
        foreach (var row in Blocks.Text(PageText.Read(d, pg).glyphs))
        {
            if (row.G.Count > 0)
            {
                var g0 = row.G[0].g; double c = Math.Cos(row.Th), q = Math.Sin(row.Th), s0 = row.G.Min(x => x.g.S), s1 = row.G.Max(x => x.g.S + Wide(x.g)), h = row.G.Max(x => x.g.St.Size), px = s0 * c - g0.T * q, py = s0 * q + g0.T * c;
                bits.Add(new Bit(text.Length, row.Text, px - a.x, a.y + a.h - py, s1 - s0, h, -row.Th, [.. row.G.Select(x => (x.at, x.g.S - s0, x.g.S + Wide(x.g) - s0))]));
            }
            text.Append(row.Text).Append('\n');
        }
        return (text.ToString(), bits);
    }
    /// <summary>Black boxes over what was looked for: how many and on which pages.</summary>
    public async Task<(int n, SortedSet<int> pages, int withText)> Hunt(IReadOnlyCollection<string> kinds, string word, Action<double> tell, CancellationToken stop)
    {
        int n = 0, on = 0; var pages = new SortedSet<int>();
        for (int i = 0; i < S.Pages.Count; i++)
        {
            tell((double)i / S.Pages.Count); stop.ThrowIfCancellationRequested(); var p = S.Pages[i]; var (text, bits) = await Words(p); if (text.Trim() != "") on++;
            foreach (var (a, z) in Core.Find(text, kinds, word))
            {
                bool some = false;
                foreach (var b in bits)
                {
                    int s = Math.Max(a, b.At), e = Math.Min(z, b.At + b.S.Length); if (s >= e || p.Items.Count >= Core.MaxItems) continue; var hit = b.Letters.Where((x, k) => x.at + b.At < e && (k + 1 < b.Letters.Count ? b.Letters[k + 1].at : b.S.Length) + b.At > s).ToList(); if (hit.Count == 0) continue;
                    double x1 = hit.Min(x => x.x0), x2 = hit.Max(x => x.x1), pad = b.H * 0.22, mx = (x1 + x2) / 2, my = -b.H * 0.32, c = Math.Cos(b.Ang), q = Math.Sin(b.Ang); p.Items.Add(new Item { T = "hide", X = b.X + mx * c - my * q, Y = b.Y + mx * q + my * c, W = x2 - x1 + 2 * pad, H = b.H * 1.36, A = b.Ang * 180 / Math.PI }); some = true;
                }
                if (some) { n++; pages.Add(i); }
            }
        }
        return (n, pages, on);
    }
    /// <summary>Words that are in the file but cannot be seen: covered by a box, white on white.</summary>
    public async Task<List<(string id, string text)>> Covered(Action<double> tell, CancellationToken stop)
    {
        var res = new List<(string, string)>();
        for (int i = 0; i < S.Pages.Count; i++)
        {
            tell((double)i / S.Pages.Count); stop.ThrowIfCancellationRequested(); var p = S.Pages[i]; if (p.S < 0 || p.Flat || p.Hides) continue; var (_, bits) = await Words(p); if (bits.Count == 0) continue; var (paper, at) = await PaperOf(p); double k = Math.Min(1.6, 2200 / Math.Max(p.W, p.H)); int w = (int)Math.Ceiling(p.W * k), h = (int)Math.Ceiling(p.H * k), turn = Core.Turn(-p.R0) / 90;
            var found = await Light.Run(() =>
            {
                var d = paper.Draw(at, w, h, turn); var hid = new List<string>();
                foreach (var b in bits)
                {
                    double c = Math.Cos(b.Ang), q = Math.Sin(b.Ang); foreach (var (a, z, x0, x1) in Pieces(b))
                    {
                        var s = b.S[a..z].Trim(); if (s == "" || x1 - x0 < 4 || b.H < 4) continue; double lo = 255, hi = 0; int seen = 0;
                        for (int u = 0; u <= 60; u++) for (int v = 1; v <= 7; v++) { double lx = x0 + (x1 - x0) * u / 60, ly = -b.H * v / 9.5; int X = (int)Math.Round((b.X + lx * c - ly * q) * k), Y = (int)Math.Round((b.Y + lx * q + ly * c) * k); if (X < 0 || Y < 0 || X >= w || Y >= h) continue; int o = (Y * w + X) * 4; double l = 0.3 * d[o + 2] + 0.59 * d[o + 1] + 0.11 * d[o]; seen++; lo = Math.Min(lo, l); hi = Math.Max(hi, l); }
                        if (seen == 0 || hi - lo < 10) hid.Add(s);
                    }
                }
                return hid;
            });
            if (found.Count > 0) { var t = string.Join(' ', found); res.Add((p.Id, t.Length > 160 ? t[..160] : t)); }
        }
        return res;
    }
    /// <summary>The words of a row one by one, so that a single covered name is found too.</summary>
    static IEnumerable<(int a, int z, double x0, double x1)> Pieces(Bit b) { foreach (Match m in Regex.Matches(b.S, @"\S+")) { var l = b.Letters.Where((x, k) => x.at < m.Index + m.Length && (k + 1 < b.Letters.Count ? b.Letters[k + 1].at : b.S.Length) > m.Index).ToList(); if (l.Count > 0) yield return (m.Index, m.Index + m.Length, l.Min(x => x.x0), l.Max(x => x.x1)); } }
    async Task<(Paper paper, int at)> PaperOf(Pg p) => p.Edits.Count > 0 ? ((await Copy(p)).paper, 0) : (Src[p.S].Paper, p.N);

    // ---------------------------------------------------------------- making the files
    /// <summary>The page becomes a picture: what is below the black boxes is not there any more.</summary>
    async Task<byte[]> Flat(Pg p, int i, bool bake, double dpi, double q, bool gray)
    {
        double k = Math.Min(dpi / 72, 6000 / Math.Max(p.W, p.H)); int w = Math.Max(1, (int)Math.Round(p.W * k)), h = Math.Max(1, (int)Math.Round(p.H * k)); var place = p.S >= 0 ? await PaperOf(p) : (null!, 0); int turn = Core.Turn(-p.R0) / 90;
        var items = p.Items.Where(t => t.T == "hide").Select(t => t.Copy()).ToList(); if (bake) { items.AddRange(p.Items.Where(t => t.T is not ("hide" or "link")).Select(t => t.Copy())); items.AddRange(MarksOf(p, i)); } var pics = Assets.ToDictionary();
        return await Light.Run(() => { var back = p.S >= 0 ? Show(place.Item1.Draw(place.Item2, w, h, turn), w, h) : null; return Paint.Flat(back, items, pics, p.W, p.H, w, h, gray, q); });
    }
    public async Task<List<OutFile>> Make(List<(string, List<int>)>? groups, long max, bool plain, bool paper, Action<string, double?> say, CancellationToken stop)
    {
        var o = S.Opts; var pages = new List<PageJob>(); double dpi = o.Flat && o.Small ? 130 : 200, q = o.Flat && o.Small ? 0.7 : 0.88;
        for (int i = 0; i < S.Pages.Count; i++)
        {
            var p = S.Pages[i]; bool f = o.Flat || p.Flat || p.Hides; var j = new PageJob { S = p.S, N = p.N, W = p.W, H = p.H, Rot = p.Rot, Items = [.. p.Items.Select(x => x.Copy())], Edits = EditsOf(p) };
            if (f) { say(T("Turning pages into pictures…", "Trasformo le pagine in immagini…"), (double)i / S.Pages.Count); stop.ThrowIfCancellationRequested(); j.Img = await Flat(p, i, o.Flat, dpi, q, o.Flat && o.Gray); j.Rot = p.Total; if (o.Flat) j.Items = [.. j.Items.Where(x => x.T == "link")]; } pages.Add(j);
        }
        say(T("Writing the file…", "Scrivo il file…"), null); var L = o.Lock; bool lay = paper && (o.Paper != "" || o.Up > 1);
        var job = new Job { Sources = [.. Src.Select(s => s.Doc)], Pages = pages, Assets = Assets.ToDictionary(x => x.Key, x => x.Value.Bytes), Groups = groups, MaxBytes = max, Vars = Vars, Opts = new BuildOpts { Clean = o.Clean with { }, Flatten = o.Flatten, Marks = o.Flat ? null : o.Marks.Copy(), Pack = o.Pack != "none", Shrink = o.Pack == "medium" ? (150, 0.72) : o.Pack == "strong" ? (96, 0.55) : null, Layout = lay ? new LayoutOpts(o.Up, o.Paper == "" ? "a4" : o.Paper, o.Margin) : null, Lock = L.On && !plain ? new LockOpts(L.Open, "", L.Print, L.Copy, L.Edit) : null } };
        return await Heavy.Run(() => Engine.Build(job, (s, a, b) => { if (s == "pictures") say(T("Making the pictures lighter…", "Alleggerisco le immagini…"), b > 0 ? (double)a / b : null); else if (s == "save" && b > 1) say(T("Writing the files…", "Scrivo i file…"), (double)a / b); else say(T("Writing the file…", "Scrivo il file…"), null); }, stop));
    }
    public async Task<byte[]> Whole(Action<string, double?> say, CancellationToken stop) { var k = Snap(); if (Built is { } b && b.key.AsSpan().SequenceEqual(k)) return b.bytes; var r = await Make(null, 0, false, true, say, stop); Built = (k, r[0].Bytes); return r[0].Bytes; }
    public bool Fresh => Built is { } b && b.key.AsSpan().SequenceEqual(Snap());
    public long Before => Files.Sum(s => Src[s].Size);
    /// <summary>Pictures or text of the pages, with what was added and without what was blacked out.</summary>
    public async Task<List<(string name, byte[] data)>> Convert(string kind, double dpi, List<int> list, string name, Action<string, double?> say, CancellationToken stop)
    {
        var r = await Make(null, 0, true, false, say, stop); var res = new List<(string, byte[])>(); int pad = S.Pages.Count.ToString().Length; var doc = await Heavy.Run(() => Engine.Open(r[0].Bytes)); if (kind == "txt") { var all = new List<string>(); foreach (var i in list) { stop.ThrowIfCancellationRequested(); all.Add(await Heavy.Run(() => string.Join('\n', Blocks.Text(PageText.Read(doc, doc.PageList()[i].P).glyphs).Select(x => x.Text)))); } var t = string.Join("\n\n", all).Trim(); if (t != "") res.Add((name + ".txt", new UTF8Encoding(false).GetBytes(t.ReplaceLineEndings("\r\n")))); return res; }
        using var paper = await Heavy.Run(() => new Paper(Engine.View(doc))); for (int k = 0; k < list.Count; k++) { int i = list[k]; say(T("Converting…", "Converto…"), (double)k / list.Count); stop.ThrowIfCancellationRequested(); var (W, H) = S.Pages[i].Dims; double s = Math.Min(dpi / 72, 8000 / Math.Max(W, H)); int w = Math.Max(1, (int)Math.Round(W * s)), h = Math.Max(1, (int)Math.Round(H * s)); res.Add(($"{name}-{(i + 1).ToString().PadLeft(pad, '0')}.{kind}", await Light.Run(() => { var x = WinSystem.Read(Show(paper.Draw(i, w, h), w, h)); return kind == "png" ? Engine.Sys.Png(x) : Engine.Sys.Jpeg(x, 0.92); }))); } return res;
    }
}
