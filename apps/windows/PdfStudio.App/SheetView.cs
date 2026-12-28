using System.IO;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Automation.Peers;
using System.Windows.Controls;
using System.Windows.Documents;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using VaultKit;
using static VaultKit.Say;

namespace PdfStudio;


/// <summary>One page, large: here one writes, draws, moves, signs and changes the words of the document.</summary>
public sealed class SheetView : Grid
{
    public static readonly string[] Drawn = ["rect", "oval", "line", "arrow", "pen", "mark", "link"];
    readonly MainWindow _w; Session S => _w.S; readonly ScrollViewer _v = new() { HorizontalScrollBarVisibility = ScrollBarVisibility.Auto, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, Focusable = true, FocusVisualStyle = null }; readonly Canvas _sheet = new() { ClipToBounds = false }; readonly Image _pic = new() { Stretch = Stretch.Fill, IsHitTestVisible = false }; readonly Over _over; readonly Border _paper = new() { Background = Brushes.White };
    public string Mode = "select"; public string? ItemId; public double Zoom = 1; public (string Color, double Line) Ink = ("#d11a2a", 2); public (double Size, string Font, bool Bold, string Color) Last = (14, "sans", false, "#111111"); string _key = ""; int _have, _big; double _k = 1; bool _busy; readonly TextBox _n; readonly TextBlock _t = Ui.Text("", 13, color: "Muted", wrap: false); readonly Button _z;

    public SheetView(MainWindow w)
    {
        _w = w; _over = new Over(this); SetResourceReference(BackgroundProperty, "Alt"); RenderOptions.SetBitmapScalingMode(_pic, BitmapScalingMode.HighQuality); _paper.Effect = new System.Windows.Media.Effects.DropShadowEffect { BlurRadius = 14, ShadowDepth = 2, Direction = 270, Opacity = .24, Color = Color.FromRgb(11, 18, 32) };
        foreach (var e in new UIElement[] { _paper, _pic, _over }) _sheet.Children.Add(e); var host = new Grid { Background = Brushes.Transparent, Children = { _sheet } }; _sheet.Margin = new Thickness(24, 24, 24, 72); _sheet.HorizontalAlignment = HorizontalAlignment.Center; _sheet.VerticalAlignment = VerticalAlignment.Center; _v.Content = host; host.MouseLeftButtonDown += (_, e) => { if (e.Source == host) { Finish(true); if (ItemId != null) { ItemId = null; Refresh(); _w.Panel(); } _v.Focus(); } }; Children.Add(_v);
        _v.SizeChanged += (_, _) => { if (IsVisible) Refresh(); }; _v.PreviewMouseWheel += (_, e) => { if (Keyboard.Modifiers != ModifierKeys.Control) return; e.Handled = true; ZoomTo(Zoom * (e.Delta > 0 ? 1.12 : 0.89), true); };
        _n = new TextBox { Style = Ui.St("Field"), Width = 46, MinHeight = 32, Height = 32, Padding = new Thickness(2, 0, 2, 0), HorizontalContentAlignment = HorizontalAlignment.Center }.Key("nav-n"); _n.LostKeyboardFocus += (_, _) => { if (int.TryParse(_n.Text, out var i)) { if (i - 1 != S.Cur) TurnTo(i - 1); } _n.Text = (S.Cur + 1).ToString(); }; _n.KeyDown += (_, e) => { if (e.Key == Key.Enter) { e.Handled = true; _v.Focus(); } };
        _z = new Button { Style = Ui.St("Link"), MinWidth = 54, HorizontalContentAlignment = HorizontalAlignment.Center }.Key("zoom-n"); _z.Click += (_, _) => ZoomTo(1); _z.SetResourceReference(Control.ForegroundProperty, "Text"); Navi();
    }
    Border? _navi;
    public void Navi()
    {
        if (_navi != null) { ((StackPanel)_navi.Child).Children.Clear(); Children.Remove(_navi); } _n.Named(T("Page", "Pagina")); _z.Tip(T("Fit the page", "Adatta la pagina")); var sep = new Border { Width = 1, Height = 22, Margin = new Thickness(4, 0, 4, 0) }; sep.SetResourceReference(Border.BackgroundProperty, "Line"); _t.VerticalAlignment = VerticalAlignment.Center; _t.Margin = new Thickness(6, 0, 6, 0); _n.VerticalAlignment = VerticalAlignment.Center; _z.VerticalAlignment = VerticalAlignment.Center;
        _navi = Ui.Box(Ui.Row(0, Ui.Ib("chevron-left", T("Previous page", "Pagina precedente"), () => TurnTo(S.Cur - 1)).Key("nav-p"), _n, _t, Ui.Ib("chevron-right", T("Next page", "Pagina successiva"), () => TurnTo(S.Cur + 1)).Key("nav-x"), sep, Ui.Ib("magnifying-glass-minus", T("Smaller", "Rimpicciolisci"), () => ZoomTo(Zoom / 1.25)), _z, Ui.Ib("magnifying-glass-plus", T("Larger", "Ingrandisci"), () => ZoomTo(Zoom * 1.25)).Key("zoom-i")), "Panel", 4, 12, "BorderStrong"); _navi.HorizontalAlignment = HorizontalAlignment.Center; _navi.VerticalAlignment = VerticalAlignment.Bottom; _navi.Margin = new Thickness(0, 0, 0, 18); _navi.Effect = new System.Windows.Media.Effects.DropShadowEffect { BlurRadius = 18, ShadowDepth = 4, Direction = 270, Opacity = .16 }; Children.Add(_navi);
    }
    public Pg P => S.Page!; public Item? It => S.Page?.Items.Find(x => x.Id == ItemId); public PageBlocks? Words => _w.Tool == "edit" && Mode == "select" && P.S >= 0 ? S.BlocksNow.GetValueOrDefault(P.Ver) : null; public PageBlocks? Found => P.S >= 0 ? S.BlocksNow.GetValueOrDefault(P.Ver) : null; public BitmapSource? Back => _pic.Source as BitmapSource; public double K => _k; public void FocusSheet() => _v.Focus();

