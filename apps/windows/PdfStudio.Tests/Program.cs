using System.Diagnostics;
using System.IO;
using System.Text;
using PdfStudio;

// PdfStudio.Tests               the same checks of the web edition, with the documents in ..\..\samples
// PdfStudio.Tests --same <a.pdf> <b.pdf>   compares the pages of two documents as they are drawn
// PdfStudio.Tests <file.pdf>…   opens, writes and draws real documents, and compares every page before and after
Engine.Sys = new WinSystem(); Console.OutputEncoding = Encoding.UTF8; int bad = 0, good = 0;
void Ok(bool x, string what) { if (x) good++; else { bad++; Console.WriteLine("  NO  " + what); } }
void Test(string name, Action f) { int b = bad; try { f(); } catch (Exception e) { bad++; Console.WriteLine("  ERR " + e.GetType().Name + " " + e.Message + "\n" + e.StackTrace?.Split('\n').FirstOrDefault()); } Console.WriteLine((bad == b ? "ok  " : "FAIL ") + name); }
if (args.Length == 3 && args[0] == "--same") { Same(args[1], args[2]); return bad == 0 ? 0 : 1; }
if (args.Length > 0) { foreach (var f in args) Real(f); Console.WriteLine(bad == 0 ? "\nALL OK" : $"\n{bad} problems"); return bad == 0 ? 0 : 1; }

var dir = AppContext.BaseDirectory; while (!Directory.Exists(Path.Combine(dir, "samples"))) dir = Path.GetDirectoryName(dir)!; byte[] B(string n) => File.ReadAllBytes(Path.Combine(dir, "samples", n)); Doc D(string n) => Doc.Load(B(n));
static string Plain(byte[] b, string pw = "") // everything that is written in the file, without compression
{
    var d = Doc.Load(b, pw); var o = new MemoryStream(); foreach (var v in d.Objs.Values) { if (v is PdfStream s) { Put.Value(o, s.D); o.Write(d.Data(s) ?? []); } else if (v != null) Put.Value(o, v); o.WriteByte(10); } Put.Value(o, d.Trailer); var t = Encoding.Latin1.GetString(o.ToArray()); d.Every((x, _) => { foreach (var q in x.Values) if (d.Of(q) is Str s) t += "\n" + s.Text; }); foreach (var (_, p) in d.PageList()) t += "\n" + string.Join("\n", Blocks.Text(PageText.Read(d, p).glyphs).Select(r => r.Text)); return t;
}
static bool Has(string t, string s) => t.Contains(s) || t.Contains(Convert.ToHexString(Encoding.Latin1.GetBytes(s)), StringComparison.OrdinalIgnoreCase);
PageJob Pg(int s, int n, int rot = 0, double w = 300, double h = 400) => new() { S = s, N = n, Rot = rot, W = w, H = h };
List<OutFile> Run(Doc[] src, PageJob[] p, Action<Job>? more = null) { var j = new Job { Sources = [.. src], Pages = [.. p] }; more?.Invoke(j); return Engine.Build(j); }
byte[] One(Doc[] src, PageJob[] p, Action<Job>? more = null) => Run(src, p, more)[0].Bytes;
void Yes(string t, params string[] l) { foreach (var s in l) Ok(Has(t, s), "missing " + s); } void Not(string t, params string[] l) { foreach (var s in l) Ok(!Has(t, s), "still there: " + s); }

