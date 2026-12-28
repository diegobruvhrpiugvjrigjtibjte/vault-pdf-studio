using System.Globalization;
using System.IO;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Documents;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Shapes;
using static VaultKit.Say;
using Path = System.Windows.Shapes.Path;

namespace VaultKit;

/// <summary>The pieces of the interface: the same shapes, words and icons as the site.</summary>
public static class Ui
{
    public static Style St(string k) => (Style)Application.Current.FindResource(k);
    public static T Ink<T>(this T e, string key) where T : DependencyObject { if (e is FrameworkElement f) f.SetResourceReference(f is System.Windows.Shapes.Shape ? System.Windows.Shapes.Shape.FillProperty : f is TextBlock ? TextBlock.ForegroundProperty : Control.ForegroundProperty, key); else if (e is TextElement t) t.SetResourceReference(TextElement.ForegroundProperty, key); return e; }
    public static T At<T>(this T e, double l = 0, double t = 0, double r = 0, double b = 0) where T : FrameworkElement { e.Margin = new Thickness(l, t, r, b); return e; }
    public static T Named<T>(this T e, string name) where T : UIElement { AutomationProperties.SetName(e, name); return e; }
    public static T Tip<T>(this T e, string name) where T : FrameworkElement { AutomationProperties.SetName(e, name); e.ToolTip = name; return e; }
    public static T Key<T>(this T e, string id) where T : UIElement { AutomationProperties.SetAutomationId(e, id); return e; }

    static readonly Dictionary<string, Geometry> Shapes = [];
    public static Geometry Shape(string n) { if (!Shapes.TryGetValue(n, out var g)) { g = Geometry.Parse("F1" + IconData.All[n].d); g.Freeze(); Shapes[n] = g; } return g; }
    /// <summary>An icon; without a colour it follows the text around it.</summary>
    public static FrameworkElement Icon(string n, double size = 15, string? color = null)
    {
        var (w, h, _) = IconData.All[n]; var p = new Path { Data = Shape(n) }; if (color != null) p.Ink(color); else p.SetBinding(System.Windows.Shapes.Shape.FillProperty, new System.Windows.Data.Binding { Path = new PropertyPath(TextElement.ForegroundProperty), RelativeSource = System.Windows.Data.RelativeSource.Self });
        return new Viewbox { Height = size, Width = size * Math.Max(1, (double)w / h), Child = new Canvas { Width = w, Height = h, Children = { p } }, VerticalAlignment = VerticalAlignment.Center, IsHitTestVisible = false };
    }

    public static TextBlock Text(string s, double size = 14, bool bold = false, string? color = "Text", bool wrap = true)
    {
        var t = new TextBlock { FontSize = size, FontWeight = bold ? FontWeights.SemiBold : FontWeights.Normal, TextWrapping = wrap ? TextWrapping.Wrap : TextWrapping.NoWrap, TextTrimming = wrap ? TextTrimming.None : TextTrimming.CharacterEllipsis };
        if (color != null) t.Ink(color); int i = 0; foreach (var part in s.Split("**")) t.Inlines.Add(i++ % 2 == 0 ? new Run(part) : new Run(part) { FontWeight = FontWeights.SemiBold }); return t; // **word** is bold
    }
    public static TextBlock H2(string s) { var t = Text(s, 19, true); t.SetResourceReference(TextBlock.FontFamilyProperty, "Display"); return t; }
    public static TextBlock Hint(string s) { var t = Text(s, 13, color: "Muted"); t.LineHeight = 19; return t; }
    public static StackPanel Col(double gap, params UIElement?[] l) { var p = new StackPanel(); foreach (var e in l) if (e != null) { if (gap > 0 && p.Children.Count > 0 && e is FrameworkElement f) f.Margin = new Thickness(f.Margin.Left, f.Margin.Top + gap, f.Margin.Right, f.Margin.Bottom); p.Children.Add(e); } return p; }
    public static StackPanel Row(double gap, params UIElement?[] l) { var p = new StackPanel { Orientation = Orientation.Horizontal }; foreach (var e in l) if (e != null) { if (p.Children.Count > 0 && e is FrameworkElement f) f.Margin = new Thickness(f.Margin.Left + gap, f.Margin.Top, f.Margin.Right, f.Margin.Bottom); p.Children.Add(e); } return p; }
    /// <summary>Side by side: "a" as wide as needed, "*" takes the rest.</summary>
    public static Grid Line(string cols, params UIElement[] l) { var g = new Grid(); foreach (var c in cols) g.ColumnDefinitions.Add(new ColumnDefinition { Width = c == '*' ? new GridLength(1, GridUnitType.Star) : GridLength.Auto }); for (int i = 0; i < l.Length; i++) { Grid.SetColumn(l[i], i); g.Children.Add(l[i]); } return g; }
    public static Grid Two(UIElement a, UIElement b) { var g = Line("**", a, b); if (a is FrameworkElement x) x.Margin = new Thickness(0, 0, 5, 0); if (b is FrameworkElement y) y.Margin = new Thickness(5, 0, 0, 0); return g; }
    public static Border Box(UIElement c, string bg = "Alt", double pad = 12, double round = 10, string? line = null) { var b = new Border { Child = c, Padding = new Thickness(pad), CornerRadius = new CornerRadius(round) }; b.SetResourceReference(Border.BackgroundProperty, bg); if (line != null) { b.BorderThickness = new Thickness(1); b.SetResourceReference(Border.BorderBrushProperty, line); } return b; }
    public static Border Rule() { var b = new Border { Height = 1 }; b.SetResourceReference(Border.BackgroundProperty, "Line"); return b; }

