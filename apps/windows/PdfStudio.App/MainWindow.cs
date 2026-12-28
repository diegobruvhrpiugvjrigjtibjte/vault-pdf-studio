using System.IO;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using VaultKit;
using static VaultKit.Say;

namespace PdfStudio;

public sealed partial class MainWindow : Shell
{
    public static readonly (string K, string Icon, string En, string It, string Hen, string Hit)[] Tools =
    [
        ("pages", "table-cells-large", "Pages", "Pagine", "Join, reorder, rotate, delete", "Unisci, riordina, ruota, elimina"), ("split", "scissors", "Split", "Dividi", "One PDF becomes many", "Da un PDF ne fai tanti"),
        ("edit", "pen-to-square", "Edit and sign", "Modifica e firma", "Change the text, sign, draw, add links", "Cambia il testo, firma, disegna, metti link"), ("marks", "stamp", "Numbers, watermark", "Numeri, filigrana", "Page numbers, “copy for…”", "Numeri di pagina, “copia per…”"),
        ("clean", "user-secret", "Hidden data", "Dati nascosti", "See and remove author, dates, places", "Vedi ed elimina autore, date, luoghi"), ("hide", "eraser", "Black out", "Oscura", "Delete words for good, not just cover them", "Elimina davvero le parole, non le copre"),
        ("lock", "lock", "Password", "Password", "Encrypt with AES-256 or unlock", "Cifra con AES-256 o sblocca"), ("pack", "compress", "Compress", "Comprimi", "A lighter file to send", "Un file più leggero da inviare"),
        ("turn", "right-left", "Convert", "Converti", "To pictures or text, and back", "In immagini o testo, e viceversa"), ("sheet", "print", "Paper", "Foglio", "A4, two or four pages per sheet", "A4, due o quattro pagine per foglio"),
    ];
    static readonly Dictionary<string, (string en, string it)> Err = new()
    {
        ["password"] = ("The password is not right.", "La password non è giusta."), ["damaged"] = ("This file is damaged or is not a PDF.", "Questo file è danneggiato o non è un PDF."), ["memory"] = ("The file is too large for the memory of this computer. Try with fewer pages.", "Il file è troppo grande per la memoria di questo computer. Prova con meno pagine."), ["lock"] = ("The password could not be verified: no file was saved.", "Non è stato possibile verificare la password: nessun file salvato."), ["cancel"] = ("Stopped.", "Interrotto."), ["edit"] = ("This text cannot be changed.", "Questo testo non si può modificare."),
        ["write"] = ("The file could not be written there. It may be open in another program, or the folder may be protected.", "Non è stato possibile scrivere il file lì. Forse è aperto in un altro programma, oppure la cartella è protetta."), ["read"] = ("This file could not be read. It may be open in another program.", "Non è stato possibile leggere questo file. Forse è aperto in un altro programma."), ["failed"] = ("Something went wrong and nothing was saved. Try again.", "Qualcosa è andato storto e non è stato salvato niente. Riprova."),
    };
    public readonly Session S = new(); public string Tool = "pages"; readonly PagesView _grid; readonly SheetView _sheet; readonly Grid _view = new(); readonly StackPanel _rail = new(); readonly ScrollViewer _panel = new() { VerticalScrollBarVisibility = ScrollBarVisibility.Auto, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, Focusable = false }; readonly DispatcherTimer _wait = new() { Interval = TimeSpan.FromMilliseconds(400) };
    TextBox _name = null!; TextBlock _info = null!; Button _undo = null!, _redo = null!; bool _work, _leave; public SheetView Sheet => _sheet; public PagesView Pages => _grid;

    public MainWindow(string? tool) : base("Vault PDF Studio", "Assets/logo.png")
    {
        if (Tools.Any(t => t.K == tool)) Tool = tool!; _grid = new PagesView(S); _sheet = new SheetView(this); if (Tool == "hide") _sheet.Mode = "hide"; _view.Children.Add(_grid); _view.Children.Add(_sheet); _wait.Tick += (_, _) => { _wait.Stop(); S.Commit(); }; S.Changed += Info;
        _grid.SelChanged += () => { Info(); if (Tool is "pages" or "split" or "turn") Panel(); }; _grid.Opened += i => { S.Cur = i; Go("edit"); }; _grid.Do += Do; _grid.Move += MoveTo; _grid.Menu += PageMenu; PreviewKeyDown += Keys; Closing += async (_, e) => { if (!S.Dirty || _leave || Ui.Answers != null) return; e.Cancel = true; if (Asking) return; if (await Sure(T("Close without saving?", "Chiudere senza salvare?"), T("What you did here has not been saved.", "Quello che hai fatto qui non è stato salvato."), T("Close", "Chiudi"))) { _leave = true; _ = Dispatcher.BeginInvoke(Close); } }; Rebuild();
    }
    protected override string DropText => T("Drop the files here", "Lascia qui i file"); protected override void Dropped(string[] files) => OpenFiles(files);
    public static string Few(IEnumerable<string> l) => string.Join(' ', l.Take(12)); bool Single => Tool is "edit" or "hide" or "marks"; Pg P => S.Page!;
    public void Oops(Exception e) { var c = e switch { PdfFail p => p.Code, OperationCanceledException => "cancel", OutOfMemoryException => "memory", UnauthorizedAccessException or IOException => "write", _ => "failed" }; var m = Err.GetValueOrDefault(c, Err["failed"]); System.Diagnostics.Debug.WriteLine(e); if (UiTest.On && c == "failed") UiTest.Note(e.ToString()); Toast(T(m.en, m.it), c != "cancel"); }