Test("page ranges", () => { Ok(string.Join("|", Core.Ranges("1-3, 5; 8-", 9)!.Select(x => string.Join(",", x))) == "0,1,2|4|7,8", "list"); Ok(string.Join(",", Core.Ranges("3-1", 3)![0]) == "2,1,0", "reverse"); foreach (var s in new[] { "", "0", "10", "1-10", "a", "1--2", "-" }) Ok(Core.Ranges(s, 9) == null, "refused " + s); Ok(Core.Spell([4, 0, 1, 2, 7]) == "1-3, 5, 8", "spell"); });
Test("points go to the rotated page and back", () => { foreach (var r in new[] { 0, 90, 180, 270 }) { var v = Core.ToView(10, 20, r, 300, 400); Ok(Core.FromView(v.x, v.y, r, 300, 400) == (10, 20), "turn " + r); } Ok(Core.ToView(0, 0, 90, 300, 400) == (400, 0), "corner"); });
Test("merge, order, rotation, blank page, same page twice", () =>
{
    var b = One([D("three.pdf"), D("two.pdf")], [Pg(1, 1), Pg(0, 2, 90), Pg(-1, 0, 0, 200, 100), Pg(0, 0), Pg(0, 0)]); var d = Doc.Load(b); Ok(string.Join(" ", d.PageList().Select(p => { var a = d.Area(p.P); return $"{a.w}x{a.h}/{d.Turn(p.P)}"; })) == "300x400/0 300x400/90 200x100/0 300x400/0 300x400/0", "sizes"); var t = Plain(b); Yes(t, "BBB2", "PAGE3", "PAGE1"); Not(t, "PAGE2", "BBB1"); Ok(new Paper(b).Count == 5, "PDFium");
});
Test("removed pages leave nothing behind: text, fields, bookmarks", () => { var s = D("form.pdf"); var t = Plain(One([s], [Pg(0, 0), Pg(0, 2)])); Yes(t, "PAGE1", "PAGE3", "VALUE1", "VALUE3"); Not(t, "PAGE2", "VALUE2", "field2", "BOOKMARK2"); t = Plain(One([s], [Pg(0, 0), Pg(0, 1), Pg(0, 2)])); Yes(t, "BOOKMARK2", "VALUE2", "field2"); });
Test("two documents with the same form: every field keeps its own value", () => { var b = One([D("form.pdf"), D("form.pdf")], [Pg(0, 0), Pg(1, 0), Pg(1, 0)]); var d = Doc.Load(b); var f = d.A(d.Sub(d.Root, "AcroForm"), "Fields")!; Ok(string.Join(",", f.Select(x => d.Text(d.D(x), "T"))) == "field1,field1+2", "names " + string.Join(",", f.Select(x => d.Text(d.D(x), "T")))); });
Test("metadata, scripts, attachments, comments and links", () =>
{
    var s = D("hidden.pdf"); var r = Engine.Inspect(s); Ok(r.Info["Author"] == "Mario Rossi" && r.Authors is ["Luigi Autore"] && r.Files is ["nota-riservata.txt"] && r.Scripts >= 2 && r.Links is ["https://tracker.example/x"] && r.Xmp.Any(x => x.v == "TOOLXMP") && r.Comments == 1, "seen"); PageJob[] all = [Pg(0, 0), Pg(0, 1)]; var a = One([s], all); var t = Plain(a);
    Not(t, "Mario Rossi", "Titolo segreto", "Programma X", "TOOLXMP", "SCRIPT", "ATTACHED", "nota-riservata", "ID-NOTA", "Luigi", "D:20260101", "pdf-lib"); Yes(t, "COMMENTO", "tracker.example", "PAGE2"); var z = Engine.Inspect(Doc.Load(a)); Ok(z.Info.Count + z.Xmp.Count + z.Files.Count + z.Scripts + z.Actions == 0, "clean");
    Not(Plain(One([s], all, j => j.Opts.Clean = new() { Comments = true, Links = true })), "COMMENTO", "Luigi", "tracker.example"); Yes(Plain(One([s], all, j => j.Opts.Clean = CleanOpts.None)), "Mario Rossi", "nota-riservata", "ATTACHED"); Not(Plain(One([s, D("two.pdf")], [Pg(0, 0), Pg(1, 0)])), "Luigi", "Mario Rossi");
});
Test("password: AES-256, refused without it, restrictions", () =>
{
    const string pw = "pàss wörd è lunga"; foreach (var k in new[] { new LockOpts(pw, "", false, false, false), new LockOpts(pw) }) { var b = One([D("three.pdf")], [Pg(0, 0), Pg(0, 1), Pg(0, 2)], j => j.Opts.Lock = k); var raw = Encoding.Latin1.GetString(b); Ok(raw.Contains("/AESV3") && !Has(raw, "PAGE"), "encrypted"); foreach (var w in new[] { "", "no" }) try { Doc.Load(b, w); Ok(false, "opened with " + w); } catch (PdfFail e) { Ok(e.Code == "password", e.Code); } var d = Doc.Load(b, pw); Ok(d.Locked, "locked"); Yes(Plain(b, pw), "PAGE2"); File.WriteAllBytes(Path.Combine(Path.GetTempPath(), k.Print ? "vps-lock-free.pdf" : "vps-lock.pdf"), b); }
    try { Doc.Load(Encoding.ASCII.GetBytes("not a pdf")); Ok(false, "junk"); } catch (PdfFail e) { Ok(e.Code == "damaged", "junk"); }
});
Test("texts, marks and pages turned", () => { var all = Enumerable.Range(0, 3).Select(n => { var p = Pg(0, n, n * 90); p.Items = [new() { T = "text", Text = "Città è\nROW", X = 150, Y = 200, W = 200, H = 48, A = -n * 90, Size = 20, Color = "#112233", Align = "center" }, new() { T = "mark", X = 50, Y = 50, W = 40, H = 10 }, new() { T = "rect", X = 50, Y = 50, W = 40, H = 10, Color = "#ff0000" }]; return p; }).ToArray(); var b = One([D("three.pdf")], all, j => { j.Opts.Marks = new() { Num = new() { On = true, Style = "of", From = 2 }, Head = new() { On = true, Text = "Atto {n}/{N} {file}", Pos = "tr" }, Water = new() { On = true, Text = "Copia per Rossi" } }; j.Vars["file"] = "contratto"; }); var t = Plain(b); Yes(t, "ROW", "1 / 2", "2 / 2", "Atto 3/3 contratto", "Copia per Rossi", "Città è"); Not(t, "3 / 3"); File.WriteAllBytes(Path.Combine(Path.GetTempPath(), "vps-marks.pdf"), b); });
Test("split: groups, size limit, layout", () =>
{
    var s = D("five.pdf"); var all = Enumerable.Range(0, 5).Select(n => Pg(0, n)).ToArray(); var r = Run([s], all, j => j.Groups = [("a", [0, 1]), ("b", [4])]); Ok(r.Count == 2 && r[0].Name == "a", "names"); Not(Plain(r[0].Bytes), "PAGE5"); Yes(Plain(r[1].Bytes), "PAGE5"); double size = r[1].Bytes.Length; var m = Run([s], all, j => j.MaxBytes = (long)(size * 2.4)); Ok(m.Count is >= 2 and < 5 && m.SelectMany(f => f.Pages).SequenceEqual([0, 1, 2, 3, 4]) && m.All(f => f.Bytes.Length <= size * 2.4), "size limit " + m.Count);
    var u = One([s], all, j => j.Opts.Layout = new(4)); Ok(Doc.Load(u).PageList().Count == 2, "4 up"); Yes(Plain(u), "PAGE1", "PAGE5"); var d = Doc.Load(One([s], all, j => j.Opts.Layout = new(2))); Ok(d.PageList().Count == 3 && d.Area(d.PageList()[0].P) is var a && a.w > a.h, "2 up");
});
Test("forms become plain page content", () => { var t = Plain(One([D("form.pdf")], [Pg(0, 0)], j => j.Opts.Flatten = true)); Yes(t, "VALUE1"); Not(t, "/Widget", "/AcroForm"); });
Test("older versions and damaged files", () => { var d = D("updated.pdf"); Ok(d.Old == 1, "old " + d.Old); Ok(Doc.Load(One([d], [Pg(0, 0)])).Old == 0, "gone"); Ok(D("broken.pdf").PageList().Count == 3, "repaired"); });
Test("pictures: made lighter, one page each, not readable letters", () =>
{
    var s = D("photo.pdf"); PageJob[] all = [Pg(0, 0, 0, 595, 842)]; long a = One([s], all).Length, b = One([s], all, j => j.Opts.Shrink = (96, .55)).Length; Ok(b < a / 4, $"{a} -> {b}"); var p = Engine.Pictures([B("photo.png")]); var ar = p.Area(p.PageList()[0].P); Ok(ar.w == 480 && ar.h == 360, $"{ar}");
    foreach (var (t, pic) in new[] { ("Città “prova” € è", false), ("Letto ✓", true), ("Привет", true), ("日本", true) }) { var q = Pg(0, 0); q.Items = [new() { Text = t, X = 100, Y = 100, W = 90, H = 14 }]; Ok(Has(Plain(One([D("three.pdf")], [q])), "/SMask") == pic, t); }
});
Test("personal data in a text", () =>
{
    void G(string s, string k, params string[] w) { var r = Core.Find(s, [k]).Select(x => s[x.a..x.z]).ToArray(); Ok(r.SequenceEqual(w), k + ": " + string.Join("|", r)); }
    G("scrivi a anna.rossi@posta.it, grazie", "email", "anna.rossi@posta.it"); G("IBAN IT60 X054 2811 1010 0000 0123 456 intestato", "iban", "IT60 X054 2811 1010 0000 0123 456"); G("IBAN IT61 X054 2811 1010 0000 0123 456", "iban"); G("CF RSSMRA85T10A562S.", "cf", "RSSMRA85T10A562S"); G("carta 4111 1111 1111 1111 ok", "card", "4111 1111 1111 1111"); G("tel. +39 333 123 4567 o 06 1234567", "phone", "+39 333 123 4567", "06 1234567"); G("nato il 10/12/1985", "date", "10/12/1985"); Ok(Core.Find("Mario e mario", [], "MARIO") is [(0, 5), (8, 13)], "word");
});
PageBlocks Look(Doc d) => Blocks.Find(d, d.PageList()[0].P);
Test("text: paragraphs are found, changed with the same font and really taken out", () =>
{
    var s = D("letter.pdf"); var one = Engine.Single(s, 0, []); var a = Look(one); Ok(a.List.Count == 2, "blocks " + a.List.Count); var b = a.List[1]; Ok(b.Lines.Count == 3 && b.Styles[0].F.Fam == "serif", "lines"); var w = Blocks.Swap(b, "mario finto", "Luisa Nuova Dal Nome Lungo", true, false)!.Value; Ok(w.n == 2, "found"); var c = Blocks.Rewrite(b, w.runs)!; Ok(c.Other.Count + c.None.Count == 0 && c.Puts.All(x => x.Font is int), "same font"); var e = Blocks.Edit(a, [c]); var z = Look(Engine.Single(s, 0, [e])); Ok(z.List[1].Text.Contains("Luisa Nuova Dal Nome Lungo asked"), z.List[1].Text); Ok(z.List[1].Right <= b.Limit + 3 && z.List[0].Text == "Heading", "margins");
    var q = Pg(0, 0, 0, 500, 400); q.Edits = [e]; var f = One([s], [q]); Not(Plain(f), "Mario", "Finto"); Ok(Look(Doc.Load(f)).List[1].Text.Contains("Luisa"), "after saving"); File.WriteAllBytes(Path.Combine(Path.GetTempPath(), "vps-text.pdf"), f);
});
Test("text: a second change, moving and deleting", () =>
{
    var s = D("letter.pdf"); var a = Look(Engine.Single(s, 0, [])); var e1 = Blocks.Edit(a, [Blocks.Shift(a.List[0], 30, -200)]); var b = Look(Engine.Single(s, 0, [e1])); var h = b.List.First(x => x.Text == "Heading"); Ok(Math.Abs(h.Lines[0].S0 - a.List[0].Lines[0].S0 - 30) < 0.1 && Math.Abs(h.Lines[0].T - 140) < 0.1, "moved"); var e2 = Blocks.Edit(b, [Blocks.Gone(b.List.First(x => x != h))]); Ok(Look(Engine.Single(s, 0, [e1, e2])).List is [{ Text: "Heading" }], "deleted"); Ok(Blocks.Rewrite(h, h.Runs()) == null, "nothing written, nothing changed"); try { Engine.Single(s, 0, [new TextEdit { Total = 99, Cuts = e1.Cuts, Puts = e1.Puts }]); Ok(false, "wrong page"); } catch (PdfFail e) { Ok(e.Code == "edit", "code"); }
});
Test("text: letters that no font has are reported", () => { var a = Look(D("letter.pdf")); Ok(Blocks.Rewrite(a.List[0], [(0, "Heading 漢 ok")])!.None.SetEquals(["漢"]), "none"); });
Test("drawings and links; dangerous addresses are refused", () =>
{
    Ok(Core.Link("vaultsemplice.com/qr") == "https://vaultsemplice.com/qr" && Core.Link("a@b.it") == "mailto:a@b.it" && Core.Link("+39 000 111 222") == "tel:+39000111222", "good"); foreach (var s in new[] { "javascript:alert(1)", "file:///c:/x", "data:text/html,x", "", "abc" }) Ok(Core.Link(s) == "", s);
    Item I(string t) => new() { T = t, X = 100, Y = 100, W = 80, H = 40, Color = "#d11a2a" }; var pen = I("pen"); pen.Pts = [(-.5, -.5), (0, .5), (.5, 0)]; var l1 = I("link"); l1.Url = "example.com/a(b)"; var l2 = I("link"); l2.Url = "javascript:alert(1)"; var p = Pg(0, 0); p.Items = [I("line"), I("arrow"), I("oval"), I("rect"), pen, l1, l2]; var t = Plain(One([D("three.pdf")], [p])); Yes(t, "https://example.com/a%28b%29"); Not(t, "javascript");
});
Console.WriteLine($"\n{good} checks ok, {bad} not"); return bad == 0 ? 0 : 1;