    static object Face(string? icon, string? text, double size = 15, string? iconColor = null)
    {
        if (text == null) return Icon(icon!, size); var t = new TextBlock { Text = text, TextWrapping = TextWrapping.Wrap, VerticalAlignment = VerticalAlignment.Center }; if (icon == null) return t; var i = Icon(icon, size, iconColor); i.Margin = new Thickness(0, 0, 9, 0); return Line("a*", i, t);
    }
    public static Button Btn(string? icon, string text, Action go, bool primary = false) { var b = new Button { Style = St(primary ? "Primary" : "Btn"), Content = Face(icon, text) }.Named(text); b.Click += (_, _) => go(); return b; }
    public static Button Ib(string icon, string name, Action go, double size = 15) { var b = new Button { Style = St("Ib"), Content = Icon(icon, size) }.Tip(name); b.Click += (_, _) => go(); return b; }
    public static Button Link(string text, Action go) { var b = new Button { Style = St("Link"), Content = new TextBlock { Text = text } }.Named(text); b.Click += (_, _) => go(); return b; }
    public static ToggleButton Act(string icon, string text, Action go, bool off = false, bool? on = null)
    {
        var b = new ToggleButton { Style = St("Act"), Content = Face(icon, text, 14, "Accent"), IsEnabled = !off, IsChecked = on == true }.Named(text).Key("act-" + icon); b.Click += (_, _) => { b.IsChecked = on == true; go(); }; return b;
    }
    /// <summary>Two columns of actions.</summary>
    public static FrameworkElement Acts(params ToggleButton?[] l) { var g = new UniformGrid { Columns = 2, Margin = new Thickness(0, 0, -8, -8) }; foreach (var b in l) if (b != null) g.Children.Add(b); return g; }
    public static FrameworkElement Chips(params (string text, Action go)[] l) { var w = new WrapPanel { Margin = new Thickness(0, 0, 0, -6) }; foreach (var (t, go) in l) { var b = new Button { Style = St("Chip"), Content = t }.Named(t); b.Click += (_, _) => go(); w.Children.Add(b); } return w; }