    // ---------------------------------------------------------------- drawing
    public void Refresh()
    {
        if (S.Page is not { } p || _v.ActualWidth == 0) return; var (W, H) = p.Dims; _k = Math.Max(.05, Math.Min((_v.ActualWidth - 50) / W, (_v.ActualHeight - 98) / H)) * Zoom; double w = W * _k, h = H * _k; foreach (var e in new FrameworkElement[] { _sheet, _paper, _pic, _over }) { e.Width = w; e.Height = h; }
        int n = ++_big; if (!_n.IsKeyboardFocused) _n.Text = (S.Cur + 1).ToString(); _t.Text = "/ " + S.S.Pages.Count; _z.Content = Math.Round(Zoom * 100) + "%"; _over.Cursor = Mode == "text" ? Cursors.IBeam : _w.Tool == "marks" ? Cursors.Arrow : Mode is "hide" || Drawn.Contains(Mode) ? Cursors.Cross : Cursors.Arrow;
        var key = $"{p.Id},{p.Total},{p.Ver}"; if (key != _key) { if (!_key.StartsWith($"{p.Id},{p.Total},")) _pic.Source = null; _key = key; _have = 0; } _over.InvalidateVisual(); PlaceEd(); FindText(p, n); int want = Math.Min(3200, (int)Math.Round(w * VisualTreeHelper.GetDpi(this).DpiScaleX)); if (p.S < 0 || _have >= want) { Ready = Task.CompletedTask; return; } Ready = Draw(p, key, want, n);
    }
    public Task Ready = Task.CompletedTask;
    async Task Draw(Pg p, string key, int want, int n) { await Task.Delay(_have == 0 ? 1 : 60); if (n != _big) { await Ready; return; } try { var s = await S.Shot(p, want); if (_key != key) return; _pic.Source = s; _have = want; _over.InvalidateVisual(); } catch (Exception e) { _w.Oops(e); } }
    async void FindText(Pg p, int n)
    {
        if (_w.Tool != "edit" || p.S < 0 || S.BlocksNow.ContainsKey(p.Ver) || (S.Src[p.S].Picture && p.Edits.Count == 0)) return; await Task.Delay(120); if (n != _big) return; var v = p.Ver;
        try { await S.BlocksOf(p); if (_w.Tool == "edit" && S.Page == p && p.Ver == v) { _over.InvalidateVisual(); if (ItemId == null && Ed == null) _w.Panel(); } } catch (Exception) { }
    }
    public void TurnTo(int i) { Finish(true); S.Cur = Math.Clamp(i, 0, S.S.Pages.Count - 1); ItemId = null; _v.ScrollToTop(); Refresh(); _w.Panel(); }
    public void ZoomTo(double z, bool mouse = false)
    {
        var at = mouse ? Mouse.GetPosition(_v) : new Point(_v.ViewportWidth / 2, _v.ViewportHeight / 2); var o = _sheet.TranslatePoint(new Point(), _v); double fx = (at.X - o.X) / _sheet.Width, fy = (at.Y - o.Y) / _sheet.Height; Zoom = Math.Clamp(z, .5, 5); Refresh(); _v.UpdateLayout(); var q = _sheet.TranslatePoint(new Point(), _v); _v.ScrollToHorizontalOffset(_v.HorizontalOffset + q.X + fx * _sheet.Width - at.X); _v.ScrollToVerticalOffset(_v.VerticalOffset + q.Y + fy * _sheet.Height - at.Y);
    }
    public bool Busy { get => _busy; set { _busy = value; _over.IsHitTestVisible = !value; Cursor = value ? Cursors.AppStarting : null; } }
    public double Scale => _k; public void Drag(params Point[] l) { _over.Down(l[0], 1); foreach (var p in l.Skip(1)) _over.To(p); _over.Up(l[^1]); }
    public void Repaint() => _over.InvalidateVisual();

    // ---------------------------------------------------------------- adding
    public Item? Put(Item it, Point? at = null)
    {
        var p = P; if (p.Items.Count >= Core.MaxItems) { _w.Toast(T($"At most {Core.MaxItems} items per page.", $"Al massimo {Core.MaxItems} elementi per pagina."), true); return null; } var (W, H) = p.Dims; var v = at ?? new Point(W / 2, H / 3); (it.X, it.Y) = Core.FromView(Math.Clamp(v.X, 0, W), Math.Clamp(v.Y, 0, H), p.Total, p.W, p.H); it.A = -p.Total; it.Id = Core.Uid(); p.Items.Add(it); ItemId = it.Id; Mode = _w.Tool == "hide" ? "hide" : "select"; _w.After(); return it;
    }
    public void AddText(string text, Point? at = null) { var it = new Item { T = "text", Text = text, Size = Last.Size, Font = Last.Font, Bold = Last.Bold, Color = Last.Color }; if (text is "✓" or "✗") { it.Size = 18; it.Font = "sans"; } Paint.Fit(it); if (at is { } a) at = new Point(a.X + it.W / 2, a.Y); if (Put(it, at) != null) _w.FocusField("i-text", true); }

