using System.IO;
using System.Text;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Automation.Peers;
using System.Windows.Automation.Provider;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using VaultKit;

namespace PdfStudio;

/// <summary>--uitest=log.txt [--shots=folder]: the app uses itself, off the screen, with its own documents, and writes what does not work.</summary>
public static class UiTest
{
    public static bool On; static string _log = ""; static int _bad; static readonly object Gate = new();
    public static void Note(string s) { lock (Gate) File.AppendAllText(_log, s + "\r\n"); }
    public static void Ok(bool x, string what) { if (!x) _bad++; Note((x ? "ok    " : "NO    ") + what); }
    public static void Crash(Exception e) { if (_log == "") return; _bad++; Note("CRASH " + e); }
    public static async void Run(MainWindow w, string log, string? shots, List<string> files)
    {
        On = true; _log = Path.GetFullPath(log); File.WriteAllText(_log, ""); var dir = Path.Combine(Path.GetTempPath(), "pdfstudio-test-" + Guid.NewGuid().ToString("N")[..8]); Directory.CreateDirectory(dir); if (shots != null) Directory.CreateDirectory(shots);
        try { if (files.Count > 0) await w.TestReal(files, shots); else await w.TestAll(dir, shots); } catch (Exception e) { Crash(e); } Note(_bad == 0 ? "PASS" : $"FAIL {_bad}"); try { Directory.Delete(dir, true); } catch (IOException) { } Application.Current.Shutdown(_bad == 0 ? 0 : 1);
    }
}