    static int _group;
    /// <summary>One choice among a few.</summary>
    public static Border Seg<V>(V now, Action<V> set, params (V v, string text)[] l) => SegOf(now, set, l.Length, false, [.. l.Select(x => (x.v, (object)new TextBlock { Text = x.text, TextTrimming = TextTrimming.CharacterEllipsis }, x.text))]);
    public static Border Seg3<V>(V now, Action<V> set, params (V v, string text)[] l) => SegOf(now, set, 3, false, [.. l.Select(x => (x.v, (object)new TextBlock { Text = x.text }, x.text))]);
    public static Border SegIcons<V>(V now, Action<V> set, params (V v, string icon, string name)[] l) => SegOf(now, set, l.Length, false, [.. l.Select(x => (x.v, (object)Icon(x.icon), x.name))]);
    public static Border SegCol<V>(V now, Action<V> set, params (V v, string text, string? hint)[] l) => SegOf(now, set, 1, true, [.. l.Select(x => (x.v, x.hint == null ? (object)new TextBlock { Text = x.text, TextWrapping = TextWrapping.Wrap } : Col(1, new TextBlock { Text = x.text }, Text(x.hint, 12.3, color: "Muted")), x.text))]);
    static Border SegOf<V>(V now, Action<V> set, int cols, bool left, (V v, object face, string name)[] l)
    {
        var g = new UniformGrid { Columns = cols }; var n = "g" + _group++; foreach (var (v, face, name) in l) { var b = new RadioButton { Style = St("Seg"), GroupName = n, Content = face, IsChecked = Equals(v, now) }.Named(name); if (left) { b.HorizontalContentAlignment = HorizontalAlignment.Left; b.Padding = new Thickness(11, 8, 11, 8); } if (face is Viewbox) b.ToolTip = name; b.Checked += (_, _) => set(v); g.Children.Add(b); }
        return Box(g, "Alt", 3, 9, "Line");
    }
    public static CheckBox Switch(bool on, Action<bool> set, string text, string? hint = null) { var c = new CheckBox { Style = St("Switch"), IsChecked = on, Content = hint == null ? Text(text, 13.8, true) : Col(1, Text(text, 13.8, true), Text(hint, 12.6, color: "Muted")) }.Named(text).Key("sw-" + text); c.Click += (_, _) => set(c.IsChecked == true); return c; }
    public static CheckBox Check(bool on, Action<bool> set, string text) { var c = new CheckBox { Style = St("Check"), IsChecked = on, Content = Text(text, 13.2), Margin = new Thickness(0, 0, 6, 8) }.Named(text).Key("ck-" + text); c.Click += (_, _) => set(c.IsChecked == true); return c; }

    public static StackPanel Labelled(string label, UIElement e, string? hint = null) { if (AutomationProperties.GetName(e) == "") AutomationProperties.SetName(e, label); return Col(0, Text(label, 13, true).At(b: 6), e, hint == null ? null : Text(hint, 12.4, color: "Muted").At(t: 5)); }
    public static TextBox Field(string value, Action<string> set, string id, int max = 200, string hint = "", int rows = 1)
    {
        var t = new TextBox { Style = St("Field"), Text = value, MaxLength = max, Tag = hint }.Key(id); if (rows > 1) { t.AcceptsReturn = true; t.TextWrapping = TextWrapping.Wrap; t.MinHeight = rows * 20 + 14; t.MaxHeight = 180; t.VerticalContentAlignment = VerticalAlignment.Top; t.Padding = new Thickness(8, 7, 8, 7); t.VerticalScrollBarVisibility = ScrollBarVisibility.Auto; }
        t.TextChanged += (_, _) => set(t.Text); return t;
    }
    public static bool Read(string s, out double v) => double.TryParse(s.Trim().Replace(',', '.'), NumberStyles.Float, CultureInfo.InvariantCulture, out v);
    public static string Num(double v) => v.ToString("0.##", CultureInfo.GetCultureInfo(Prefs.It ? "it-IT" : "en-GB"));
    /// <summary>A number: written, with the arrows or with the wheel.</summary>
    public static TextBox Number(double value, double min, double max, double step, Action<double> set, string id)
    {
        TextBox t = null!; t = Field(Num(value), s => { bool ok = Read(s, out var v) && v >= min && v <= max; if (ok) { t.ClearValue(Control.BorderBrushProperty); set(v); } else t.SetResourceReference(Control.BorderBrushProperty, "Bad"); }, id, 9);
        void Go(double d) { if (!Read(t.Text, out var v)) v = value; t.Text = Num(Math.Clamp(Math.Round((v + d) / step) * step, min, max)); t.CaretIndex = t.Text.Length; }
        t.PreviewKeyDown += (_, e) => { if (e.Key is System.Windows.Input.Key.Up or System.Windows.Input.Key.Down) { Go(e.Key == System.Windows.Input.Key.Up ? step : -step); e.Handled = true; } }; t.PreviewMouseWheel += (_, e) => { if (!t.IsKeyboardFocused) return; Go(e.Delta > 0 ? step : -step); e.Handled = true; };
        t.LostKeyboardFocus += (_, _) => { if (!Read(t.Text, out var v) || v < min || v > max) t.Text = Num(Math.Clamp(Read(t.Text, out v) ? v : value, min, max)); }; return t;
    }
    public static Slider Range(double v, double min, double max, double step, Action<double> set, string id) { var s = new Slider { Minimum = min, Maximum = max, Value = v, TickFrequency = step, IsSnapToTickEnabled = true, SmallChange = step, LargeChange = step * 4 }.Key(id); s.ValueChanged += (_, _) => set(Math.Round(s.Value, 3)); return s; }
    public static ComboBox Combo<V>(V now, Action<V> set, string id, params (V v, string text)[] l) { var c = new ComboBox { Style = St("Combo"), ItemsSource = l.Select(x => x.text).ToArray(), SelectedIndex = Math.Max(0, Array.FindIndex(l, x => Equals(x.v, now))) }.Key(id); c.SelectionChanged += (_, _) => { if (c.SelectedIndex >= 0) set(l[c.SelectedIndex].v); }; return c; }
    public static FrameworkElement Note(string icon, string s, string color = "Muted", string bg = "Alt", string ink = "Muted") { var i = Icon(icon, 14, color); i.VerticalAlignment = VerticalAlignment.Top; i.Margin = new Thickness(0, 3, 10, 0); var t = Text(s, 12.8, color: ink); t.LineHeight = 18.5; return Box(Line("a*", i, t), bg, 12, 9); }