    // ---------------------------------------------------------------- the box where one changes the words of the document
    public sealed class Editor { public Pg P = null!; public PageBlocks Data = null!; public Block B = null!; public int I; public Look O = new(); public RichTextBox T = null!; public StackPanel El = null!; public Border Frame = null!; public List<SolidColorBrush> Inks = []; public bool Ready; }
    public Editor? Ed;
    public async void EditText(int i, Point? click = null)
    {
        await _w.Pending; if (S.Page is not { } p || S.BlocksNow.GetValueOrDefault(p.Ver) is not { } d || i < 0 || i >= d.List.Count) return; var b = d.List[i]; if (b.Locked) { _w.Oops(new PdfFail("edit")); return; } ItemId = null;
        var ed = new Editor { P = p, Data = d, B = b, I = i }; foreach (var s in b.Styles) ed.Inks.Add(new SolidColorBrush(Ui.Hex(s.Color))); var par = new Paragraph { Margin = default }; foreach (var (s, text) in b.Runs()) par.Inlines.Add(new Run(text) { Foreground = ed.Inks[s], Tag = s });
        var doc = new FlowDocument(par) { PagePadding = default, IsOptimalParagraphEnabled = false, IsHyphenationEnabled = false }; doc.Resources.Add(typeof(Paragraph), new System.Windows.Style(typeof(Paragraph)) { Setters = { new Setter(Block_Margin, new Thickness()) } }); var t = ed.T = new RichTextBox { Document = doc, BorderThickness = default, Padding = default, AcceptsReturn = true, AcceptsTab = false, AllowDrop = false, IsUndoEnabled = true, FocusVisualStyle = null, Template = Bare.Value, HorizontalAlignment = HorizontalAlignment.Left }.Key("txed").Named(T("Text of the document", "Testo del documento"));
        Button Bt(string icon, string? text, string name, Action go) { var x = text != null ? Ui.Btn(icon, text, go, true) : Ui.Ib(icon, name, go, 14); x.MinHeight = 34; x.Focusable = false; return x; }
        var bar = Ui.Box(Ui.Row(2, Bt("check", T("Done", "Fatto"), "", () => Finish(true)), Bt("xmark", null, T("Cancel", "Annulla"), () => Finish(false)), Bt("trash", null, T("Delete this text", "Elimina questo testo"), () => Finish(true, true))), "Panel", 4, 10, "BorderStrong"); bar.HorizontalAlignment = HorizontalAlignment.Left; bar.Margin = new Thickness(0, 6, 0, 0); bar.Cursor = Cursors.Arrow;
        ed.Frame = new Border { Child = t, BorderThickness = new Thickness(1.5), BorderBrush = new SolidColorBrush(Color.FromRgb(31, 94, 255)), Padding = new Thickness(3), Background = new SolidColorBrush(Ground(p, b)), HorizontalAlignment = HorizontalAlignment.Left }; ed.El = new StackPanel { Children = { ed.Frame, bar }, Cursor = Cursors.IBeam }; _sheet.Children.Add(ed.El); Ed = ed; _over.InvalidateVisual(); PlaceEd(); _sheet.UpdateLayout();
        CommandManager.AddPreviewExecutedHandler(t, (_, e) =>
        {
            if (e.Command is not RoutedUICommand c) return; if (c == ApplicationCommands.Paste) { e.Handled = true; try { if (Clipboard.ContainsText()) { t.Selection.Text = Clipboard.GetText().Replace("\r", ""); t.CaretPosition = t.Selection.End; } } catch (System.Runtime.InteropServices.COMException) { } }
            else if (c == EditingCommands.EnterParagraphBreak) { e.Handled = true; EditingCommands.EnterLineBreak.Execute(null, t); } else if (c.OwnerType == typeof(EditingCommands) && (c.Name.StartsWith("Toggle") && c.Name != "ToggleInsert" || c.Name.StartsWith("Align") || c.Name.StartsWith("Increase") || c.Name.StartsWith("Decrease") || c.Name.StartsWith("Apply"))) e.Handled = true;
        });
        t.PreviewKeyDown += (_, e) => { bool c = Keyboard.Modifiers.HasFlag(ModifierKeys.Control); if (e.Key == Key.Escape) { e.Handled = true; Finish(false); } else if (c && e.Key == Key.Enter) { e.Handled = true; Finish(true); } else if (c && e.Key == Key.S) { e.Handled = true; Finish(true); _w.SaveDlg(); } };
        t.Focus(); t.CaretPosition = click is { } q ? t.GetPositionFromPoint(_over.TranslatePoint(q, t), true) ?? t.Document.ContentEnd : t.Document.ContentEnd; t.TextChanged += (_, _) => _w.EdSay(); t.ContextMenuOpening += (_, e) => { t.ContextMenu = Ui.Menu(new MenuRow("scissors", T("Cut", "Taglia"), t.Cut, "Ctrl+X", t.Selection.IsEmpty), new MenuRow("copy", T("Copy", "Copia"), t.Copy, "Ctrl+C", t.Selection.IsEmpty), new MenuRow("file-lines", T("Paste", "Incolla"), () => ApplicationCommands.Paste.Execute(null, t), "Ctrl+V"), null, new MenuRow("check", T("Done", "Fatto"), () => Finish(true), "Ctrl+Enter"), new MenuRow("xmark", T("Cancel", "Annulla"), () => Finish(false), "Esc")); }; t.ContextMenu = new ContextMenu(); ed.Ready = true; _w.Panel();
    }
    static readonly DependencyProperty Block_Margin = System.Windows.Documents.Block.MarginProperty;
    static readonly Lazy<ControlTemplate> Bare = new(() => new ControlTemplate(typeof(RichTextBox)) { VisualTree = new FrameworkElementFactory(typeof(Border), "PART_ContentHost") });
    /// <summary>The colour behind the text: the one that most points of the page have there.</summary>
    Color Ground(Pg p, Block b)
    {
        if (Back is not { } bmp) return Colors.White; double k = bmp.PixelWidth / p.Dims.w; var (x, y) = Core.ToView(b.Box.X, b.Box.Y, p.Total, p.W, p.H); double r = (b.Box.A + p.Total) * Math.PI / 180, c = Math.Abs(Math.Cos(r)), q = Math.Abs(Math.Sin(r)), w = (b.Box.W * c + b.Box.H * q) * k, h = (b.Box.W * q + b.Box.H * c) * k; int x0 = (int)Math.Clamp(x * k - w / 2, 0, bmp.PixelWidth - 1), y0 = (int)Math.Clamp(y * k - h / 2, 0, bmp.PixelHeight - 1), pw = (int)Math.Clamp(w, 1, bmp.PixelWidth - x0), ph = (int)Math.Clamp(h, 1, bmp.PixelHeight - y0);
        var px = new byte[pw * ph * 4]; bmp.CopyPixels(new Int32Rect(x0, y0, pw, ph), px, pw * 4, 0); var n = new Dictionary<int, (int n, int i)>(); int step = 4 * Math.Max(1, px.Length / 320000); for (int i = 0; i < px.Length; i += step) { int v = px[i] >> 2 << 16 | px[i + 1] >> 2 << 8 | px[i + 2] >> 2; n[v] = n.TryGetValue(v, out var o) ? (o.n + 1, o.i) : (1, i); } var m = n.Values.MaxBy(v => v.n).i; return Color.FromRgb(px[m + 2], px[m + 1], px[m]);
    }
    public void PlaceEd()
    {
        if (Ed is not { } e || S.Page != e.P) return; var (b, o, p, t) = (e.B, e.O, e.P, e.T); double z = o.Size is { } os ? os / b.Styles[b.Main].Size : 1, c = Math.Cos(b.Th), q = Math.Sin(b.Th), s = b.Left, h = b.Lines[0].T; var al = o.Align ?? b.Align; var v = e.Data.View; var (x, y) = Core.ToView(s * c - h * q - v[0], v[3] - (s * q + h * c), p.Total, p.W, p.H); double lead = Math.Max(1, b.Lead * z * _k);
        var doc = t.Document; double w = Math.Max(8, (b.Limit - b.Left) * _k + 1); t.Width = w; doc.PageWidth = w; doc.LineHeight = lead; doc.LineStackingStrategy = LineStackingStrategy.BlockLineHeight; doc.TextAlignment = al switch { "center" => TextAlignment.Center, "right" => TextAlignment.Right, "justify" => TextAlignment.Justify, _ => TextAlignment.Left };
        void Face(TextElement? r, int i) { var st = b.Styles[i]; var fam = o.Font != null ? WinSystem.Fonts[o.Font] : Faces.Of(st.F); bool own = o.Font == null && Faces.Own(st.F), bold = o.Font != null ? o.Bold : st.F.Bold && !own, it = o.Font != null ? o.Italic : st.F.Italic && !own; if (r == null) { doc.FontFamily = fam; doc.FontSize = Math.Max(1, b.Size * z * _k); doc.FontWeight = bold ? FontWeights.Bold : FontWeights.Normal; doc.FontStyle = it ? FontStyles.Italic : FontStyles.Normal; return; } r.FontFamily = fam; r.FontSize = Math.Max(1, st.Size * z * _k); r.FontWeight = bold ? FontWeights.Bold : FontWeights.Normal; r.FontStyle = it ? FontStyles.Italic : FontStyles.Normal; }
        Face(null, b.Main); for (int i = 0; i < e.Inks.Count; i++) e.Inks[i].Color = Ui.Hex(o.Color ?? b.Styles[i].Color); t.CaretBrush = new SolidColorBrush(Ui.Hex(o.Color ?? b.Styles[b.Main].Color)); foreach (var r in Runs(doc)) Face(r, StyleOf(e, r)); foreach (var pa in doc.Blocks.OfType<Paragraph>()) pa.TextIndent = al is "left" or "justify" ? b.Indent * _k : 0;
        var m = new TextBlock { Text = "Hg", FontFamily = doc.FontFamily, FontSize = doc.FontSize, FontWeight = doc.FontWeight, FontStyle = doc.FontStyle, LineHeight = lead, LineStackingStrategy = LineStackingStrategy.BlockLineHeight }; m.Measure(new Size(1e4, 1e4)); double pad = 4.5; e.El.RenderTransform = new TransformGroup { Children = { new TranslateTransform(-pad, -m.BaselineOffset - pad), new RotateTransform(b.Box.A + p.Total), new TranslateTransform(x * _k, y * _k) } };
    }
    static IEnumerable<Run> Runs(FlowDocument d) { IEnumerable<Run> In(InlineCollection l) { foreach (var i in l) if (i is Run r) yield return r; else if (i is Span s) foreach (var x in In(s.Inlines)) yield return x; } return d.Blocks.OfType<Paragraph>().SelectMany(p => In(p.Inlines)); }
    static int StyleOf(Editor e, TextElement r) { int i = e.Inks.FindIndex(x => ReferenceEquals(x, r.Foreground)); if (i < 0 && r.Tag is int t) i = t; return i < 0 || i >= e.B.Styles.Count ? e.B.Main : i; }
    /// <summary>What is written in the box, with the look of every piece.</summary>
    static List<(int, string)> Typed(Editor e) { var o = new List<(int, string)>(); int last = e.B.Main; void In(InlineCollection l) { foreach (var i in l) if (i is Run r) { last = StyleOf(e, r); o.Add((last, r.Text)); } else if (i is LineBreak) o.Add((last, "\n")); else if (i is Span s) In(s.Inlines); } bool first = true; foreach (var p in e.T.Document.Blocks.OfType<Paragraph>()) { if (!first) o.Add((last, "\n")); first = false; In(p.Inlines); } return o; }
    public Change? Result() => Ed == null || !Ed.Ready ? null : Blocks.Rewrite(Ed.B, Typed(Ed), Ed.O);
    /// <summary>Closes the box; the page is written again only if something changed.</summary>
    public void Finish(bool ok, bool del = false)
    {
        if (Ed is not { } e) return; Change? r = null; try { r = del ? Blocks.Gone(e.B) : ok ? Result() : null; } catch (Exception x) { _w.Oops(x); } Ed = null; void Off() { _sheet.Children.Remove(e.El); } bool had = e.T.IsKeyboardFocusWithin; if (r == null) { Off(); if (had) _v.Focus(); if (S.Page != null && IsVisible) { Refresh(); _w.Panel(); } return; }
        e.El.IsHitTestVisible = false; e.T.IsReadOnly = true; e.El.Children[1].Visibility = Visibility.Hidden; e.Frame.BorderBrush = Brushes.Transparent; if (had) _v.Focus(); _ = After(); async Task After() { await _w.Later(e.P, e.Data, [r], r.None.Count > 0); Off(); if (r.None.Count > 0) _w.Toast(T("Left out: ", "Lettere saltate: ") + MainWindow.Few(r.None), true); } _w.Panel();
    }