void Same(string f, string g)
{
    byte[] fb = File.ReadAllBytes(f), gb = File.ReadAllBytes(g); using var a = new Paper(fb); using var b = new Paper(gb); double worst = 0; int page = 0, n = Math.Min(a.Count, 40), off = 0; Ok(a.Count == b.Count, "pages"); var d = Doc.Load(fb); var pages = d.PageList();
    for (int i = 0; i < n; i++) { var (_, _, pw, ph) = d.Area(pages[i].P); if (Core.Flat(d.Turn(pages[i].P))) (pw, ph) = (ph, pw); double k = 700 / Math.Max(pw, ph); int W = Math.Max(1, (int)(pw * k)), H = Math.Max(1, (int)(ph * k)); byte[] x = a.Draw(i, W, H), y = b.Draw(i, W, H); long s = 0; for (int q = 0; q < x.Length; q++) if (Math.Abs(x[q] - y[q]) > 24) s++; double v = 100.0 * s / x.Length; if (v > 0.6) off++; if (v > worst) { worst = v; page = i + 1; } }
    Ok(off == 0, "pages that differ: " + off); Console.WriteLine($"{(bad == 0 ? "ok  " : "DIFF")} {Path.GetFileName(g)}: {n} pages, worst {worst:0.000}% (page {page})");
}