    /// <summary>A password with the button that shows it.</summary>
    public static Grid Secret(string value, Action<string> set, string id, out Action focus, bool shown = false, Action? enter = null)
    {
        var p = new PasswordBox { Style = St("Secret"), Password = value, MaxLength = 100 }.Key(id).Named("Password"); var t = Field(value, _ => { }, id + "-text", 100).Named("Password"); t.Padding = new Thickness(8, 0, 40, 0); t.FontFamily = new FontFamily("Consolas"); bool busy = false;
        p.PasswordChanged += (_, _) => { if (busy) return; busy = true; t.Text = p.Password; busy = false; set(p.Password); }; t.TextChanged += (_, _) => { if (busy) return; busy = true; p.Password = t.Text; busy = false; set(t.Text); };
        Button b = null!; void Look(bool on) { t.Visibility = on ? Visibility.Visible : Visibility.Collapsed; p.Visibility = on ? Visibility.Collapsed : Visibility.Visible; b.Content = Icon(on ? "eye-slash" : "eye"); }
        b = Ib("eye", T("Show the password", "Mostra la password"), () => { bool on = t.Visibility != Visibility.Visible; Look(on); if (on) t.Focus(); else p.Focus(); }); b.HorizontalAlignment = HorizontalAlignment.Right; Look(shown); focus = () => { if (p.IsVisible) p.Focus(); else t.Focus(); };
        if (enter != null) foreach (var x in new UIElement[] { p, t }) x.KeyDown += (_, e) => { if (e.Key == System.Windows.Input.Key.Enter) { e.Handled = true; enter(); } }; return new Grid { Children = { p, t, b } };
    }