    /// <summary>What lies over the page: things added, words that can be changed, handles.</summary>
    sealed class Over(SheetView v) : FrameworkElement
    {
        sealed class Drag { public string Kind = ""; public Item? It; public Point At, C, To, Fix; public double W, H, Size; public int Q, I; public bool Moved; public List<Point> Pts = []; }
        Drag? _d; int _hot = -1; Session S => v.S; static readonly Pen Blue = Freeze(new Pen(new SolidColorBrush(Color.FromRgb(31, 94, 255)), 1)); static readonly Brush Soft = Freeze(new SolidColorBrush(Color.FromArgb(18, 31, 94, 255))); static T Freeze<T>(T f) where T : Freezable { f.Freeze(); return f; }
        Point In(Point p) => new(p.X / v._k, p.Y / v._k); static Point Vw(Pg p, double x, double y) { var (a, b) = Core.ToView(x, y, p.Total, p.W, p.H); return new Point(a, b); } static void Set(Pg p, Item it, Point q) => (it.X, it.Y) = Core.FromView(q.X, q.Y, p.Total, p.W, p.H);
        static Matrix M(Pg p, double x, double y, double a) { var q = Vw(p, x, y); return Paint.Turn(a + p.Total, q.X, q.Y); } static Point Local(Matrix m, Point p) { m.Invert(); return m.Transform(p); }

