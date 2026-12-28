using System.Globalization;
using System.Windows;
using System.Windows.Automation.Peers;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using VaultKit;
using static VaultKit.Say;

namespace PdfStudio;

/// <summary>All the pages together. Only the ones that can be seen exist, so a document of thousands of pages stays quick.</summary>
public sealed class PagesView : ScrollViewer
{
    const double Pad = 22, GapX = 14, GapY = 18, Least = 168, Foot = 32;
    readonly Session _s; readonly Canvas _c = new(); readonly Dictionary<string, PageCard> _cards = []; readonly Border _ghost, _bar; readonly TextBlock _ghostN = Ui.Text("", 14, true, "OnAccent");
    double _cw = Least, _ch = 200; int _per = 1, _focus; Point? _down; bool _drag; int _to = -1; string _downId = ""; readonly DispatcherTimer _scroll = new() { Interval = TimeSpan.FromMilliseconds(16) };
    public event Action? SelChanged; public event Action<int>? Opened; public event Action<string>? Do; public event Action<int>? Move; public event Action<int?>? Menu;

    public PagesView(Session s)
    {
        _s = s; Content = _c; Focusable = true; FocusVisualStyle = null; HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled; VerticalScrollBarVisibility = ScrollBarVisibility.Auto; SetResourceReference(BackgroundProperty, "Alt"); _c.Background = Brushes.Transparent;
        _ghost = Ui.Box(_ghostN, "Accent", 0, 9); _ghost.Padding = new Thickness(11, 6, 11, 6); _ghost.Visibility = Visibility.Collapsed; _ghost.IsHitTestVisible = false; Panel.SetZIndex(_ghost, 9); _bar = new Border { Width = 4, CornerRadius = new CornerRadius(2), Visibility = Visibility.Collapsed, IsHitTestVisible = false }; _bar.SetResourceReference(Border.BackgroundProperty, "Accent"); Panel.SetZIndex(_bar, 8); _c.Children.Add(_ghost); _c.Children.Add(_bar);
        SizeChanged += (_, e) => { if (e.WidthChanged || e.HeightChanged) Refresh(); }; ScrollChanged += (_, _) => Realise(); _scroll.Tick += (_, _) => { var p = Mouse.GetPosition(this); if (p.Y < 60) ScrollToVerticalOffset(VerticalOffset - 18); else if (p.Y > ViewportHeight - 60) ScrollToVerticalOffset(VerticalOffset + 18); else return; Dragging(); };
        System.Windows.Automation.AutomationProperties.SetName(this, T("Pages", "Pagine")); Theme.Changed += () => { foreach (var c in _cards.Values) c.InvalidateVisual(); };
    }
    Rect Place(int i) => new(Pad + i % _per * (_cw + GapX), Pad + i / _per * (_ch + GapY), _cw, _ch);
    public void Refresh()
    {
        double w = Math.Max(Least, ActualWidth - 14 - 2 * Pad); _per = Math.Max(1, (int)((w + GapX) / (Least + GapX))); _cw = Math.Floor((w - (_per - 1) * GapX) / _per); _ch = _cw - 20 + 12 + Foot + 4; int n = _s.S.Pages.Count; _c.Height = n == 0 ? 0 : 2 * Pad + (n + _per - 1) / _per * (_ch + GapY) - GapY; _focus = Math.Clamp(_focus, 0, Math.Max(0, n - 1));
        var ids = _s.S.Pages.Select(p => p.Id).ToHashSet(); foreach (var k in _cards.Keys.Where(k => !ids.Contains(k)).ToList()) { _c.Children.Remove(_cards[k]); _cards.Remove(k); } Realise(true);
    }
    void Realise(bool all = false)
    {
        if (ActualHeight == 0 || !IsVisible) return; int a = Math.Max(0, (int)((VerticalOffset - 400 - Pad) / (_ch + GapY)) * _per), z = Math.Min(_s.S.Pages.Count, ((int)((VerticalOffset + ActualHeight + 400 - Pad) / (_ch + GapY)) + 1) * _per); bool many = _s.Files.Count > 1; var seen = new HashSet<string>();
        for (int i = a; i < z; i++) { var p = _s.S.Pages[i]; seen.Add(p.Id); if (!_cards.TryGetValue(p.Id, out var c)) { _cards[p.Id] = c = new PageCard(_s); _c.Children.Add(c); } else if (!all) { if (c.Index == i) continue; } c.Set(i, many, _cw, _ch, _s.Sel.Contains(p.Id), IsKeyboardFocusWithin && i == _focus); var r = Place(i); Canvas.SetLeft(c, r.X); Canvas.SetTop(c, r.Y); }
        foreach (var k in _cards.Keys.Where(k => !seen.Contains(k)).ToList()) { _c.Children.Remove(_cards[k]); _cards.Remove(k); }
    }
    public void Marks() { foreach (var c in _cards.Values) c.Look(_s.Sel.Contains(c.Id), IsKeyboardFocused && c.Index == _focus); }
    void SetSel() { Marks(); SelChanged?.Invoke(); }
    int IndexOf(string? id) => _s.S.Pages.FindIndex(p => p.Id == id);
    public void Pick(int i, bool shift, bool ctrl)
    {
        var id = _s.S.Pages[i].Id; int a = IndexOf(_s.Anchor); if (shift && a >= 0) { if (!ctrl) _s.Sel.Clear(); for (int k = Math.Min(a, i); k <= Math.Max(a, i); k++) _s.Sel.Add(_s.S.Pages[k].Id); } else { if (!_s.Sel.Remove(id)) _s.Sel.Add(id); _s.Anchor = id; } _focus = i; SetSel();
    }
    PageCard? Hit(Point p) => _c.InputHitTest(p) as PageCard;