    // ---------------------------------------------------------------- colours
    public static Color Hex(string s) { try { return (Color)ColorConverter.ConvertFromString(s); } catch (FormatException) { return Colors.Black; } }
    public static string Hex(Color c) => $"#{c.R:x2}{c.G:x2}{c.B:x2}";
    static readonly string[] Swatches = ["#111111", "#333333", "#6b7280", "#9ca3af", "#d1d5db", "#ffffff", "#d11a2a", "#ea580c", "#f59e0b", "#ffe04d", "#84cc16", "#0f7b4f", "#0e7490", "#1f5eff", "#12256b", "#6d28d9", "#a21caf", "#be123c"];
    public static Button Colour(string now, Action<string> set, string id)
    {
        var chip = new Border { CornerRadius = new CornerRadius(5), Height = 26, BorderThickness = new Thickness(1) }; chip.SetResourceReference(Border.BorderBrushProperty, "BorderStrong"); chip.Background = new SolidColorBrush(Hex(now)); var b = new Button { Style = St("Btn"), Content = chip, Padding = new Thickness(6), HorizontalContentAlignment = HorizontalAlignment.Stretch }.Key(id);
        b.Click += (_, _) =>
        {
            var (h, s, v) = Hsv(Hex(now)); bool own = false; TextBox hex = null!; Canvas area = null!; Ellipse dot = null!; Slider hue = null!; hex = Field(now, x => { if (!own && x.Length == 7 && x[0] == '#' && int.TryParse(x[1..], NumberStyles.HexNumber, null, out _)) { (h, s, v) = Hsv(Hex(x)); Show(x, false); } }, id + "-hex", 7).Named("#RRGGBB");
            area = new Canvas { Width = 222, Height = 120, Cursor = Cursors.Cross, ClipToBounds = true }; dot = new Ellipse { Width = 13, Height = 13, Stroke = Brushes.White, StrokeThickness = 2.5, IsHitTestVisible = false, Effect = new System.Windows.Media.Effects.DropShadowEffect { BlurRadius = 3, ShadowDepth = 0, Opacity = .7 } }; area.Children.Add(dot);
            hue = new Slider { Minimum = 0, Maximum = 359, Value = h, Width = 222 }.Named(T("Colour", "Colore")); var strip = new Border { Height = 10, CornerRadius = new CornerRadius(5), Background = new LinearGradientBrush([.. Enumerable.Range(0, 7).Select(i => new GradientStop(Rgb(i * 60 % 360, 1, 1), i / 6.0))], 0) };
            void Show(string x, bool write) { now = x; chip.Background = new SolidColorBrush(Hex(x)); area.Background = new DrawingBrush(new DrawingGroup { Children = { new GeometryDrawing(new LinearGradientBrush(Colors.White, Rgb(h, 1, 1), 0), null, new RectangleGeometry(new Rect(0, 0, 1, 1))), new GeometryDrawing(new LinearGradientBrush(Color.FromArgb(0, 0, 0, 0), Colors.Black, 90), null, new RectangleGeometry(new Rect(0, 0, 1, 1))) } }); Canvas.SetLeft(dot, s * 222 - 6.5); Canvas.SetTop(dot, (1 - v) * 120 - 6.5); if (write) { own = true; hex.Text = x; own = false; } own = true; if (Math.Abs(hue.Value - h) > .5) hue.Value = h; own = false; set(x); }
            void Pick(Point p) { s = Math.Clamp(p.X / 222, 0, 1); v = 1 - Math.Clamp(p.Y / 120, 0, 1); Show(Hex(Rgb(h, s, v)), true); }
            area.MouseLeftButtonDown += (_, e) => { area.CaptureMouse(); Pick(e.GetPosition(area)); }; area.MouseMove += (_, e) => { if (area.IsMouseCaptured) Pick(e.GetPosition(area)); }; area.MouseLeftButtonUp += (_, _) => area.ReleaseMouseCapture(); hue.ValueChanged += (_, _) => { if (own) return; h = hue.Value; Show(Hex(Rgb(h, s, v)), true); };
            var grid = new UniformGrid { Columns = 9, Margin = new Thickness(-2, 0, -2, 0) }; foreach (var c in Swatches) { var q = new Button { Style = St("Ib"), Width = 22, MinHeight = 22, Margin = new Thickness(1.5), Background = new SolidColorBrush(Hex(c)), BorderThickness = new Thickness(1) }.Named(c); q.SetResourceReference(Control.BorderBrushProperty, "BorderStrong"); q.Template = SwatchT.Value; q.Click += (_, _) => { (h, s, v) = Hsv(Hex(c)); Show(c, true); }; grid.Children.Add(q); }
            var pop = new Popup { PlacementTarget = b, Placement = PlacementMode.Bottom, VerticalOffset = 4, StaysOpen = false, AllowsTransparency = true, Child = Box(Col(9, grid, area, new Grid { Children = { strip, hue } }, hex), "Panel", 12, 11, "BorderStrong") }; ((FrameworkElement)pop.Child).Width = 248; pop.KeyDown += (_, e) => { if (e.Key == System.Windows.Input.Key.Escape) { pop.IsOpen = false; b.Focus(); e.Handled = true; } }; Show(now, true); pop.IsOpen = true;
        }; return b;
    }
    static readonly Lazy<ControlTemplate> SwatchT = new(() => { var f = new FrameworkElementFactory(typeof(Border)); f.SetValue(Border.CornerRadiusProperty, new CornerRadius(6)); foreach (var p in new[] { Border.BackgroundProperty, Border.BorderBrushProperty, Border.BorderThicknessProperty }) f.SetBinding(p, new System.Windows.Data.Binding(p.Name) { RelativeSource = System.Windows.Data.RelativeSource.TemplatedParent }); return new ControlTemplate(typeof(Button)) { VisualTree = f }; });
    static (double h, double s, double v) Hsv(Color c) { double r = c.R / 255.0, g = c.G / 255.0, b = c.B / 255.0, m = Math.Max(r, Math.Max(g, b)), n = Math.Min(r, Math.Min(g, b)), d = m - n, h = d == 0 ? 0 : m == r ? 60 * (((g - b) / d + 6) % 6) : m == g ? 60 * ((b - r) / d + 2) : 60 * ((r - g) / d + 4); return (h, m == 0 ? 0 : d / m, m); }
    static Color Rgb(double h, double s, double v) { byte F(double n) { double k = (n + h / 60) % 6; return (byte)Math.Round(255 * (v - v * s * Math.Max(0, Math.Min(Math.Min(k, 4 - k), 1)))); } return Color.FromRgb(F(5), F(3), F(1)); }