        protected override void OnRender(DrawingContext d)
        {
            d.DrawRectangle(Brushes.Transparent, null, new Rect(RenderSize)); if (S.Page is not { } p) return; d.PushClip(new RectangleGeometry(new Rect(RenderSize))); d.PushTransform(new ScaleTransform(v._k, v._k)); double u = 1 / v._k;
            if (v.Words is { } w) for (int i = 0; i < w.List.Count; i++) { bool mv = _d is { Kind: "words", Moved: true } && _d.I == i; if ((i != _hot && !mv) || (v.Ed is { } e && e.Data == w && e.I == i)) continue; var b = w.List[i].Box; if (mv) d.PushTransform(new TranslateTransform(_d!.To.X - _d.At.X, _d.To.Y - _d.At.Y)); d.PushTransform(new MatrixTransform(M(p, b.X, b.Y, b.A))); d.DrawRoundedRectangle(Soft, new Pen(Blue.Brush, u), new Rect(-b.W / 2 - 1.5, -b.H / 2 - .5, b.W + 3, b.H + 1), 1.5, 1.5); d.Pop(); if (mv) d.Pop(); }
            Paint.Items(d, [.. p.Items, .. S.MarksOf(p, S.Cur)], S.Assets, p.W, p.H, p.Total, v.Back); d.Pop(); d.Pop(); if (v.It is not { } it || v._w.Tool is not ("edit" or "hide")) return; d.PushTransform(new ScaleTransform(v._k, v._k)); d.PushTransform(new MatrixTransform(M(p, it.X, it.Y, it.A))); var pen = new Pen(Blue.Brush, 1.5 * u);
            if (it.T is "line" or "arrow") foreach (var q in new[] { -1, 1 }) d.DrawEllipse(Brushes.White, pen, new Point(q * it.W / 2, 0), 6 * u, 6 * u); else { d.DrawRectangle(null, pen, new Rect(-it.W / 2 - 2 * u, -it.H / 2 - 2 * u, it.W + 4 * u, it.H + 4 * u)); double s = 10 * u; d.DrawRoundedRectangle(Brushes.White, pen, new Rect(it.W / 2 - s / 2, it.H / 2 - s / 2, s, s), 2 * u, 2 * u); } d.Pop(); d.Pop();
        }
        Item? Hit(Pg p, Point at) { for (int i = p.Items.Count - 1; i >= 0; i--) { var it = p.Items[i]; var q = Local(M(p, it.X, it.Y, it.A), at); if (Paint.Lines.Contains(it.T) ? Paint.Shape(it).StrokeContains(new Pen(Brushes.Black, Math.Max(14, it.Line)), q) : Math.Abs(q.X) <= it.W / 2 && Math.Abs(q.Y) <= it.H / 2) return it; } return null; }
        int Word(Pg p, Point at) { if (v.Words is not { } w) return -1; for (int i = w.List.Count - 1; i >= 0; i--) { var b = w.List[i].Box; var q = Local(M(p, b.X, b.Y, b.A), at); if (Math.Abs(q.X) <= b.W / 2 + 1.5 && Math.Abs(q.Y) <= b.H / 2 + .5) return i; } return -1; }
        int Grip(Pg p, Point at) { if (v.It is not { } it) return 0; var q = Local(M(p, it.X, it.Y, it.A), at); double r = 9 / v._k; if (it.T is "line" or "arrow") { foreach (var s in new[] { 1, -1 }) if ((q - new Point(s * it.W / 2, 0)).Length < r) return s; return 0; } return Math.Abs(q.X - it.W / 2) < r && Math.Abs(q.Y - it.H / 2) < r ? 2 : 0; }