void Real(string f)
{
    var w = Stopwatch.StartNew(); var name = Path.GetFileName(f); try
    {
        var bytes = File.ReadAllBytes(f); var d = Doc.Load(bytes); long tl = w.ElapsedMilliseconds; w.Restart(); var pages = d.PageList(); int n = pages.Count; var r = Engine.Inspect(d); int blocks = 0, chars = 0, redo = 0, redoBad = 0; long tt; int most = Math.Min(n, 40);
        var outb = Engine.Build(new Job { Sources = [d], Pages = [.. pages.Select((p, i) => new PageJob { S = 0, N = i })], Opts = new() { Clean = CleanOpts.None } })[0].Bytes; long tb = w.ElapsedMilliseconds; w.Restart(); using var a = new Paper(bytes); using var b = new Paper(outb); double worst = 0; Ok(a.Count == b.Count, name + ": pages " + a.Count + " " + b.Count);
        for (int i = 0; i < most; i++)
        {
            var (_, _, pw, ph) = d.Area(pages[i].P); if (Core.Flat(d.Turn(pages[i].P))) (pw, ph) = (ph, pw); double k = 700 / Math.Max(pw, ph); int W = Math.Max(1, (int)(pw * k)), H = Math.Max(1, (int)(ph * k)); double Diff(byte[] x, byte[] y) { long s = 0; for (int q = 0; q < x.Length; q++) s += Math.Abs(x[q] - y[q]) > 24 ? 1 : 0; return 100.0 * s / x.Length; } var x = a.Draw(i, W, H); worst = Math.Max(worst, Diff(x, b.Draw(i, W, H)));
            var l = Blocks.Find(d, pages[i].P); blocks += l.List.Count; chars += l.List.Sum(q => q.Text.Length); // every paragraph is taken away and written again in the same place: the page must look the same
            try { var e = Blocks.Edit(l, l.List.Where(q => !q.Locked).Select(q => Blocks.Shift(q, 0, 0))); var again = Engine.Single(d, i, [e]); using var c = new Paper(again.Save()); double df = Diff(x, c.Draw(0, W, H)); redo++; if (df > 0.6) { redoBad++; Console.WriteLine($"    page {i + 1}: rewritten text differs {df:0.00}%"); File.WriteAllBytes(Path.Combine(Path.GetTempPath(), "vps-redo.pdf"), again.Save()); } } catch (PdfFail e) { redoBad++; Console.WriteLine($"    page {i + 1}: {e.Code} {e.Message}"); }
        }
        tt = w.ElapsedMilliseconds; Ok(worst < 0.05, $"{name}: pages differ {worst:0.000}%"); Ok(redoBad == 0, $"{name}: text"); Console.WriteLine($"{name}: {n} pages, {bytes.Length / 1024} -> {outb.Length / 1024} KB, load {tl} build {tb} pages {tt} ms, diff {worst:0.000}%, {blocks} blocks {chars} letters, rewritten {redo - redoBad}/{redo}, photos {r.Photos}, fields {r.Fields}");
    }
    catch (Exception e) { bad++; Console.WriteLine($"{name}: {e.GetType().Name} {(e as PdfFail)?.Code} {e.Message}\n{e.StackTrace?.Split('\n').FirstOrDefault()}"); }
}
