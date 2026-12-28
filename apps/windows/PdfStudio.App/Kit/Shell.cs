using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Shell;
using System.Windows.Threading;
using static VaultKit.Say;

namespace VaultKit;

/// <summary>The window: name, language and look at the top; short messages, questions and progress above everything.</summary>
public abstract class Shell : Window
{
    protected readonly ContentControl Body = new() { Focusable = false }; readonly Grid _bar = new() { Height = 40 }, _root = new(), _layer = new(); readonly Border _toast = new(), _over; protected readonly Border _load; readonly TextBlock _loadName = Ui.Text("", 13.5, true, wrap: false), _overText = Ui.Text("", 22, true, "OnAccent"); readonly DispatcherTimer _timer = new(); Button _max = null!; readonly string _name; readonly ImageSource _logo;

    protected Shell(string name, string logo)
    {
        _name = Title = name; Width = 1240; Height = 820; MinWidth = 900; MinHeight = 600; WindowStartupLocation = WindowStartupLocation.CenterScreen; UseLayoutRounding = true; AllowDrop = true; SetResourceReference(BackgroundProperty, "Bg"); SetResourceReference(ForegroundProperty, "Text"); FontFamily = (FontFamily)Application.Current.FindResource("Font"); FontSize = 14; TextOptions.SetTextFormattingMode(this, TextFormattingMode.Ideal); _logo = new System.Windows.Media.Imaging.BitmapImage(new Uri($"pack://application:,,,/{logo}"));
        WindowChrome.SetWindowChrome(this, new WindowChrome { CaptionHeight = 40, ResizeBorderThickness = new Thickness(6), GlassFrameThickness = new Thickness(0, 0, 0, 1), UseAeroCaptionButtons = false, CornerRadius = new CornerRadius(0) });
        _toast.CornerRadius = new CornerRadius(10); _toast.Padding = new Thickness(18, 12, 18, 12); _toast.HorizontalAlignment = HorizontalAlignment.Center; _toast.VerticalAlignment = VerticalAlignment.Bottom; _toast.Margin = new Thickness(0, 0, 0, 74); _toast.MaxWidth = 500; _toast.Visibility = Visibility.Collapsed; _toast.IsHitTestVisible = false; System.Windows.Automation.AutomationProperties.SetLiveSetting(_toast, System.Windows.Automation.AutomationLiveSetting.Polite); _timer.Tick += (_, _) => { _timer.Stop(); _toast.Visibility = Visibility.Collapsed; };
        var spin = Ui.Icon("rotate", 15, "Accent"); spin.RenderTransformOrigin = new Point(.5, .5); var turn = new RotateTransform(); spin.RenderTransform = turn; _load = Ui.Box(Ui.Row(11, spin, _loadName), "Panel", 13, 11, "BorderStrong"); _load.HorizontalAlignment = HorizontalAlignment.Center; _load.VerticalAlignment = VerticalAlignment.Bottom; _load.Margin = new Thickness(0, 0, 0, 74); _load.MaxWidth = 460; _load.Visibility = Visibility.Collapsed; _load.IsVisibleChanged += (_, _) => turn.BeginAnimation(RotateTransform.AngleProperty, _load.IsVisible ? new DoubleAnimation(0, 360, TimeSpan.FromSeconds(1)) { RepeatBehavior = RepeatBehavior.Forever } : null);
        _over = new Border { Opacity = .94, IsHitTestVisible = false, Visibility = Visibility.Collapsed, Child = new StackPanel { VerticalAlignment = VerticalAlignment.Center, HorizontalAlignment = HorizontalAlignment.Center, Children = { Ui.Icon("file-arrow-up", 50, "OnAccent"), _overText.At(t: 16) } } }; _over.SetResourceReference(Border.BackgroundProperty, "Accent");
        _root.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto }); _root.RowDefinitions.Add(new RowDefinition()); Grid.SetRow(Body, 1); foreach (var e in new UIElement[] { _layer, _toast, _load, _over }) Grid.SetRowSpan(e, 2); foreach (var e in new UIElement[] { _bar, Body, _layer, _load, _toast, _over }) _root.Children.Add(e); Content = _root;
        SourceInitialized += (_, _) => { Theme.Frame(this); HwndSource.FromHwnd(new WindowInteropHelper(this).Handle)!.AddHook(Hook); };
        StateChanged += (_, _) => { bool z = WindowState == WindowState.Maximized; _root.Margin = z ? new Thickness(SystemParameters.WindowResizeBorderThickness.Left + 4) : default; _max.Content = z ? "\uE923" : "\uE922"; _max.Named(z ? T("Restore", "Ripristina") : T("Maximise", "Ingrandisci")); };
        int deep = 0; DragEnter += (_, e) => { if (_layer.Children.Count > 0 || !e.Data.GetDataPresent(DataFormats.FileDrop)) return; deep++; _overText.Text = DropText; _over.Visibility = Visibility.Visible; }; DragLeave += (_, _) => { if (--deep <= 0) { deep = 0; _over.Visibility = Visibility.Collapsed; } }; DragOver += (_, e) => { e.Effects = _layer.Children.Count == 0 && e.Data.GetDataPresent(DataFormats.FileDrop) ? DragDropEffects.Copy : DragDropEffects.None; e.Handled = true; };
        Drop += (_, e) => { deep = 0; _over.Visibility = Visibility.Collapsed; if (_layer.Children.Count == 0 && e.Data.GetData(DataFormats.FileDrop) is string[] f) Dropped(f); }; Prefs.Changed += Rebuild; Bar();
    }
    protected virtual string DropText => ""; protected virtual void Dropped(string[] files) { } protected abstract void Rebuild();
    public bool Asking => _layer.Children.Count > 0;

    protected void Bar()
    {
        _bar.Children.Clear(); _bar.ColumnDefinitions.Clear(); foreach (var w in new[] { GridLength.Auto, new GridLength(1, GridUnitType.Star), GridLength.Auto }) _bar.ColumnDefinitions.Add(new ColumnDefinition { Width = w }); var logo = new Image { Source = _logo, Width = 20, Height = 20 }; RenderOptions.SetBitmapScalingMode(logo, BitmapScalingMode.HighQuality); _bar.Children.Add(Ui.Row(9, logo, Ui.Text(_name, 13, true, wrap: false).At()).At(14)); foreach (UIElement c in ((StackPanel)_bar.Children[0]).Children) ((FrameworkElement)c).VerticalAlignment = VerticalAlignment.Center;
        var lang = Ui.Seg(Prefs.Lang, l => Prefs.Set(l), ("en", "EN"), ("it", "IT")); var look = Ui.SegIcons(Prefs.Look, l => Prefs.Set(look: l), ("light", "sun", T("Light", "Chiaro")), ("dark", "moon", T("Dark", "Scuro")), ("system", "circle-half-stroke", T("Like Windows", "Come Windows"))); foreach (var b in new[] { lang, look }) { b.VerticalAlignment = VerticalAlignment.Center; b.Padding = new Thickness(1); foreach (RadioButton rb in ((Panel)b.Child).Children) { rb.Padding = new Thickness(8, 3, 8, 3); rb.FontSize = 12; } WindowChrome.SetIsHitTestVisibleInChrome(b, true); }
        Button Cap(string g, string name, Action go, string? tag = null) { var b = new Button { Style = Ui.St("Caption"), Content = g, Tag = tag }.Named(name); b.Click += (_, _) => go(); WindowChrome.SetIsHitTestVisibleInChrome(b, true); return b; }
        _max = Cap(WindowState == WindowState.Maximized ? "\uE923" : "\uE922", T("Maximise", "Ingrandisci"), () => WindowState = WindowState == WindowState.Maximized ? WindowState.Normal : WindowState.Maximized); var r = Ui.Row(0, lang, look.At(8), Cap("\uE921", T("Minimise", "Riduci a icona"), () => WindowState = WindowState.Minimized).At(10), _max, Cap("\uE8BB", T("Close", "Chiudi"), Close, "close")); Grid.SetColumn(r, 2); _bar.Children.Add(r);
    }
    /// <summary>Windows 11 shows its layouts when the mouse stops on the button that enlarges.</summary>
    nint Hook(nint h, int msg, nint w, nint l, ref bool done)
    {
        if (msg is 0x84 or 0xA1 or 0xA2 && _max.IsVisible && PresentationSource.FromVisual(_max) != null) { var p = new Point((short)((long)l & 0xFFFF), (short)(((long)l >> 16) & 0xFFFF)); Point q; try { q = _max.PointFromScreen(p); } catch (InvalidOperationException) { return 0; } if (q.X >= 0 && q.Y >= 4 && q.X < _max.ActualWidth && q.Y < _max.ActualHeight) { if (msg == 0x84) { done = true; return 9; } done = true; if (msg == 0xA2) WindowState = WindowState == WindowState.Maximized ? WindowState.Normal : WindowState.Maximized; } }
        return 0;
    }

    public void Toast(string text, bool bad = false)
    {
        LastToast = text; var t = Ui.Text(text, 13.5, color: bad ? null : "ToastText"); if (bad) t.Foreground = Brushes.White; var i = Ui.Icon(bad ? "triangle-exclamation" : "circle-check", 15, "ToastIcon"); if (bad) i = new Viewbox { Width = 16, Height = 15, VerticalAlignment = VerticalAlignment.Center, Child = new System.Windows.Shapes.Path { Data = Ui.Shape("triangle-exclamation"), Fill = Brushes.White } }; i.Margin = new Thickness(0, 0, 11, 0); _toast.Child = Ui.Line("a*", i, t); if (bad) _toast.Background = new SolidColorBrush(Color.FromRgb(0xA3, 0x23, 0x1D)); else _toast.SetResourceReference(Border.BackgroundProperty, "Toast");
        _toast.Visibility = Visibility.Visible; System.Windows.Automation.AutomationProperties.SetName(_toast, text); _timer.Interval = TimeSpan.FromSeconds(bad ? 7 : 3.5); _timer.Stop(); _timer.Start();
    }
    public string LastToast = "";
    public void Loading(string? name) { _load.Visibility = name == null ? Visibility.Collapsed : Visibility.Visible; _loadName.Text = name ?? ""; }

    // ---------------------------------------------------------------- questions
    IInputElement? _back;
    Grid Raise(FrameworkElement card)
    {
        if (_layer.Children.Count == 0) _back = Keyboard.FocusedElement; var g = new Grid(); var shade = new Border(); shade.SetResourceReference(Border.BackgroundProperty, "Shade"); shade.MouseLeftButtonDown += (_, e) => e.Handled = true; g.Children.Add(shade); g.Children.Add(card); KeyboardNavigation.SetTabNavigation(g, KeyboardNavigationMode.Cycle); KeyboardNavigation.SetDirectionalNavigation(g, KeyboardNavigationMode.Contained); WindowChrome.SetIsHitTestVisibleInChrome(g, true); _layer.Children.Add(g); Body.IsEnabled = false; return g;
    }
    protected void CloseForTest() { _layer.Children.Clear(); Body.IsEnabled = true; }
    void Lower(Grid g) { _layer.Children.Remove(g); if (_layer.Children.Count > 0) return; Body.IsEnabled = true; if (_back is UIElement { IsVisible: true } u) u.Focus(); else Body.MoveFocus(new TraversalRequest(FocusNavigationDirection.First)); }
    static Border Paper(UIElement c, double w) { var b = Ui.Box(c, "Panel", 0, 16, "BorderStrong"); b.Width = w; b.VerticalAlignment = VerticalAlignment.Center; b.HorizontalAlignment = HorizontalAlignment.Center; b.Margin = new Thickness(12, 24, 12, 24); return b; }
    /// <summary>A question. done answers with the result, or null when something is still missing.</summary>
    public Task<R?> Ask<R>(string title, UIElement body, string? main, string? icon, Func<R?> done, Action? focus = null, Action<Action>? closer = null, double width = 520) where R : class
    {
        var res = new TaskCompletionSource<R?>(); Grid g = null!; void End(R? r) { Lower(g); res.TrySetResult(r); } void Go() { if (done() is { } r) End(r); } var x = Ui.Ib("xmark", T("Close", "Chiudi"), () => End(null)); var h = Ui.H2(title); h.VerticalAlignment = VerticalAlignment.Center; var head = Ui.Line("*a", h, x); head.Margin = new Thickness(22, 12, 14, 12);
        var p = new Grid(); foreach (var (e, star) in new (UIElement, bool)[] { (head, false), (Ui.Rule(), false), (new ScrollViewer { VerticalScrollBarVisibility = ScrollBarVisibility.Auto, Content = new Border { Padding = new Thickness(22, 20, 22, 20), Child = body }, Focusable = false }, true) }) { p.RowDefinitions.Add(new RowDefinition { Height = star ? new GridLength(1, GridUnitType.Star) : GridLength.Auto }); Grid.SetRow(e, p.Children.Count); p.Children.Add(e); }
        if (main != null) { var b = Ui.Btn(icon, main, Go, true).At(22, 14, 22, 14); b.HorizontalAlignment = HorizontalAlignment.Right; b.Key("main"); foreach (UIElement e in new UIElement[] { Ui.Rule(), b }) { p.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto }); Grid.SetRow(e, p.Children.Count); p.Children.Add(e); } }
        g = Raise(Paper(p, width)); g.KeyDown += (_, e) => { if (e.Key == Key.Escape) { e.Handled = true; End(null); } else if (e.Key == Key.Enter && e.OriginalSource is TextBox { AcceptsReturn: false } or PasswordBox) { e.Handled = true; Go(); } }; closer?.Invoke(() => End(null)); Dispatcher.BeginInvoke(DispatcherPriority.Input, () => { if (focus != null) focus(); else g.MoveFocus(new TraversalRequest(FocusNavigationDirection.First)); }); return res.Task;
    }
    public async Task<bool> Sure(string title, string text, string yes) => await Ask<object>(title, Ui.Text(text), yes, null, () => true, width: 440) != null;
    /// <summary>A short window with one icon and a few buttons; the answer is the number of the button, -1 when it is closed.</summary>
    public Task<int> Tell(string title, string text, string hint, params string[] buttons)
    {
        var res = new TaskCompletionSource<int>(); Grid g = null!; void End(int i) { Lower(g); res.TrySetResult(i); } var ic = new Border { Width = 52, Height = 52, CornerRadius = new CornerRadius(26), HorizontalAlignment = HorizontalAlignment.Center, Child = Ui.Icon("check", 21, "OnAccent") }; ic.SetResourceReference(Border.BackgroundProperty, "Ok"); var row = new WrapPanel { HorizontalAlignment = HorizontalAlignment.Center }; for (int i = 0; i < buttons.Length; i++) { int k = i; row.Children.Add(Ui.Btn(null, buttons[i], () => End(k), i == 0).At(4, 0, 4, 6)); }
        var a = Ui.Text(title, 20, true); var b = Ui.Text(text); var c = Ui.Hint(hint); foreach (var t in new[] { a, b, c }) t.TextAlignment = TextAlignment.Center; g = Raise(Paper(Ui.Col(13, ic, a, b, c, row.At(t: 6)).At(26, 28, 26, 22), 450)); g.KeyDown += (_, e) => { if (e.Key == Key.Escape) End(-1); }; Dispatcher.BeginInvoke(DispatcherPriority.Input, () => row.Children[0].Focus()); return res.Task;
    }
    /// <summary>Long work: what it is doing, how far it is, a button to stop. Null when it stopped or failed.</summary>
    public async Task<R?> Busy<R>(string text, Func<Action<string, double?>, CancellationToken, Task<R>> work, Action<Exception> failed) where R : class
    {
        using var stop = new CancellationTokenSource(); var t = Ui.Text(text, 14.5, true); t.TextAlignment = TextAlignment.Center; var fill = new Border { CornerRadius = new CornerRadius(4), HorizontalAlignment = HorizontalAlignment.Left }; fill.SetResourceReference(Border.BackgroundProperty, "Accent"); var track = new Border { Height = 8, CornerRadius = new CornerRadius(4), Child = fill }; track.SetResourceReference(Border.BackgroundProperty, "Line"); var b = Ui.Btn(null, T("Stop", "Interrompi"), stop.Cancel); b.HorizontalAlignment = HorizontalAlignment.Center; double w = 344; var pulse = new DoubleAnimation(1, .35, TimeSpan.FromSeconds(1.1)) { AutoReverse = true, RepeatBehavior = RepeatBehavior.Forever };
        void Tell(string s, double? k) => Dispatcher.BeginInvoke(() => { t.Text = s; fill.Width = k is { } v ? Math.Clamp(v, 0, 1) * w : w; fill.BeginAnimation(OpacityProperty, k == null ? pulse : null); }); Tell(text, null); var g = Raise(Paper(Ui.Col(16, t, track, b).At(28, 28, 28, 28), 400)); g.KeyDown += (_, e) => { if (e.Key == Key.Escape) stop.Cancel(); }; _ = Dispatcher.BeginInvoke(DispatcherPriority.Input, () => b.Focus());
        try { return await work(Tell, stop.Token); } catch (Exception e) { failed(e); return null; } finally { Lower(g); }
    }
}