public sealed partial class MainWindow
{
    static async Task Idle(int ms = 60) { await Task.Delay(ms); await Application.Current.Dispatcher.InvokeAsync(() => { }, DispatcherPriority.ApplicationIdle); }
    async Task Until(Func<bool> f, string what, int s = 12) { var t = DateTime.Now; while (!f()) { if ((DateTime.Now - t).TotalSeconds > s) { throw new TimeoutException("waited too long: " + what); } await Idle(40); } }
    async Task Quiet_() { await Idle(); await Until(() => _load.Visibility != Visibility.Visible, "loading"); await _opening; await Pending; await _sheet.Ready; await Idle(); }
    UIElement? Find(string id) { UpdateLayout(); return Inside(this).OfType<UIElement>().LastOrDefault(x => AutomationProperties.GetAutomationId(x) == id && x.IsVisible); }
    async Task Hit(string id)
    {
        var e = Find(id); if (e == null || !e.IsEnabled) { UiTest.Ok(false, $"no button {id}" + (e != null ? " (off)" : "")); return; } if (e is ToggleButton and not RadioButton) ((ToggleButton)e).IsChecked = ((ToggleButton)e).IsChecked != true; if (e is RadioButton r) r.IsChecked = true; else if (e is ButtonBase b) { if (e is ToggleButton) b.RaiseEvent(new RoutedEventArgs(ButtonBase.ClickEvent)); else ((IInvokeProvider)UIElementAutomationPeer.CreatePeerForElement(b).GetPattern(PatternInterface.Invoke)).Invoke(); } await Idle();
    }
    async Task Type_(string id, string s) { var e = Find(id); if (e is TextBox t) t.Text = s; else if (e is PasswordBox p) p.Password = s; else UiTest.Ok(false, $"no field {id}"); await Idle(); }
    async Task Pull(params Point[] l) { _sheet.Drag(l); await Idle(120); }
    static string TextOf(byte[] b, string pw = "") { var d = Doc.Load(b, pw); var o = new StringBuilder(); foreach (var (_, p) in d.PageList()) foreach (var x in Blocks.Find(d, p).List) o.AppendLine(string.Concat(x.Runs().Select(r => r.Item2))); return o.ToString(); }
    void Snap_(string? dir, string name) { if (dir == null) return; UpdateLayout(); var v = (FrameworkElement)Content; var k = 1.25; var b = new RenderTargetBitmap((int)(v.ActualWidth * k), (int)(v.ActualHeight * k), 96 * k, 96 * k, PixelFormats.Pbgra32); var bg = new DrawingVisual(); using (var d = bg.RenderOpen()) d.DrawRectangle(Background, null, new Rect(v.RenderSize)); b.Render(bg); b.Render(v); var e = new PngBitmapEncoder(); e.Frames.Add(BitmapFrame.Create(b)); using var f = File.Create(Path.Combine(dir, name + ".png")); e.Save(f); }
    /// <summary>Real documents: opens the longest paragraph of the first pages, to see that it does not change while one writes.</summary>
    public async Task TestReal(List<string> files, string? shots)
    {
        Ui.Answers = new(); Left = -6000; WindowStartupLocation = WindowStartupLocation.Manual; int k = 0; foreach (var f in files)
        {
            OpenFiles([f]); await Quiet_(); if (S.S.Pages.Count == 0) { UiTest.Note("not opened: " + LastToast); continue; } Go("edit"); for (int i = 0; i < Math.Min(3, S.S.Pages.Count); i++) { _sheet.TurnTo(i); await Quiet_(); var d = await S.BlocksOf(P); await Idle(100); foreach (var st in d.List.SelectMany(b => b.Styles).DistinctBy(x => x.F.Name)) UiTest.Note($"{System.IO.Path.GetFileName(f)} {i + 1} {st.F.Name}: {(Faces.Own(st.F) ? "own" : "like " + Faces.Of(st.F).Source)}"); if (i > 0 || d.List.Count == 0) continue; Snap_(shots, $"r{k}-a"); int at = d.List.IndexOf(d.List.Where(b => !b.Locked).OrderByDescending(b => b.Chars.Count).First()); _sheet.EditText(at); await Idle(400); Snap_(shots, $"r{k}-b"); _sheet.Finish(false); }
            k++; CloseNow(); await Idle();
        }
    }
    public async Task TestAll(string dir, string? shots)
    {
        Ui.Answers = new(); Left = -6000; Top = 100; WindowStartupLocation = WindowStartupLocation.Manual; string F(string n) => Path.Combine(dir, n); void Ok(bool x, string s) => UiTest.Ok(x, s); await Idle(300); Snap_(shots, "00-start");
        // two documents made here, so that the test does not need anything else
        var j = new Job { Sources = [], Pages = [.. Enumerable.Range(0, 4).Select(i => new PageJob { S = -1, W = 595.28, H = 841.89, Items = [new Item { T = "text", Text = $"PAGE {i + 1}", Size = 30, X = 200, Y = 760, W = 160, H = 36 }, new Item { T = "text", Text = "The customer Mario Finto wrote to mario.finto@example.com", Size = 13, X = 297, Y = 600, W = 380, H = 18 }, new Item { T = "rect", Color = "#1f5eff", Line = 3, X = 300, Y = 300, W = 300, H = 160 }] })] }; var made = Engine.Build(j)[0].Bytes; File.WriteAllBytes(F("contract.pdf"), made); File.WriteAllBytes(F("second.pdf"), made);
        var px = new byte[300 * 200 * 4]; for (int i = 0; i < 300 * 200; i++) { px[i * 4] = (byte)(i % 300 * 255 / 300); px[i * 4 + 1] = (byte)(i / 300); px[i * 4 + 2] = 150; px[i * 4 + 3] = 255; } File.WriteAllBytes(F("photo.png"), Engine.Sys.Png(new Pixels(300, 200, px))); File.WriteAllText(F("bad.pdf"), "nothing here");

        Ui.Answers.Enqueue(F("contract.pdf") + "|" + F("second.pdf")); await Hit("open"); await Quiet_(); await Idle(500); Ok(S.S.Pages.Count == 8, $"two files opened, {S.S.Pages.Count} pages"); Ok(!S.Dirty, "just opened: nothing to save");
        _grid.Pick(1, false, false); await Idle(); Ok(S.Sel.Count == 1, "page chosen"); Snap_(shots, "01-pages"); await Hit("do-cw"); Ok(S.S.Pages[1].Rot == 90, "rotate"); await Hit("do-dup"); Ok(S.S.Pages.Count == 9, "duplicate"); await Hit("do-del"); Ok(S.S.Pages.Count == 8, "delete"); await Hit("undo"); Ok(S.S.Pages.Count == 9, "undo"); await Hit("redo"); Ok(S.S.Pages.Count == 8, "redo"); await Hit("undo"); await Hit("undo"); await Hit("undo"); Ok(S.S.Pages.Count == 8 && S.S.Pages[1].Rot == 0, "undone"); await Hit("do-weave"); Ok(S.S.Pages[0].S != S.S.Pages[1].S, "alternate"); await Hit("undo");
        await Type_("range", "2-3"); await Hit("range-go"); Ok(S.Sel.Count == 2, "range"); await Hit("do-reverse"); Ok(S.S.Pages[1].N == 2, "reverse the chosen ones"); await Hit("undo"); await Type_("range", "1-99"); await Hit("range-go"); Ok(LastToast.Contains("8"), "wrong range explained");
        await Hit("do-blank"); Ok(S.S.Pages.Count == 9, "blank page"); await Hit("undo"); Ui.Answers.Enqueue(F("bad.pdf")); await Hit("add"); await Quiet_(); Ok(LastToast.StartsWith("bad.pdf"), "damaged file: " + LastToast); Ui.Answers.Enqueue(F("photo.png")); await Hit("add"); await Quiet_(); Ok(S.S.Pages.Count == 9, "picture as a page"); await Hit("undo");

        await Hit("tool-split"); foreach (var (how, files) in new[] { ("every", 4), ("each", 8) }) { var d = F(how); Directory.CreateDirectory(d); _split.How = how; Panel(); await Idle(); Snap_(shots, "02-split-" + how); Ui.Answers.Enqueue(d); await Hit("split-go"); await Until(() => !Asking && Directory.GetFiles(d).Length >= files, how); Ok(Directory.GetFiles(d).Length == files && Directory.GetFiles(d).All(f => Doc.Load(File.ReadAllBytes(f)).PageList().Count == (how == "each" ? 1 : 2)), $"split {how}: {Directory.GetFiles(d).Length}"); }

        // changing the text of the document, with the mouse
        S.Sel.Clear(); S.Cur = 0; await Hit("tool-edit"); await Quiet_(); await Until(() => _sheet.Words != null, "blocks"); Snap_(shots, "03-edit"); int at = _sheet.Words!.List.FindIndex(b => string.Concat(b.Runs().Select(r => r.Item2)).Contains("customer")); Ok(at >= 0, "paragraph found"); double k = _sheet.Scale; var bx = _sheet.Words.List[at].Box; var (vx, vy) = Core.ToView(bx.X, bx.Y, P.Total, P.W, P.H); await Pull(new Point(vx * k, vy * k)); await Idle(400);
        Ok(_sheet.Ed != null, "a click opens the text"); if (_sheet.Ed == null) { _sheet.EditText(at); await Idle(400); }
        if (_sheet.Ed is { } ed) { Snap_(shots, "04-writing"); var r = ed.T.Document.Blocks.OfType<System.Windows.Documents.Paragraph>().SelectMany(p => p.Inlines.OfType<System.Windows.Documents.Run>()).First(x => x.Text.Contains("Mario")); r.Text = r.Text.Replace("Mario Finto", "Anna Prova"); await Idle(); await Hit("e-ok"); await Quiet_(); await Idle(300); Ok(P.Edits.Count == 1, "text changed"); Snap_(shots, "05-changed"); }
        _sheet.Mode = "rect"; _sheet.Refresh(); Panel(); await Idle(); await Pull(new Point(100, 300), new Point(140, 340), new Point(230, 390)); Ok(P.Items.Any(x => x.T == "rect"), "a frame drawn with the mouse"); _sheet.Mode = "pen"; _sheet.ItemId = null; _sheet.Refresh(); await Pull(new Point(80, 420), new Point(120, 400), new Point(160, 440), new Point(200, 410)); Ok(P.Items.Any(x => x.T == "pen"), "pen"); _sheet.Mode = "select"; _sheet.ItemId = null; _sheet.Refresh(); Panel();
        await Hit("do-today"); Ok(_sheet.It?.T == "text", "today's date"); await Type_("i-text", "Milan, today\nsecond line"); Ok(_sheet.It!.Text.Contains('\n'), "text of two lines"); Snap_(shots, "06-item"); await Hit("do-idup"); await Hit("do-idel"); Ui.Answers.Enqueue(F("photo.png")); await Hit("do-addpic"); await Quiet_(); Ok(_sheet.It?.T == "image", "picture added"); 
        SignDlg(); await Idle(200); Ok(Asking, "signature window"); Snap_(shots, "07-sign"); if (Find("sg-pad") is SignPad pad) { pad.Draw(new Point(60, 90), new Point(120, 40), new Point(180, 120), new Point(260, 70), new Point(340, 100)); Snap_(shots, "08-signed"); int n = P.Items.Count; await Hit("main"); await Idle(200); Ok(P.Items.Count == n + 1 && !Asking, "signature on the page"); } Snap_(shots, "09-with-signature");
        _sheet.ItemId = null; _sheet.Refresh(); _swp.Find = "customer"; _swp.By = "client"; Panel(); await Hit("swp-go"); await Until(() => !Asking && LastToast.Contains('8'), "replace"); await Quiet_(); Ok(S.S.Pages.All(p => p.Edits.Count > 0), "replaced on every page: " + LastToast);

        await Hit("tool-marks"); await Hit("sw-water"); await Type_("w-text", "Copy for BANK only, {date}"); await Hit("sw-num"); await Hit("sw-head"); await Type_("h-text", "{file}"); await Idle(400); Snap_(shots, "10-marks"); Ok(S.S.Opts.Marks.Water.On && S.S.Opts.Marks.Num.On, "marks"); await Hit("n-pos-br"); Ok(S.S.Opts.Marks.Num.Pos == "br", "place of the number");
        await Hit("tool-hide"); await Quiet_(); _hunt.Word = "Anna"; Panel(); await Hit("hunt-go"); await Until(() => !Asking, "hunt"); await Quiet_(); int hid = S.S.Pages.Sum(p => p.Items.Count(x => x.T == "hide")); Ok(hid == 9, $"found to black out: {hid}"); Snap_(shots, "11-hide");
        await Hit("tool-clean"); await Idle(300); await Hit("do-covered"); await Until(() => !Asking, "covered"); await Idle(); Snap_(shots, "12-clean"); await Hit("tool-lock"); await Hit("sw-lock"); await Hit("do-newpw"); var pw = S.S.Opts.Lock.Open; Ok(pw.Length == 23 && Strength(pw) == 4, "password made"); Snap_(shots, "13-lock"); await Hit("sw-lock"); Ok(!S.S.Opts.Lock.On, "lock off");
        await Hit("tool-pack"); await Hit("do-weigh"); await Until(() => !Asking && Find("weight") != null, "weight"); Snap_(shots, "14-pack"); await Hit("tool-turn"); Snap_(shots, "15-turn"); var im = F("im"); Directory.CreateDirectory(im); S.Sel = [S.S.Pages[0].Id, S.S.Pages[1].Id]; Panel(); Ui.Answers.Enqueue(im); await Hit("do-convert"); await Until(() => !Asking && Directory.GetFiles(im).Length >= 2, "pictures"); Ok(Directory.GetFiles(im, "*.jpg").Length == 2, "two pictures"); Ui.Answers.Enqueue(dir); await Hit("do-text"); await Until(() => !Asking && Directory.GetFiles(dir, "*.txt").Length > 0, "text"); await Idle(200); var tx = Directory.GetFiles(dir, "*.txt").Select(File.ReadAllText).FirstOrDefault() ?? ""; Ok(tx.Contains("Milan") && !tx.Contains("mario.finto") && !tx.Contains("Anna"), "text without what is blacked out"); await Hit("tool-sheet"); Snap_(shots, "16-sheet");

        await Hit("tool-lock"); await Hit("sw-lock"); await Hit("save"); await Idle(200); Ok(Asking, "save window"); Snap_(shots, "17-save"); await Type_("d-name", "final"); var o = F("out"); Directory.CreateDirectory(o); Ui.Answers.Enqueue(o); await Hit("main"); await Until(() => File.Exists(Path.Combine(o, "final.pdf")), "final file", 60); await Idle(300); Snap_(shots, "18-saved");
        if (File.Exists(Path.Combine(o, "final.pdf"))) { var b = File.ReadAllBytes(Path.Combine(o, "final.pdf")); bool shut = false; try { Doc.Load(b); } catch (PdfFail e) { shut = e.Code == "password"; } Ok(shut, "locked without the password"); var t = TextOf(b, pw); Ok(Doc.Load(b, pw).PageList().Count == 8, "eight pages"); Ok(!t.Contains("Mario Finto wrote") || !t.Contains("mario.finto@"), "blacked out words are gone"); Ok(!S.Dirty, "saved"); }
        CloseForTest(); await Idle(200); CloseNow(); await Idle(200); Ok(S.S.Pages.Count == 0, "closed"); Ui.Answers.Clear(); Ui.Answers.Enqueue(Path.Combine(o, "final.pdf")); await Hit("open"); await Idle(500); Ok(Asking, "asks the password"); Snap_(shots, "19-password"); await Type_("d-pw", "wrong password"); await Hit("main"); await Idle(700); Ok(Asking, "wrong password: asks again"); await Type_("d-pw", pw); await Hit("main"); await Quiet_(); await Idle(300); Ok(S.S.Pages.Count == 8, "opened with the password"); Snap_(shots, "20-again"); CloseNow(); await Idle();
        Prefs.Set("it"); await Idle(200); Snap_(shots, "21-start-it"); Prefs.Set(look: "dark"); await Idle(200); Snap_(shots, "22-start-dark"); OpenFiles([F("contract.pdf")]); await Quiet_(); await Idle(400); foreach (var t in Tools) { Go(t.K); await Quiet_(); await Idle(250); Snap_(shots, "30-dark-" + t.K); } MinWidth = 0; Width = 900; Height = 600; await Idle(200); Go("edit"); await Idle(200); Snap_(shots, "40-small"); Prefs.Set(look: "light"); await Idle(200); CloseNow(); await Idle(); Snap_(shots, "41-small-start");
    }
}