    // ---------------------------------------------------------------- mouse
    protected override void OnPreviewMouseLeftButtonDown(MouseButtonEventArgs e)
    {
        if (e.GetPosition(this).X > ViewportWidth) { base.OnPreviewMouseLeftButtonDown(e); return; } Focus(); var p = e.GetPosition(_c); e.Handled = true; if (Hit(p) is not { } c) { _s.Sel.Clear(); SetSel(); return; }
        if (c.ButtonAt(e.GetPosition(c)) is { } b) { var keep = _s.Sel.ToHashSet(); _s.Sel = [c.Id]; Do?.Invoke(b); _s.Sel = [.. keep.Where(x => IndexOf(x) >= 0)]; SetSel(); return; }
        if (e.ClickCount == 2) { _down = null; ReleaseMouseCapture(); Opened?.Invoke(c.Index); return; } _down = p; _downId = c.Id; _drag = false; CaptureMouse();
    }
    protected override void OnPreviewMouseMove(MouseEventArgs e)
    {
        if (_down is not { } d) { var c = Hit(e.GetPosition(_c)); foreach (var x in _cards.Values) x.Hover(x == c ? e.GetPosition(x) : null); return; } var p = e.GetPosition(_c);
        if (!_drag) { if ((p - d).Length < 7) return; if (!_s.Sel.Contains(_downId)) { _s.Sel = [_downId]; _s.Anchor = _downId; SetSel(); } _drag = true; _ghostN.Text = _s.Sel.Count.ToString(); _ghost.Visibility = Visibility.Visible; Mouse.OverrideCursor = Cursors.SizeAll; foreach (var c in _cards.Values) c.Opacity = _s.Sel.Contains(c.Id) ? .5 : 1; _scroll.Start(); } Dragging();
    }
    void Dragging()
    {
        var p = Mouse.GetPosition(_c); Canvas.SetLeft(_ghost, p.X + 12); Canvas.SetTop(_ghost, p.Y + 12); int n = _s.S.Pages.Count, row = Math.Clamp((int)((p.Y - Pad) / (_ch + GapY)), 0, (n - 1) / _per), col = Math.Clamp((int)((p.X - Pad + GapX / 2) / (_cw + GapX)), 0, _per - 1), i = Math.Min(n - 1, row * _per + col); var r = Place(i); bool right = p.X > r.X + r.Width / 2;
        _to = i + (right ? 1 : 0); _bar.Visibility = Visibility.Visible; _bar.Height = _ch - 8; Canvas.SetLeft(_bar, right ? r.Right + GapX / 2 - 2 : r.X - GapX / 2 - 2); Canvas.SetTop(_bar, r.Y + 4);
    }
    protected override void OnPreviewMouseLeftButtonUp(MouseButtonEventArgs e) { if (_down == null) { base.OnPreviewMouseLeftButtonUp(e); return; } bool d = _drag; int to = _to; int i = IndexOf(_downId); End(); e.Handled = true; if (d) Move?.Invoke(to); else if (i >= 0) Pick(i, Keyboard.Modifiers.HasFlag(ModifierKeys.Shift), Keyboard.Modifiers.HasFlag(ModifierKeys.Control)); }
    void End() { _down = null; _scroll.Stop(); if (_drag) { _drag = false; Mouse.OverrideCursor = null; _ghost.Visibility = _bar.Visibility = Visibility.Collapsed; foreach (var c in _cards.Values) c.Opacity = 1; } ReleaseMouseCapture(); }
    protected override void OnLostMouseCapture(MouseEventArgs e) { base.OnLostMouseCapture(e); if (_down != null) End(); }
    protected override void OnMouseLeave(MouseEventArgs e) { base.OnMouseLeave(e); foreach (var x in _cards.Values) x.Hover(null); }
    protected override void OnMouseRightButtonUp(MouseButtonEventArgs e) { e.Handled = true; Focus(); if (Hit(e.GetPosition(_c)) is not { } c) { Menu?.Invoke(null); return; } if (!_s.Sel.Contains(c.Id)) { _s.Sel = [c.Id]; _s.Anchor = c.Id; } _focus = c.Index; SetSel(); Menu?.Invoke(c.Index); }