        protected override void OnMouseLeftButtonDown(MouseButtonEventArgs e) { e.Handled = true; if (Down(e.GetPosition(this), e.ClickCount)) CaptureMouse(); }
        public bool Down(Point px, int clicks)
        {
            bool closing = v.Ed != null; v._v.Focus(); if (closing) { v.Finish(true); return false; } if (v._w.Tool is not ("edit" or "hide") || S.Page is not { } p) return false; var at = In(px); if (clicks == 2 && Hit(p, at) is { T: "text" }) { v._w.FocusField("i-text", true); return false; } int g = Grip(p, at), w; var it = v.It; Item? hit = null;
            if (g != 0 && it != null) { var c = Vw(p, it.X, it.Y); double r = (it.A + p.Total) * Math.PI / 180; _d = Math.Abs(g) == 1 ? new Drag { Kind = "end", It = it, At = at, Q = g, Fix = new Point(c.X - g * it.W / 2 * Math.Cos(r), c.Y - g * it.W / 2 * Math.Sin(r)) } : new Drag { Kind = "size", It = it, At = at, W = it.W, H = it.H, Size = it.Size, C = c }; }
            else if (!Drawn.Contains(v.Mode) && (hit = Hit(p, at)) != null) { v.ItemId = hit.Id; _d = new Drag { Kind = "move", It = hit, At = at, C = Vw(p, hit.X, hit.Y) }; v.Refresh(); v._w.Panel(); }
            else if (v.Mode == "text") { v.Mode = "select"; v.AddText(T("Text", "Testo"), at); return false; } else if (v.Mode == "hide" || Drawn.Contains(v.Mode)) _d = new Drag { Kind = "new", At = at, Pts = [at] }; else if ((w = Word(p, at)) >= 0) { v.ItemId = null; _d = new Drag { Kind = "words", I = w, At = at, To = at }; InvalidateVisual(); } else { if (v.ItemId != null) { v.ItemId = null; v.Refresh(); v._w.Panel(); } return false; } return true;
        }
        protected override void OnMouseMove(MouseEventArgs e) => To(e.GetPosition(this));
        public void To(Point px)
        {
            if (S.Page is not { } p) return; var at = In(px); if (_d is not { } d)
            {
                if (v._w.Tool is not ("edit" or "hide")) return; int g = Grip(p, at), hot = -1; if (g != 0) Cursor = Math.Abs(g) == 1 ? Cursors.Cross : Cursors.SizeNWSE; else if (!Drawn.Contains(v.Mode) && Hit(p, at) != null) Cursor = Cursors.SizeAll; else if (v.Mode == "text") Cursor = Cursors.IBeam; else if (v.Mode == "hide" || Drawn.Contains(v.Mode)) Cursor = Cursors.Cross; else { hot = Word(p, at); Cursor = hot >= 0 ? Cursors.IBeam : Cursors.Arrow; } if (hot != _hot) { _hot = hot; InvalidateVisual(); } return;
            }
            if (!d.Moved && (at - d.At).Length < 3 / v._k) return; d.Moved = true; var (W, H) = p.Dims; bool shift = Keyboard.Modifiers.HasFlag(ModifierKeys.Shift);
            void Seg(Item it, Point a, Point b) { it.W = Math.Max(1, (b - a).Length); it.H = 1; it.A = Math.Atan2(b.Y - a.Y, b.X - a.X) * 180 / Math.PI - p.Total; Set(p, it, new Point((a.X + b.X) / 2, (a.Y + b.Y) / 2)); } Point Snap(Point a, Point b) { if (!shift) return b; double r = Math.Round(Math.Atan2(b.Y - a.Y, b.X - a.X) / (Math.PI / 12)) * Math.PI / 12, l = (b - a).Length; return new Point(a.X + l * Math.Cos(r), a.Y + l * Math.Sin(r)); }
            if (d.Kind == "words") { d.To = at; Cursor = Cursors.SizeAll; } else if (d.Kind == "end") { var z = Snap(d.Fix, at); if (d.Q > 0) Seg(d.It!, d.Fix, z); else Seg(d.It!, z, d.Fix); } else if (d.Kind == "move") Set(p, d.It!, new Point(Math.Clamp(d.C.X + at.X - d.At.X, 0, W), Math.Clamp(d.C.Y + at.Y - d.At.Y, 0, H)));
            else if (d.Kind == "size")
            {
                var it = d.It!; double r = (it.A + p.Total) * Math.PI / 180, dx = at.X - d.At.X, dy = at.Y - d.At.Y, w = Math.Max(6, d.W + dx * Math.Cos(r) + dy * Math.Sin(r)), h = Math.Max(4, d.H - dx * Math.Sin(r) + dy * Math.Cos(r)); if (it.T is "text" or "image") { double k = Math.Max(.05, Math.Max(w / d.W, h / d.H)); w = d.W * k; h = d.H * k; if (it.T == "text") { it.Size = Math.Round(Math.Clamp(d.Size * k, 4, 300) * 10) / 10; Paint.Fit(it); w = it.W; h = it.H; } }
                it.W = w; it.H = h; double ox = (w - d.W) / 2, oy = (h - d.H) / 2; Set(p, it, new Point(d.C.X + ox * Math.Cos(r) - oy * Math.Sin(r), d.C.Y + ox * Math.Sin(r) + oy * Math.Cos(r)));
            }
            else
            {
                if (d.It == null) { if (p.Items.Count >= Core.MaxItems) return; d.It = new Item { T = v.Mode, A = -p.Total, W = 1, H = 1 }; if (v.Mode == "mark") d.It.Color = "#ffe04d"; else if (Paint.Lines.Contains(v.Mode)) (d.It.Color, d.It.Line) = v.Ink; p.Items.Add(d.It); v.ItemId = d.It.Id; } var it = d.It;
                if (it.T is "line" or "arrow") Seg(it, d.At, Snap(d.At, at));
                else if (it.T == "pen") { if (d.Pts.Count < 4000 && (at - d.Pts[^1]).Length > .8) d.Pts.Add(new Point(Math.Clamp(at.X, 0, W), Math.Clamp(at.Y, 0, H))); double a = d.Pts.Min(q => q.X), b = d.Pts.Min(q => q.Y), w = Math.Max(1, d.Pts.Max(q => q.X) - a), h = Math.Max(1, d.Pts.Max(q => q.Y) - b); it.W = w; it.H = h; it.Pts = [.. d.Pts.Select(q => (Math.Round((q.X - a) / w - .5, 4), Math.Round((q.Y - b) / h - .5, 4)))]; Set(p, it, new Point(a + w / 2, b + h / 2)); }
                else { double x1 = Math.Max(0, Math.Min(d.At.X, at.X)), y1 = Math.Max(0, Math.Min(d.At.Y, at.Y)), x2 = Math.Min(W, Math.Max(d.At.X, at.X)), y2 = Math.Min(H, Math.Max(d.At.Y, at.Y)); it.W = Math.Max(2, x2 - x1); it.H = Math.Max(2, y2 - y1); Set(p, it, new Point((x1 + x2) / 2, (y1 + y2) / 2)); }
            }
            InvalidateVisual();
        }
        protected override void OnMouseLeftButtonUp(MouseButtonEventArgs e) { e.Handled = true; Up(e.GetPosition(this)); }
        public void Up(Point px) { if (_d is not { } d) return; _d = null; ReleaseMouseCapture(); End(d, px, true); }
        protected override void OnLostMouseCapture(MouseEventArgs e) { if (_d is { } d) { _d = null; End(d, default, false); } }
        void End(Drag d, Point at, bool ok)
        {
            if (S.Page is not { } p) return; if (d.Kind == "words") { if (!ok) { InvalidateVisual(); return; } if (!d.Moved) { v.EditText(d.I, at); return; } if (v.Words is not { } t) return; var (ax, ay) = Core.FromView(d.At.X, d.At.Y, p.Total, p.W, p.H); var (zx, zy) = Core.FromView(d.To.X, d.To.Y, p.Total, p.W, p.H); _hot = -1; _ = v._w.Later(p, t, [Blocks.Shift(t.List[d.I], zx - ax, ay - zy)]); return; }
            if (d.Moved) { if (d.Kind == "new" && v._w.Tool == "edit") { if (v.Mode == "pen") v.ItemId = null; else v.Mode = "select"; } S.Commit(); v.Refresh(); v._w.Panel(); v._w.Rail(); } else if (d.Kind == "new") { v.ItemId = null; v.Refresh(); v._w.Panel(); }
        }
        protected override void OnMouseLeave(MouseEventArgs e) { if (_hot >= 0 && _d == null) { _hot = -1; InvalidateVisual(); } }
        protected override void OnMouseRightButtonUp(MouseButtonEventArgs e)
        {
            e.Handled = true; v.Finish(true); if (S.Page is not { } p) return; var at = In(e.GetPosition(this)); bool ed = v._w.Tool is "edit" or "hide"; if (ed && Hit(p, at) is { } it) { v.ItemId = it.Id; v.Refresh(); v._w.Panel(); v._w.ItemMenu(); return; } int w = ed ? Word(p, at) : -1; if (w >= 0) v._w.WordMenu(w); else v._w.PageMenu(null);
        }
        protected override AutomationPeer OnCreateAutomationPeer() => new FrameworkElementAutomationPeer(this);
    }
}