    // ---------------------------------------------------------------- the whole window
    protected override void Rebuild() { Bar(); _sheet.Finish(false); _sheet.Navi(); Info(); _work = !_work; Show_(); }
    void Show_()
    {
        bool on = S.S.Pages.Count > 0; if (on != _work || Body.Content == null) { _work = on; if (_view.Parent is System.Windows.Controls.Panel g) g.Children.Remove(_view); if (_panel.Parent is Border b) b.Child = null; if (_rail.Parent is Border r) r.Child = null; Body.Content = on ? Work() : Start(); } if (!on) return; if (_name.Text != S.S.Name && !_name.IsKeyboardFocused) _name.Text = S.S.Name; Info(); Rail(); _grid.Visibility = Single ? Visibility.Collapsed : Visibility.Visible; _sheet.Visibility = Single ? Visibility.Visible : Visibility.Collapsed; if (Single) { _view.UpdateLayout(); _sheet.Refresh(); } else _grid.Refresh(); Panel();
    }
    public void Show_All() => Show_();
    public void After() { S.Commit(); Show_(); }
    void Wait() { _wait.Stop(); _wait.Start(); }
    UIElement Start()
    {
        var ic = new Border { Width = 60, Height = 60, CornerRadius = new CornerRadius(16), Child = Ui.Icon("file-arrow-up", 27, "OnAccent"), HorizontalAlignment = HorizontalAlignment.Center }; ic.SetResourceReference(Border.BackgroundProperty, "Accent"); var h = Ui.Text(T("Open PDFs or pictures", "Apri PDF o immagini"), 25, true); h.SetResourceReference(TextBlock.FontFamilyProperty, "Display"); var sub = Ui.Text(T("Click here, drag them onto the window or paste them", "Clicca qui, trascinali nella finestra o incollali"), 14.5, color: "Muted"); var ok = Ui.Row(8, Ui.Icon("laptop", 15, "Ok"), Ui.Text(T("They stay on your computer", "Restano sul tuo computer"), 14, true, "Ok")); foreach (FrameworkElement x in new FrameworkElement[] { h, sub, ok }) x.HorizontalAlignment = HorizontalAlignment.Center;
        var drop = new Button { Style = Ui.St("Drop"), Content = Ui.Col(0, ic, h.At(t: 16), sub.At(t: 6), ok.At(t: 16)) }.Named(T("Open PDFs or pictures", "Apri PDF o immagini")).Key("open"); drop.Click += (_, _) => Choose();
        var cards = new UniformGrid { Columns = 5, Margin = new Thickness(-6, 0, -6, 0) }; foreach (var t in Tools) { var i = Ui.Icon(t.Icon, 19, "Accent"); i.HorizontalAlignment = HorizontalAlignment.Left; var c = new Button { Style = Ui.St("Card"), Content = Ui.Col(0, i, Ui.Text(T(t.En, t.It), 14.5, true).At(t: 11), Ui.Text(T(t.Hen, t.Hit), 12.8, color: "Muted").At(t: 4)), Margin = new Thickness(6) }.Named(T(t.En, t.It)).Key("start-" + t.K); c.Click += (_, _) => { Tool = t.K; _sheet.Mode = Tool == "hide" ? "hide" : "select"; Choose(); }; cards.Children.Add(c); }
        var foot = new WrapPanel { Margin = new Thickness(0, 24, 0, 0) }; foot.Children.Add(Ui.Text(T("Nothing is kept here: when you close the app, what is open disappears. ", "Qui non viene conservato niente: quando chiudi l’app, quello che è aperto sparisce. "), 13, color: "Muted")); foreach (var (t, u) in new[] { (T("Guide", "Guida"), "guide"), ("Privacy", "privacy") }) foot.Children.Add(Ui.Link(t, () => Ui.Web($"https://pdf-studio.vaultsemplice.com/{u}/")).At(l: 10)); foot.Children.Add(Ui.Link(T("Licences", "Licenze"), Licences).At(l: 10));
        return new ScrollViewer { VerticalScrollBarVisibility = ScrollBarVisibility.Auto, Focusable = false, Content = new Border { MaxWidth = 1120, Padding = new Thickness(32, 26, 32, 34), Child = Ui.Col(0, drop, Ui.Text(T("Or start from what you need to do", "Oppure parti da quello che devi fare"), 17, true).At(0, 28, 0, 10), cards, foot) } };
    }
    void Licences() => _ = Ask<object>(T("Licences", "Licenze"), Ui.Col(12, Ui.Text($"**Vault PDF Studio {typeof(App).Assembly.GetName().Version!.ToString(3)}**\nCopyright 2026 Diego Lacarbonara\nPolyForm Noncommercial 1.0.0 " + T("with additional permissions: the app is free for everybody, also at work.", "con permessi aggiuntivi: l’app è gratuita per tutti, anche per lavoro.")), Ui.Hint(T("The pages are drawn by PDFium (Apache 2.0 and BSD licences). The icons are by Font Awesome Free (CC BY 4.0). The app runs on Microsoft .NET (MIT).", "Le pagine sono disegnate da PDFium (licenze Apache 2.0 e BSD). Le icone sono di Font Awesome Free (CC BY 4.0). L’app usa Microsoft .NET (MIT).")), Ui.Link(T("Source code on GitHub", "Codice sorgente su GitHub"), () => Ui.Web("https://github.com/diegobruvhrpiugvjrigjtibjte/vault-pdf-studio"))), null, null, () => null, width: 470);
    UIElement Work()
    {
        _name = Ui.Field(S.S.Name, s => { if (s == S.S.Name) return; S.S.Name = s; Wait(); }, "name", 100).Named(T("File name", "Nome del file")); _name.FontWeight = FontWeights.SemiBold; _name.FontSize = 15; _name.MinWidth = 90; _name.MaxWidth = 340; _name.BorderBrush = Brushes.Transparent; _name.Background = Brushes.Transparent; _info = Ui.Text("", 13.2, color: "Muted", wrap: false); _info.VerticalAlignment = VerticalAlignment.Center; AutomationProperties.SetAutomationId(_info, "info");
        _undo = Ui.Ib("rotate-left", T("Undo (Ctrl+Z)", "Annulla (Ctrl+Z)"), () => Do("undo")).Key("undo"); _redo = Ui.Ib("rotate-right", T("Redo (Ctrl+Y)", "Ripeti (Ctrl+Y)"), () => Do("redo")).Key("redo"); var right = Ui.Row(8, _undo, _redo, Ui.Btn("plus", T("Add", "Aggiungi"), Choose).Key("add"), Ui.Ib("xmark", T("Close everything", "Chiudi tutto"), () => Do("close")).Key("close"), Ui.Btn("download", T("Save", "Salva"), SaveDlg, true).Key("save")); foreach (FrameworkElement x in right.Children) x.VerticalAlignment = VerticalAlignment.Center;
        var bar = Ui.Line("a*a", _name, _info.At(l: 8), right); bar.Margin = new Thickness(12, 0, 14, 0); _name.VerticalAlignment = VerticalAlignment.Center; Border Side(UIElement c, Thickness line, double w) { var b = new Border { BorderThickness = line, Child = c, Width = w }; b.SetResourceReference(Border.BorderBrushProperty, "Line"); return b; }
        _rail.Margin = new Thickness(8); var rail = new ScrollViewer { VerticalScrollBarVisibility = ScrollBarVisibility.Hidden, Focusable = false }; if (_rail.Parent is ScrollViewer old) old.Content = null; rail.Content = _rail; var g = new Grid(); g.RowDefinitions.Add(new RowDefinition { Height = new GridLength(58) }); g.RowDefinitions.Add(new RowDefinition()); g.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto }); g.ColumnDefinitions.Add(new ColumnDefinition()); g.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        var top = new Border { BorderThickness = new Thickness(0, 1, 0, 1), Child = bar }; top.SetResourceReference(Border.BorderBrushProperty, "Line"); Grid.SetColumnSpan(top, 3); g.Children.Add(top); var a = Side(rail, new Thickness(0, 0, 1, 0), 112); var z = Side(_panel, new Thickness(1, 0, 0, 0), 348); foreach (var (e, c) in new (UIElement, int)[] { (a, 0), (_view, 1), (z, 2) }) { Grid.SetRow(e, 1); Grid.SetColumn(e, c); g.Children.Add(e); } return g;
    }
    void Info() { if (_info == null || S.S.Pages.Count == 0) return; int n = S.S.Pages.Count, k = S.Sel.Count; _undo.IsEnabled = S.CanUndo; _redo.IsEnabled = S.CanRedo; _info.Text = T($"{n} {N(n, "page", "pages")}{(k > 0 ? $", {k} selected" : "")}", $"{n} {N(n, "pagina", "pagine")}{(k > 0 ? $", {k} {N(k, "selezionata", "selezionate")}" : "")}"); }
    string _railWas = "";
    public void Rail()
    {
        if (!_work) return; var o = S.S.Opts; bool On(string k) => k switch { "marks" => o.Marks.Num.On || o.Marks.Head.On || o.Marks.Water.On, "lock" => o.Lock.On, "pack" => o.Pack != "none" || o.Flat, "hide" => S.S.Pages.Any(p => p.Hides), "edit" => S.S.Pages.Any(p => p.Edits.Count > 0 || p.Items.Any(x => x.T != "hide")), "sheet" => o.Paper != "" || o.Up > 1, "clean" => S.Risk && !o.Clean.Info, _ => false }; var now = Prefs.Lang + Tool + string.Concat(Tools.Select(t => On(t.K) ? '1' : '0')); if (now == _railWas && _rail.Children.Count > 0) return; _railWas = now; bool had = _rail.IsKeyboardFocusWithin; _rail.Children.Clear();
        foreach (var t in Tools)
        {
            var i = Ui.Icon(t.Icon, 18); i.HorizontalAlignment = HorizontalAlignment.Center; var x = new TextBlock { Text = T(t.En, t.It), TextWrapping = TextWrapping.Wrap, TextAlignment = TextAlignment.Center }; var g = new Grid { Children = { Ui.Col(6, i, x) } }; if (On(t.K)) { var dot = new System.Windows.Shapes.Ellipse { Width = 8, Height = 8, HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Top, Margin = new Thickness(0, 0, 18, 0) }.Ink("Accent"); g.Children.Add(dot); }
            var b = new RadioButton { Style = Ui.St("Rail"), GroupName = "rail", IsChecked = t.K == Tool, Content = g }.Named(T(t.En, t.It)).Key("tool-" + t.K); b.Checked += (_, _) => { if (Tool != t.K) Go(t.K); }; _rail.Children.Add(b); if (had && t.K == Tool) Dispatcher.BeginInvoke(DispatcherPriority.Input, () => b.Focus());
        }
    }
    public void Go(string t) { _sheet.Finish(true); Tool = t; _sheet.Mode = t == "hide" ? "hide" : "select"; _sheet.ItemId = null; _found = null; if (Single && S.Sel.Count > 0 && (S.Page == null || !S.Sel.Contains(P.Id))) S.Cur = Math.Max(0, S.S.Pages.FindIndex(p => S.Sel.Contains(p.Id))); Show_(); }

    // ---------------------------------------------------------------- opening files
    string All => T("PDF and pictures", "PDF e immagini") + "|*.pdf;*.jpg;*.jpeg;*.png;*.webp;*.gif;*.bmp;*.tif;*.tiff;*.heic|PDF|*.pdf|" + T("All files", "Tutti i file") + "|*.*";
    void Choose() { var l = Ui.Open(All, true); if (l.Length > 0) OpenFiles(l); }
    Task _opening = Task.CompletedTask; public Task Opening => _opening; public void OpenFiles(IEnumerable<string> files) { var l = files.SelectMany<string, string>(f => Directory.Exists(f) ? Directory.GetFiles(f).Where(x => System.Text.RegularExpressions.Regex.IsMatch(x, @"\.(pdf|jpe?g|png|webp|gif|bmp|tiff?|heic)$", System.Text.RegularExpressions.RegexOptions.IgnoreCase)).Order() : [f]).ToList(); var before = _opening; _opening = Run(); async Task Run() { try { await before; } catch (Exception) { } try { await OpenAll(l); } catch (Exception e) { Oops(e); } } }
    async Task OpenAll(List<string> files)
    {
        int had = S.S.Pages.Count; var bad = new List<(string name, string code)>(); Source? last = null;
        foreach (var f in files)
        {
            var name = Path.GetFileName(f); string pw = ""; bool again = false;
            while (true)
            {
                string code; Loading(T("Opening ", "Apro ") + name); try { last = await S.Add(f, pw); _ = Inspect(last); break; } catch (PdfFail e) { code = e.Code; } catch (Exception e) when (e is IOException or UnauthorizedAccessException) { code = "read"; } catch (OutOfMemoryException) { code = "memory"; } catch (Exception e) { if (UiTest.On) UiTest.Note(e.ToString()); code = "damaged"; } finally { Loading(null); }
                if (code != "password") { bad.Add((name, code)); break; } var r = await AskPassword(name, again); again = true; if (r == null) break; pw = r;
            }
        }
        if (S.S.Pages.Count != had) { S.Commit(); if (had == 0) S.Dirty = false; Show_(); if (last!.Locked) Toast(T("Password removed from the copy you are working on. Do it only with documents that are yours or that you may change.", "Password tolta dalla copia su cui lavori. Fallo solo con documenti tuoi o che puoi modificare.")); }
        if (bad.Count > 0) { var m = Err.GetValueOrDefault(bad[0].code, Err["damaged"]); Toast($"{bad[0].name}: {T(m.en, m.it)}", true); }
    }
    async Task Inspect(Source s) { await S.Look(s); if (Tool == "clean") Panel(); Rail(); }
    Task<string?> AskPassword(string name, bool again) { var pw = ""; var f = Ui.Secret("", x => pw = x, "d-pw", out var focus); return Ask(T("This file is locked", "Questo file è protetto"), Ui.Col(14, Ui.Hint(T($"Write the password of **{name}**. It is used only here, on your computer.", $"Scrivi la password di **{name}**. Serve solo qui, sul tuo computer.")), Ui.Labelled("Password", f), again ? Ui.Text(T(Err["password"].en, Err["password"].it), 13.5, true, "Bad") : null), T("Open", "Apri"), "unlock", () => pw == "" ? null : pw, focus, width: 460); }

    // ---------------------------------------------------------------- what can be done
    bool Need() { if (S.Sel.Count > 0) return true; Toast(T("Choose one or more pages first: click on them.", "Prima scegli una o più pagine: cliccaci sopra."), true); return false; }
    void MoveTo(int to) { if (!Need()) return; var l = S.S.Pages; S.S.Pages = [.. l.Take(to).Where(p => !S.Sel.Contains(p.Id)), .. S.Chosen, .. l.Skip(to).Where(p => !S.Sel.Contains(p.Id))]; After(); }
    static Pg Twin(Pg p) => new() { S = p.S, N = p.N, R0 = p.R0, Rot = p.Rot, W = p.W, H = p.H, Flat = p.Flat, Edits = [.. p.Edits], Items = [.. p.Items.Select(x => x.Copy())] };
    public void Do(string what)
    {
        if (what is not ("undo" or "redo") && _wait.IsEnabled) { _wait.Stop(); S.Commit(); } var pages = S.S.Pages; void Sel(IEnumerable<Pg> l) { S.Sel = [.. l.Select(p => p.Id)]; _grid.Marks(); Info(); if (Tool is "pages" or "split" or "turn") Panel(); }
        void Rot(int a) { if (!Need()) return; foreach (var p in S.Chosen) p.Rot = Core.Turn(p.Rot + a); After(); }
        switch (what)
        {
            case "cw": Rot(90); break; case "ccw": Rot(-90); break; case "add": Choose(); break; case "save": SaveDlg(); break; case "close": CloseAll(); break;
            case "undo": case "redo": _ = Undo(what == "undo"); break;
            case "del": { if (!Need()) return; int n = S.Sel.Count; if (n == pages.Count) { Toast(T("A PDF needs at least one page.", "Un PDF deve avere almeno una pagina."), true); return; } S.S.Pages = [.. pages.Where(p => !S.Sel.Contains(p.Id))]; S.Sel.Clear(); S.Cur = Math.Min(S.Cur, S.S.Pages.Count - 1); After(); Toast(T($"{n} {N(n, "page", "pages")} deleted: Undo brings back everything.", $"{n} {N(n, "pagina eliminata", "pagine eliminate")}: con Annulla torna tutto.")); break; }
            case "keep": if (!Need()) return; S.S.Pages = S.Chosen; S.Sel.Clear(); S.Cur = 0; After(); break;
            case "dup": if (!Need()) return; if (pages.Count + S.Sel.Count > Core.MaxPages) { Oops(new PdfFail("memory")); return; } S.S.Pages = [.. pages.SelectMany(p => S.Sel.Contains(p.Id) ? new[] { p, Twin(p) } : [p])]; After(); break;
            case "blank": { int i = S.Sel.Count > 0 ? pages.FindLastIndex(p => S.Sel.Contains(p.Id)) : Single ? S.Cur : pages.Count - 1; var (w, h) = i >= 0 ? pages[i].Dims : (595.28, 841.89); pages.Insert(i + 1, new Pg { S = -1, W = w, H = h }); After(); break; }
            case "all": Sel(pages); break; case "none": Sel([]); break; case "flip": Sel(pages.Where(p => !S.Sel.Contains(p.Id)).ToList()); break; case "odd": Sel(pages.Where((_, i) => i % 2 == 0)); break; case "even": Sel(pages.Where((_, i) => i % 2 == 1)); break;
            case "reverse": if (S.Sel.Count > 1) { var l = new Queue<Pg>(S.Chosen.AsEnumerable().Reverse()); S.S.Pages = [.. pages.Select(p => S.Sel.Contains(p.Id) ? l.Dequeue() : p)]; } else pages.Reverse(); After(); break;
            case "first": MoveTo(0); break; case "last": MoveTo(pages.Count); break; case "back": if (Need()) MoveTo(Math.Max(0, pages.FindIndex(p => S.Sel.Contains(p.Id)) - 1)); break; case "on": if (Need()) MoveTo(Math.Min(pages.Count, pages.FindLastIndex(p => S.Sel.Contains(p.Id)) + 2)); break;
            case "weave": { var a = pages.Where(p => p.S == pages[0].S).ToList(); var b = pages.Where(p => p.S != pages[0].S).ToList(); if (b.Count == 0) { Toast(T("Add a second file first: useful for sheets scanned one side at a time.", "Prima aggiungi un secondo file: serve per i fogli scansionati un lato alla volta."), true); return; } var l = new List<Pg>(); for (int i = 0; i < Math.Max(a.Count, b.Count); i++) { if (i < a.Count) l.Add(a[i]); if (i < b.Count) l.Add(b[i]); } S.S.Pages = l; After(); break; }
            case "edit": case "hide": S.Cur = Math.Max(0, pages.FindIndex(p => S.Sel.Contains(p.Id))); Go(what); break;
            case "extract": if (Need()) { var l = Enumerable.Range(0, pages.Count).Where(i => S.Sel.Contains(pages[i].Id)).ToList(); _ = Deliver([(Named(l), l)], 0); } break; case "picture": if (Need()) _ = Convert("png", 150); break;
            case "idel": P.Items.RemoveAll(x => x.Id == _sheet.ItemId); _sheet.ItemId = null; After(); break;
            case "idup": if (_sheet.It is { } it) { var n = it.Copy(true); n.X += 12; n.Y += 12; if (P.Items.Count < Core.MaxItems) { P.Items.Add(n); _sheet.ItemId = n.Id; After(); } } break;
            case "ifront": if (_sheet.It is { } fr) { P.Items.Remove(fr); P.Items.Add(fr); After(); } break;
            case "iall": if (_sheet.It is { } x) { var (W, H) = P.Dims; var at = Core.ToView(x.X, x.Y, P.Total, P.W, P.H); foreach (var p in pages) { if (p == P || p.Items.Count >= Core.MaxItems) continue; var (w, h) = p.Dims; var n = x.Copy(true); (n.X, n.Y) = Core.FromView(at.x / W * w, at.y / H * h, p.Total, p.W, p.H); n.A = x.A + P.Total - p.Total; p.Items.Add(n); } After(); Toast(T("Added to every page.", "Aggiunto a tutte le pagine.")); } break;
            case "unhide": foreach (var p in pages) p.Items.RemoveAll(t => t.T == "hide"); _sheet.ItemId = null; After(); break;
            case "melt": foreach (var p in pages) if (_found!.Any(f => f.id == p.Id)) p.Flat = true; _found = null; After(); Toast(T("Done: those pages will be saved as pictures.", "Fatto: quelle pagine verranno salvate come immagini.")); break;
        }
    }
    async Task Undo(bool back) { if (_wait.IsEnabled) { _wait.Stop(); S.Commit(); } _sheet.Finish(false); await Pending; if (back ? S.Undo() : S.Redo()) { _sheet.ItemId = null; Show_(); } }
    async void CloseAll() { if (S.Dirty && !await Sure(T("Close everything?", "Chiudere tutto?"), T("What you did here has not been saved.", "Quello che hai fatto qui non è stato salvato."), T("Close everything", "Chiudi tutto"))) return; CloseNow(); }
    public void CloseNow() { _wait.Stop(); _sheet.Finish(false); S.Close(); _sheet.ItemId = null; _sheet.Mode = "select"; _sheet.Zoom = 1; Tool = "pages"; _found = null; Show_(); }

    // ---------------------------------------------------------------- the text of the document
    public Task Pending = Task.CompletedTask;
    public Task Later(Pg p, PageBlocks d, List<Change> list, bool quiet = false)
    {
        var before = Pending; return Pending = Run(); async Task Run() { try { await before; } catch (Exception) { } _sheet.Busy = true; try { if (S.S.Pages.Find(x => x.Id == p.Id) is { } q) { await S.Change(q, d, list); S.Commit(); _sheet.Refresh(); Info(); Rail(); await _sheet.Ready; if (_sheet.Ed == null) Panel(); if (!quiet) Toast(T("Text changed.", "Testo modificato.")); } } catch (Exception e) { Oops(e); _sheet.Refresh(); Panel(); } finally { _sheet.Busy = false; } }
    }
    async void SwapAll()
    {
        static string Flat(string t) => System.Text.RegularExpressions.Regex.Replace(t.Normalize(System.Text.NormalizationForm.FormKC).ToLowerInvariant(), @"[\s\u00ad-]+", ""); var want = Flat(_swp.Find); int n = 0, no = 0; var on = new SortedSet<int>(); var other = new HashSet<string>(); var none = new HashSet<string>(); await Pending;
        await Busy<object>(T("Replacing…", "Sostituisco…"), async (say, stop) =>
        {
            for (int i = 0; i < S.S.Pages.Count; i++)
            {
                say(T("Replacing…", "Sostituisco…"), (double)i / S.S.Pages.Count); stop.ThrowIfCancellationRequested(); var p = S.S.Pages[i]; if (p.S < 0 || !Flat((await S.Words(p)).text).Contains(want)) continue; var d = await S.BlocksOf(p); var list = new List<Change>(); int k = 0;
                foreach (var b in d.List) { if (Blocks.Swap(b, _swp.Find.Trim(), _swp.By, _swp.Whole, _swp.Exact) is not { } r) continue; if (b.Locked) { no += r.n; continue; } if (Blocks.Rewrite(b, r.runs) is not { } c) continue; list.Add(c); k += r.n; other.UnionWith(c.Other); none.UnionWith(c.None); } if (list.Count == 0) continue; try { await S.Change(p, d, list); n += k; on.Add(i); } catch (PdfFail) { no += k; }
            }
            return true;
        }, Oops);
        if (n > 0) { S.Commit(); if (!on.Contains(S.Cur)) S.Cur = on.Min; Show_(); Toast(T($"{n} replaced on {on.Count} {N(on.Count, "page", "pages")}." + (other.Count > 0 ? $" Some letters are not in the font of the PDF ({Few(other)}): those words use a similar one." : "") + (none.Count > 0 ? $" Left out: {Few(none)}" : ""), $"{n} {N(n, "sostituzione", "sostituzioni")} in {on.Count} {N(on.Count, "pagina", "pagine")}." + (other.Count > 0 ? $" Alcune lettere non sono nel carattere del PDF ({Few(other)}): quelle parole ne usano uno simile." : "") + (none.Count > 0 ? $" Lettere saltate: {Few(none)}" : ""))); }
        else Toast(no > 0 ? T("Found, but this text cannot be changed.", "Trovato, ma questo testo non si può modificare.") : T("Not found. Words inside pictures and form fields are not searched.", "Non trovato. Le parole dentro immagini e campi dei moduli non vengono cercate."), true);
    }
    async void HuntAll()
    {
        var was = S.S.Pages.ToDictionary(p => p.Id, p => p.Items.Count); var text = T("Reading the pages…", "Sto leggendo le pagine…"); var r = await Busy<Tuple<int, SortedSet<int>, int>>(text, async (say, stop) => { var (n, l, t) = await S.Hunt(_hunt.Kinds, _hunt.Word, k => say(text, k), stop); return Tuple.Create(n, l, t); }, e => { foreach (var p in S.S.Pages) if (p.Items.Count > was[p.Id]) p.Items.RemoveRange(was[p.Id], p.Items.Count - was[p.Id]); Oops(e); }); if (r == null) return;
        if (r.Item1 > 0) { S.Commit(); S.Cur = r.Item2.Min; Show_(); Toast(T($"{r.Item1} found on {r.Item2.Count} {N(r.Item2.Count, "page", "pages")}. Look through them before saving.", $"{r.Item1} {N(r.Item1, "trovato", "trovati")} in {r.Item2.Count} {N(r.Item2.Count, "pagina", "pagine")}. Riguardali prima di salvare.")); } else if (r.Item3 > 0) Toast(T("Nothing found.", "Non ho trovato niente.")); else Toast(T("These pages contain no text, they are pictures: draw the boxes by hand.", "Queste pagine non contengono testo, sono immagini: disegna i rettangoli a mano."), true);
    }
    async void CoveredAll() { var text = T("Comparing what is seen with what is written…", "Confronto quello che si vede con quello che c’è scritto…"); var r = await Busy(text, (say, stop) => S.Covered(k => say(text, k), stop), Oops); if (r != null) { _found = r; Panel(); } }

    // ---------------------------------------------------------------- menus of the right button
    void Pop(params MenuRow?[] l) { var m = Ui.Menu(l); m.PlacementTarget = this; m.Placement = PlacementMode.MousePoint; m.IsOpen = true; LastMenu = m; }
    public ContextMenu? LastMenu; MenuRow Mr(string what, string icon, string en, string it, string keys = "", bool off = false) => new(icon, T(en, it), () => Do(what), keys, off); string Del => T("Del", "Canc");
    public void PageMenu(int? page)
    {
        if (page != null) Pop(Mr("edit", "pen-to-square", "Open and edit", "Apri e modifica"), Mr("hide", "eraser", "Black out something", "Oscura qualcosa"), null, Mr("ccw", "rotate-left", "Rotate left", "Ruota a sinistra", T("Shift+R", "Maiusc+R")), Mr("cw", "rotate-right", "Rotate right", "Ruota a destra", "R"), Mr("dup", "clone", "Duplicate", "Duplica", "Ctrl+D"), Mr("blank", "file", "Blank page after", "Pagina bianca dopo"), Mr("first", "arrow-up", "Move to the beginning", "Sposta all’inizio"), Mr("last", "arrow-down", "Move to the end", "Sposta alla fine"), null, Mr("extract", "download", "Save only these", "Salva solo queste"), Mr("picture", "image", "Save as a picture", "Salva come immagine"), null, Mr("del", "trash", "Delete", "Elimina", Del, S.Sel.Count == S.S.Pages.Count));
        else Pop(Mr("add", "plus", "Add files", "Aggiungi file"), Mr("blank", "file", "Blank page", "Pagina bianca"), null, Mr("all", "list-check", "Select all", "Seleziona tutto", "Ctrl+A"), Mr("reverse", "arrow-down-1-9", "Reverse order", "Inverti l’ordine"), null, Mr("undo", "rotate-left", "Undo", "Annulla", "Ctrl+Z", !S.CanUndo), Mr("redo", "rotate-right", "Redo", "Ripeti", "Ctrl+Y", !S.CanRedo), null, Mr("save", "download", "Save", "Salva", "Ctrl+S"), Mr("close", "xmark", "Close everything", "Chiudi tutto"));
    }
    public void ItemMenu() => Pop(Mr("idup", "clone", "Duplicate", "Duplica"), Mr("iall", "copy", "On every page", "Su tutte le pagine"), Mr("ifront", "arrow-up", "Bring to front", "Porta in primo piano"), null, Mr("idel", "trash", "Delete", "Elimina", Del));
    public void WordMenu(int i)
    {
        var d = _sheet.Words; if (d == null) return; var b = d.List[i]; var p = P; Pop(new("i-cursor", T("Change this text", "Modifica questo testo"), () => _sheet.EditText(i)), new("trash", T("Delete this text", "Elimina questo testo"), () => { if (b.Locked) Oops(new PdfFail("edit")); else _ = Later(p, d, [Blocks.Gone(b)]); }), new("eraser", T("Black it out", "Oscuralo"), () => { if (p.Items.Count >= Core.MaxItems) return; p.Items.Add(new Item { T = "hide", X = b.Box.X, Y = b.Box.Y, W = b.Box.W + 4, H = b.Box.H + 3, A = b.Box.A }); S.Commit(); Go("hide"); }), null, Mr("undo", "rotate-left", "Undo", "Annulla", "Ctrl+Z", !S.CanUndo));
    }

    // ---------------------------------------------------------------- keyboard
    void Keys(object _, KeyEventArgs e)
    {
        if (Asking) return; var m = Keyboard.Modifiers; bool c = m.HasFlag(ModifierKeys.Control), shift = m.HasFlag(ModifierKeys.Shift), alt = m.HasFlag(ModifierKeys.Alt); var k = e.Key == Key.System ? e.SystemKey : e.Key; void Run(Action f) { e.Handled = true; f(); } var focus = Keyboard.FocusedElement; if (c && k == Key.O) { Run(Choose); return; } if (S.S.Pages.Count == 0) { if (c && k == Key.V) Run(Paste); return; } if (focus is RichTextBox) return; if (_sheet.Ed != null) { if (k == Key.Escape) { Run(() => _sheet.Finish(false)); return; } if (c && k == Key.Enter) { Run(() => _sheet.Finish(true)); return; } }
        if (c && k == Key.S) { Run(SaveDlg); return; } if (focus is TextBox or PasswordBox or ComboBox or ComboBoxItem) { if (k == Key.Escape && focus is not ComboBoxItem) Run(FocusView); return; } if (c && k == Key.V) { Run(Paste); return; } if (c && k == Key.Z) { Run(() => Do(shift ? "redo" : "undo")); return; } if (c && k == Key.Y) { Run(() => Do("redo")); return; }
        if (k == Key.Escape) { Run(() => { if (_sheet.ItemId != null || (Single && _sheet.Mode != (Tool == "hide" ? "hide" : "select"))) { _sheet.ItemId = null; _sheet.Mode = Tool == "hide" ? "hide" : "select"; _sheet.Refresh(); Panel(); } else Do("none"); }); return; } bool arrow = k is Key.Left or Key.Right or Key.Up or Key.Down;
        if (Single)
        {
            var it = _sheet.It; if (it != null && k is Key.Delete or Key.Back && it != null) { Run(() => Do("idel")); return; } if (focus is Slider or RadioButton) return; if (it != null && arrow) { Run(() => { double s = shift ? 10 : 1; var (x, y) = Core.ToView(it.X, it.Y, P.Total, P.W, P.H); x += k == Key.Right ? s : k == Key.Left ? -s : 0; y += k == Key.Down ? s : k == Key.Up ? -s : 0; (it.X, it.Y) = Core.FromView(x, y, P.Total, P.W, P.H); _sheet.Repaint(); Wait(); }); return; }
            if (k is Key.PageDown or Key.Right) Run(() => _sheet.TurnTo(S.Cur + 1)); else if (k is Key.PageUp or Key.Left) Run(() => _sheet.TurnTo(S.Cur - 1)); else if (c && k is Key.OemPlus or Key.Add && c) Run(() => _sheet.ZoomTo(_sheet.Zoom * 1.25)); else if (c && k is Key.OemMinus or Key.Subtract && c) Run(() => _sheet.ZoomTo(_sheet.Zoom / 1.25)); else if (c && k is Key.D0 or Key.NumPad0 && c) Run(() => _sheet.ZoomTo(1)); return;
        }
        if (c && k == Key.A) Run(() => Do("all")); else if (c && k == Key.D) Run(() => Do("dup")); else if (alt && k is Key.Left or Key.Right && alt) Run(() => Do(k == Key.Left ? "back" : "on")); else if (focus is ButtonBase) return; else if (k is Key.Delete or Key.Back) Run(() => Do("del")); else if (k == Key.R && !c) Run(() => Do(shift ? "ccw" : "cw"));
    }
    void FocusView() { if (Single) _sheet.FocusSheet(); else _grid.Focus(); }
    /// <summary>Files or a picture copied in another program.</summary>
    void Paste()
    {
        try
        {
            if (Clipboard.ContainsFileDropList()) OpenFiles(Clipboard.GetFileDropList().Cast<string>()); else if (Clipboard.ContainsImage() && Clipboard.GetImage() is { } im) { var b = WinSystem.Read(im); if (b.Rgba.Where((_, i) => i % 4 == 3).All(a => a == 0)) for (int i = 3; i < b.Rgba.Length; i += 4) b.Rgba[i] = 255; var bytes = Engine.Sys.Png(b); if (Single && Tool == "edit") { PutPicture(bytes, b, 220); return; } _ = AddPicture(bytes); }
        }
        catch (System.Runtime.InteropServices.COMException) { }
    }
    async Task AddPicture(byte[] png) { int had = S.S.Pages.Count; try { var s = await S.AddBytes(T("Picture", "Immagine") + ".png", png, ""); S.Commit(); if (had == 0) S.Dirty = false; Show_(); _ = Inspect(s); } catch (Exception e) { Oops(e); } }
}