    // ---------------------------------------------------------------- keyboard
    protected override void OnGotKeyboardFocus(KeyboardFocusChangedEventArgs e) { base.OnGotKeyboardFocus(e); Marks(); }
    protected override void OnLostKeyboardFocus(KeyboardFocusChangedEventArgs e) { base.OnLostKeyboardFocus(e); Marks(); }
    protected override void OnKeyDown(KeyEventArgs e)
    {
        int n = _s.S.Pages.Count; if (n == 0 || Keyboard.Modifiers.HasFlag(ModifierKeys.Alt)) return; int to = e.Key switch { Key.Left => _focus - 1, Key.Right => _focus + 1, Key.Up => _focus - _per, Key.Down => _focus + _per, Key.Home => 0, Key.End => n - 1, Key.PageUp => _focus - _per * Math.Max(1, (int)(ActualHeight / (_ch + GapY))), Key.PageDown => _focus + _per * Math.Max(1, (int)(ActualHeight / (_ch + GapY))), _ => int.MinValue };
        if (to != int.MinValue) { e.Handled = true; int from = _focus; _focus = Math.Clamp(to, 0, n - 1); if (Keyboard.Modifiers.HasFlag(ModifierKeys.Shift)) { if (IndexOf(_s.Anchor) < 0) _s.Anchor = _s.S.Pages[from].Id; Pick(_focus, true, false); } Show(_focus); Marks(); return; }
        if (e.Key == Key.Space) { e.Handled = true; Pick(_focus, Keyboard.Modifiers.HasFlag(ModifierKeys.Shift), Keyboard.Modifiers.HasFlag(ModifierKeys.Control)); } else if (e.Key == Key.Enter) { e.Handled = true; Opened?.Invoke(_focus); } else if (e.Key == Key.Apps) { e.Handled = true; var p = _s.S.Pages[_focus]; if (!_s.Sel.Contains(p.Id)) { _s.Sel = [p.Id]; SetSel(); } Menu?.Invoke(_focus); }
    }
    public void Show(int i) { var r = Place(i); if (r.Y - Pad < VerticalOffset) ScrollToVerticalOffset(r.Y - Pad); else if (r.Bottom + Pad > VerticalOffset + ViewportHeight) ScrollToVerticalOffset(r.Bottom + Pad - ViewportHeight); }
    protected override AutomationPeer OnCreateAutomationPeer() => new ScrollViewerAutomationPeer(this);
}