    // ---------------------------------------------------------------- menu of the right button
    public static ContextMenu Menu(params MenuRow?[] rows)
    {
        var m = new ContextMenu(); foreach (var r in rows) { if (r == null) { m.Items.Add(Rule().At(4, 5, 4, 5)); continue; } var i = new MenuItem { Style = St("MenuRow"), Header = r.Text, Icon = Icon(r.Icon, 14, "Muted"), InputGestureText = r.Keys, IsEnabled = !r.Off }; i.Click += (_, _) => r.Go(); m.Items.Add(i); } return m;
    }

    // ---------------------------------------------------------------- files
    /// <summary>Only for the tests: the answers in place of the windows of Windows.</summary>
    public static Queue<string>? Answers;
    public static string[] Open(string filter, bool many) { if (Answers != null) return Answers.Count > 0 ? Answers.Dequeue().Split('|') : []; var d = new Microsoft.Win32.OpenFileDialog { Filter = filter, Multiselect = many }; return d.ShowDialog(Application.Current.MainWindow) == true ? d.FileNames : []; }
    public static string? Save(string name, string filter) { if (Answers != null) return Answers.Count > 0 ? System.IO.Path.Combine(Answers.Dequeue(), name) : null; var d = new Microsoft.Win32.SaveFileDialog { FileName = name, Filter = filter, OverwritePrompt = true }; return d.ShowDialog(Application.Current.MainWindow) == true ? d.FileName : null; }
    public static string? Folder(string title) { if (Answers != null) return Answers.Count > 0 ? Answers.Dequeue() : null; var d = new Microsoft.Win32.OpenFolderDialog { Title = title }; return d.ShowDialog(Application.Current.MainWindow) == true ? d.FolderName : null; }
    public static void Reveal(string path) { if (Answers == null) System.Diagnostics.Process.Start("explorer.exe", $"/select,\"{path}\""); }
    public static void Web(string url) { if (Answers == null) System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(url) { UseShellExecute = true }); }
    /// <summary>Written beside and then put in place: a stop in the middle never leaves half a file.</summary>
    public static void Write(string path, byte[] data) { var t = path + "." + Guid.NewGuid().ToString("N")[..8] + ".tmp"; try { File.WriteAllBytes(t, data); File.Move(t, path, true); } catch { try { File.Delete(t); } catch (IOException) { } throw; } }
}
public sealed record MenuRow(string Icon, string Text, Action Go, string Keys = "", bool Off = false);