/// <summary>The font to write with: the one inside the document, the same one of Windows, or one that looks like it.</summary>
public static class Faces
{
    static readonly System.Runtime.CompilerServices.ConditionalWeakTable<PdfFont, FontFamily> Have = []; static Dictionary<string, FontFamily>? _all; static int _n; static readonly List<FileStream> Held = []; static string Flat(string s) => string.Concat(s.Where(char.IsLetterOrDigit)).ToLowerInvariant();
    /// <summary>True when the letters are those of the document itself: already bold or slanted, if they have to be.</summary>
    public static bool Own(PdfFont f) => Mine.Contains(Of(f)); static readonly HashSet<FontFamily> Mine = new(ReferenceEqualityComparer.Instance);
    /// <summary>The folders left empty by the fonts of an earlier session.</summary>
    public static void Sweep() { try { var d = System.IO.Path.Combine(System.IO.Path.GetTempPath(), "VaultPdfStudio"); if (Directory.Exists(d)) foreach (var x in Directory.GetDirectories(d)) try { Directory.Delete(x); } catch (IOException) { } } catch (Exception e) when (e is IOException or UnauthorizedAccessException) { } }
    public static FontFamily Of(PdfFont f)
    {
        if (Have.TryGetValue(f, out var r)) return r; r = Inner(f) ?? Alike(f); Have.Add(f, r); return r;
    }
    /// <summary>The font inside the document.</summary>
    static FontFamily? Inner(PdfFont f)
    {
        var name = "VaultPdf" + ++_n; if (FontFile.Make(f, name) is not { } b) return null; try
        {
            // Windows only takes a family of letters from a file: this one is temporary, and Windows deletes it by itself when the app ends, however it ends
            var dir = Directory.CreateDirectory(System.IO.Path.Combine(System.IO.Path.GetTempPath(), "VaultPdfStudio", $"{Environment.ProcessId}-{name}")); var file = System.IO.Path.Combine(dir.FullName, "f.ttf"); var hold = new FileStream(file, FileMode.CreateNew, FileAccess.ReadWrite, FileShare.ReadWrite | FileShare.Delete, 4096, FileOptions.DeleteOnClose); hold.Write(b); hold.Flush(); Held.Add(hold);
            var fam = Fonts.GetFontFamilies(new Uri(file)).FirstOrDefault(); if (fam != null && fam.GetTypefaces().Any(t => t.TryGetGlyphTypeface(out var g) && g.FontUri.LocalPath.EndsWith("f.ttf", StringComparison.OrdinalIgnoreCase))) { Mine.Add(fam); return fam; } Bad(name); return null;
        }
        catch (Exception e) when (e is IOException or FormatException or ArgumentException or NotSupportedException or InvalidOperationException or UnauthorizedAccessException) { Bad(e.Message); return null; } void Bad(string s) { if (UiTest.On) UiTest.Note("font not used: " + f.Name + " " + s); }
    }
    static FontFamily Alike(PdfFont f)
    {
        _all ??= Fonts.SystemFontFamilies.GroupBy(x => Flat(x.Source)).ToDictionary(g => g.Key, g => g.First()); var n = f.Name; int plus = n.IndexOf('+'); if (plus == 6) n = n[7..]; n = System.Text.RegularExpressions.Regex.Replace(n, @"[-,_ ]?(Bold|Italic|Oblique|Regular|Roman|Medium|Semi[Bb]old)+(MT|PS)?$|PSMT$|MT$|PS$", ""); n = System.Text.RegularExpressions.Regex.Replace(n, "(PSMT|MT|PS)$", "");
        return _all.GetValueOrDefault(Flat(n)) ?? WinSystem.Fonts.GetValueOrDefault(f.Fam, WinSystem.Fonts["sans"]);
    }
}