/// <summary>One page among the others: its picture, what was added, number, buttons.</summary>
public sealed class PageCard : FrameworkElement
{
    readonly Session _s; public int Index = -1; public string Id = ""; bool _many, _on, _focus; Point? _mouse; BitmapSource? _pic; string _have = ""; Pg? _p; static readonly (string icon, string act)[] Acts = [("rotate-left", "ccw"), ("rotate-right", "cw"), ("trash", "del")];
    public PageCard(Session s) { _s = s; Cursor = Cursors.Hand; UseLayoutRounding = true; RenderOptions.SetBitmapScalingMode(this, BitmapScalingMode.HighQuality); }
    public void Set(int i, bool many, double w, double h, bool on, bool focus) { Index = i; _p = _s.S.Pages[i]; Id = _p.Id; _many = many; Width = w; Height = h; _on = on; _focus = focus; System.Windows.Automation.AutomationProperties.SetName(this, T("Page ", "Pagina ") + (i + 1)); ToolTip = _p.S < 0 ? null : _s.Src[_p.S].Name; ToolTipService.SetInitialShowDelay(this, 900); Load(); InvalidateVisual(); }
    public void Look(bool on, bool focus) { if (on == _on && focus == _focus) return; _on = on; _focus = focus; InvalidateVisual(); }
    public void Hover(Point? p) { if (p == null && _mouse == null) return; _mouse = p; InvalidateVisual(); }
    async void Load()
    {
        var p = _p!; if (p.S < 0) { _pic = null; _have = ""; return; } var k = $"{p.Ver}:{p.Total}"; if (_have == k) return; bool same = _have.StartsWith($"{p.S}:{p.N}") && _have.EndsWith($":{p.Total}"); if (!same) _pic = null; _have = k; var (W, H) = p.Dims; double inner = 230 * VisualTreeHelper.GetDpi(this).DpiScaleX * Math.Min(1, W / H);
        try { var pic = await _s.Shot(p, Math.Max(24, (int)Math.Round(inner))); if (_have == k) { _pic = pic; InvalidateVisual(); } } catch (Exception) { if (_have == k) _have = "?"; }
    }
    Rect Sheet() { var (W, H) = _p!.Dims; double inner = Width - 20, w = W >= H ? inner : Math.Max(inner * .18, W / H * inner), h = w * H / W; return new Rect(Math.Round((Width - w) / 2), Math.Round(Height - 38 - h), Math.Round(w), Math.Round(h)); }
    Rect ButtonRect(int i) => new(Width - 10 - (Acts.Length - i) * 27, Height - 35, 27, 27);
    public string? ButtonAt(Point p) { for (int i = 0; i < Acts.Length; i++) if (ButtonRect(i).Contains(p)) return Acts[i].act; return null; }
    static void Icon(DrawingContext d, string n, Rect r, double size, Brush b) { var (w, h, _) = IconData.All[n]; double k = size / h; d.PushTransform(new MatrixTransform(k, 0, 0, k, r.X + (r.Width - w * k) / 2, r.Y + (r.Height - size) / 2)); d.DrawGeometry(b, null, Ui.Shape(n)); d.Pop(); }
    protected override void OnRender(DrawingContext d)
    {
        if (_p == null || Index >= _s.S.Pages.Count) return; var accent = Theme.B("Accent"); bool hover = _mouse != null; d.DrawRoundedRectangle(_on ? Theme.B("AccentSoft") : hover ? Theme.B("Panel") : Brushes.Transparent, _on ? new Pen(accent, 2) : null, new Rect(1, 1, Width - 2, Height - 2), 11, 11); if (_focus) d.DrawRoundedRectangle(null, new Pen(accent, 1.5) { DashStyle = new DashStyle([3, 2], 0) }, new Rect(4, 4, Width - 8, Height - 8), 8, 8);
        var r = Sheet(); for (int i = 3; i > 0; i--) d.DrawRoundedRectangle(new SolidColorBrush(Color.FromArgb((byte)(i == 1 ? 46 : 14), 11, 18, 32)), null, new Rect(r.X - i, r.Y - i + 1, r.Width + 2 * i, r.Height + 2 * i), 2, 2); d.DrawRectangle(Brushes.White, null, r); if (_pic != null) d.DrawImage(_pic, r); if (_p.S >= 0 && _have == "?") Icon(d, "triangle-exclamation", r, 22, Theme.B("Bad"));
        var (W, _) = _p.Dims; d.PushClip(new RectangleGeometry(r)); d.PushTransform(new MatrixTransform(r.Width / W, 0, 0, r.Width / W, r.X, r.Y)); Paint.Items(d, [.. _p.Items, .. _s.MarksOf(_p, Index)], _s.Assets, _p.W, _p.H, _p.Total, _pic); d.Pop(); d.Pop();
        if (_on || hover) { var b = new Rect(r.X + 6.5, r.Y + 6.5, 21, 21); d.DrawRoundedRectangle(_on ? Fixed : Brushes.White, new Pen(_on ? Fixed : Edge, 1.5), b, 6, 6); if (_on) Icon(d, "check", b, 12, Brushes.White); }
        double x = 12; if (_many && _p.S >= 0) { d.DrawEllipse(new SolidColorBrush(Ui.Hex(_s.Src[_p.S].Tag)), null, new Point(x + 4.5, Height - 21), 4.5, 4.5); x += 15; } var t = new FormattedText((Index + 1).ToString(), CultureInfo.InvariantCulture, FlowDirection.LeftToRight, new Typeface(new FontFamily("Segoe UI Variable Text, Segoe UI"), FontStyles.Normal, FontWeights.SemiBold, FontStretches.Normal), 13.5, Theme.B("Text"), VisualTreeHelper.GetDpi(this).PixelsPerDip); d.DrawText(t, new Point(x, Height - 21 - t.Height / 2));
        if (hover) for (int i = 0; i < Acts.Length; i++) { var q = ButtonRect(i); bool h = q.Contains(_mouse!.Value); if (h) d.DrawRoundedRectangle(Theme.B("Line"), null, q, 6, 6); Icon(d, Acts[i].icon, q, 12.5, Theme.B(h ? "Text" : "Muted")); }
    }
    static readonly Brush Fixed = new SolidColorBrush(Color.FromRgb(31, 94, 255)), Edge = new SolidColorBrush(Color.FromRgb(139, 149, 168));
    protected override AutomationPeer OnCreateAutomationPeer() => new FrameworkElementAutomationPeer(this);
}
