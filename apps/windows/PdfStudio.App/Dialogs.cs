using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using VaultKit;
using static VaultKit.Say;

namespace PdfStudio;

/// <summary>Saving, converting, signing.</summary>
public sealed partial class MainWindow
{
    static string PdfKind => "PDF|*.pdf"; string TheName => Core.FileName(S.S.Name) is { Length: > 0 } n ? n : T("document", "documento");
    bool Ready() { var l = S.S.Opts.Lock; if (l.On && l.Open.Length < 8) { Go("lock"); Toast(T("The password needs at least 8 characters.", "La password deve avere almeno 8 caratteri."), true); return false; } return S.S.Pages.Count > 0; }
    async Task Settle() { if (_wait.IsEnabled) { _wait.Stop(); S.Commit(); } _sheet.Finish(true); await Pending; }
    async Task<byte[]?> Whole() { await Settle(); return S.Fresh ? S.Built!.Value.bytes : await Busy<byte[]>(T("Writing the file…", "Scrivo il file…"), S.Whole, Oops); }
    /// <summary>A free name in the folder: nothing that is already there is written over.</summary>
    static string Free(string dir, string name) { var p = Path.Combine(dir, name); for (int i = 2; File.Exists(p); i++) p = Path.Combine(dir, $"{Path.GetFileNameWithoutExtension(name)} ({i}){Path.GetExtension(name)}"); return p; }
    bool Put(string path, byte[] data) { try { Ui.Write(path, data); return true; } catch (Exception e) when (e is IOException or UnauthorizedAccessException) { Oops(e); return false; } }
    /// <summary>One file: where to put it. Many: in which folder. Gives back the first one written.</summary>
    string? Store(List<(string name, byte[] data)> l, string kind)
    {
        if (l.Count == 1) { var p = Ui.Save(l[0].name, kind); return p != null && Put(p, l[0].data) ? p : null; } var d = Ui.Folder(T($"Folder for the {l.Count} files", $"Cartella per i {l.Count} file")); if (d == null) return null; string? first = null; foreach (var (n, b) in l) { var p = Free(d, n); if (!Put(p, b)) return null; first ??= p; } return first;
    }
    async Task Deliver(List<(string, List<int>)>? groups, long max)
    {
        if (!Ready()) return; await Settle(); var r = await Busy(T("Writing the file…", "Scrivo il file…"), (say, stop) => S.Make(groups, max, false, true, say, stop), Oops); if (r == null) return; int pad = r.Count.ToString().Length, k = 0; var l = r.Select(f => { k++; return ($"{TheName} - {(f.Name != "" ? f.Name : k.ToString().PadLeft(pad, '0'))}.pdf", f.Bytes); }).ToList(); Done(Store(l, PdfKind), l.Count);
    }
    void Done(string? path, int n) { if (path == null) return; Toast(n > 1 ? T($"{n} files saved.", $"{n} file salvati.") : T("File saved.", "File salvato.")); if (n > 1) Ui.Reveal(path); }
    async Task Convert(string kind, int dpi)
    {
        await Settle(); var list = Enumerable.Range(0, S.S.Pages.Count).Where(i => S.Sel.Count == 0 || S.Sel.Contains(S.S.Pages[i].Id)).ToList(); var r = await Busy(T("Converting…", "Converto…"), (say, stop) => S.Convert(kind, dpi, list, TheName, say, stop), Oops); if (r == null) return; if (r.Count == 0) { Toast(T("There is no text: these pages are pictures.", "Non c’è testo: queste pagine sono immagini."), true); return; } Done(Store(r, kind == "txt" ? T("Text", "Testo") + "|*.txt" : kind == "png" ? "PNG|*.png" : "JPG|*.jpg"), r.Count);
    }

    /// <summary>What will happen when saving, in words.</summary>
    FrameworkElement Plan(Action<string> go)
    {
        var o = S.S.Opts; var c = new StackPanel(); int hid = S.S.Pages.Count(p => p.Hides); var used = S.Files.Select(i => S.Src[i].Report).OfType<Report>().ToList(); void Add(string icon, string tool, string en, string it, string color = "Muted") { var i = Ui.Icon(icon, 14, color); i.Margin = new Thickness(0, 0, 11, 0); var t = Ui.Text(T(en, it), 13.6); t.VerticalAlignment = VerticalAlignment.Center; c.Children.Add(Ui.Line("a*a", i, t, Ui.Link(T("Change", "Cambia"), () => go(tool)).Named(T("Change: ", "Cambia: ") + T(en, it)).At(10)).At(t: c.Children.Count > 0 ? 6 : 0)); }
        Add(o.Clean.Info ? "circle-check" : "triangle-exclamation", "clean", o.Clean.Info ? "Author, dates and hidden data removed" : "Author, dates and hidden data stay in the file", o.Clean.Info ? "Autore, date e dati nascosti eliminati" : "Autore, date e dati nascosti restano nel file", o.Clean.Info ? "Ok" : "Warn"); if (!o.Clean.Comments && used.Any(r => r.Comments > 0)) Add("comments", "clean", "Comments stay in the file", "I commenti restano nel file"); Add(o.Lock.On ? "lock" : "unlock", "lock", o.Lock.On ? "Encrypted with a password (AES-256)" : "No password: anyone who has the file can open it", o.Lock.On ? "Cifrato con password (AES-256)" : "Senza password: chi ha il file può aprirlo", o.Lock.On ? "Ok" : "Muted"); if (hid > 0) Add("eraser", "hide", $"{hid} {N(hid, "page", "pages")} with blacked out parts, removed for good", $"{hid} {N(hid, "pagina", "pagine")} con parti oscurate, eliminate davvero", "Ok");
        if (o.Pack != "none") Add("compress", "pack", "Compressed", "Compresso"); if (o.Flat) Add("image", "pack", "Every page becomes a picture", "Ogni pagina diventa un’immagine"); if (o.Marks.Num.On || o.Marks.Head.On || o.Marks.Water.On) Add("stamp", "marks", "With page numbers, heading or watermark", "Con numeri di pagina, intestazione o filigrana"); if (o.Paper != "" || o.Up > 1) Add("print", "sheet", o.Up > 1 ? $"{o.Up} pages on each sheet" : "All pages on the same paper size", o.Up > 1 ? $"{o.Up} pagine per foglio" : "Tutte le pagine nello stesso formato"); if (used.Any(r => r.Signatures > 0)) Add("signature", "clean", "The digital signature inside will no longer be valid", "La firma digitale presente non sarà più valida", "Warn"); return c;
    }
    bool _saving;
    public async void SaveDlg()
    {
        if (S.S.Pages.Count == 0 || Asking || _saving) return; _saving = true; try
        {
            await Settle(); var files = S.Files; bool each = false; var name = Ui.Field(S.S.Name, _ => { }, "d-name", 100); Action close = () => { }; int n = S.S.Pages.Count; var v = await Ask<object>(T("Save", "Salva"), Ui.Col(16, Ui.Labelled(T("File name", "Nome del file"), name), files.Count > 1 ? Ui.Seg(false, x => each = x, (false, T("One PDF", "Un solo PDF")), (true, T("One for each file", "Uno per ogni file"))) : null, Ui.Text(T($"{n} {N(n, "page", "pages")}. What happens when saving:", $"{n} {N(n, "pagina", "pagine")}. Cosa succede quando salvi:"), 14, true), Plan(t => { close(); Go(t); })), T("Save", "Salva"), "download", () => true, () => { name.Focus(); name.SelectAll(); }, c => close = c);
            if (v == null) return; if (name.Text.Trim() != "" && name.Text.Trim() != S.S.Name) { S.S.Name = _name.Text = name.Text.Trim(); S.Commit(); } if (!Ready()) return;
            if (each) { var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase); var g = files.Select(s => { var x = Core.FileName(S.Src[s].Name); var u = x; for (int i = 2; !seen.Add(u); i++) u = $"{x} ({i})"; return (u, Enumerable.Range(0, S.S.Pages.Count).Where(i => S.S.Pages[i].S == s).ToList()); }).ToList(); var r = await Busy(T("Writing the files…", "Scrivo i file…"), (say, stop) => S.Make(g, 0, false, true, say, stop), Oops); if (r == null) return; var p = Store([.. r.Select(f => (f.Name + ".pdf", f.Bytes))], PdfKind); if (p != null) { S.Dirty = false; Done(p, r.Count); } return; }
            var b = await Whole(); if (b == null) return; var to = Ui.Save(TheName + ".pdf", PdfKind); if (to == null || !Put(to, b)) return; S.Dirty = false; long a = S.Before; var less = a > 0 && S.S.Opts.Pack != "none" && b.Length < a ? (int)Math.Round((1 - (double)b.Length / a) * 100) : 0;
            int k = await Tell(T("Saved", "Salvato"), $"{Path.GetFileName(to)}, {Core.Size(b.Length, Prefs.It)}{(less > 0 ? T($", {less}% smaller", $", il {less}% in meno") : "")}", T("What you opened has not been touched, unless you chose the same name.", "Quello che hai aperto non è stato toccato, a meno che tu non abbia scelto lo stesso nome."), T("Keep working", "Continua a lavorare"), T("Show in the folder", "Mostra nella cartella"), T("Close the document", "Chiudi il documento")); if (k == 1) Ui.Reveal(to); else if (k == 2) CloseNow();
        }
        finally { _saving = false; }
    }

    // ---------------------------------------------------------------- pictures and signature
    static string PicKind => T("Pictures", "Immagini") + "|*.jpg;*.jpeg;*.png;*.webp;*.gif;*.bmp;*.tif;*.tiff;*.heic";
    public void PutPicture(byte[] bytes, Pixels p, double width) { var id = Core.Uid(); S.Assets[id] = new Asset(bytes, WinSystem.Show(p)); double w = Math.Min(width, P.Dims.w * .7); _sheet.Put(new Item { T = "image", Img = id, W = w, H = w * p.H / p.W }); }
    async void ChoosePicture()
    {
        var l = Ui.Open(PicKind, false); if (l.Length == 0) return; Loading(T("Opening ", "Apro ") + Path.GetFileName(l[0])); try { var (b, p) = await S.Light.Run(() => { var raw = File.ReadAllBytes(l[0]); var x = Engine.Sys.Decode(raw) ?? throw new PdfFail("damaged"); double k = Math.Min(1, 2400.0 / Math.Max(x.W, x.H)); if (k < 1) x = x.Scale(Math.Max(1, (int)Math.Round(x.W * k)), Math.Max(1, (int)Math.Round(x.H * k))); bool jpg = raw.Length > 2 && raw[0] == 0xFF && raw[1] == 0xD8; return (jpg ? Engine.Sys.Jpeg(x, .92) : Engine.Sys.Png(x), x); }); PutPicture(b, p, 220); } catch (IOException) { Oops(new PdfFail("read")); } catch (Exception e) { Oops(e); } finally { Loading(null); }
    }
    /// <summary>Drawn, written or from a photo; never kept.</summary>
    public async void SignDlg()
    {
        var how = "draw"; var strokes = new List<List<Point>>(); Pixels? photo = null; var pad = new SignPad(strokes); var written = ""; var ink = new SolidColorBrush(System.Windows.Media.Color.FromRgb(0x12, 0x25, 0x6b)); var body = new ContentControl { Focusable = false }; var fam = new FontFamily("Segoe Script, Ink Free, Comic Sans MS"); var name = Ui.Text(T("A photo of the signature on white paper: the white is removed.", "Una foto della firma su carta bianca: il bianco viene tolto."), 12.8, color: "Muted");
        void Look() { if (how == "draw") body.Content = Ui.Col(8, pad, Ui.Link(T("Clear", "Cancella"), () => { strokes.Clear(); pad.InvalidateVisual(); })); else if (how == "type") { var f = Ui.Field(written, v => written = v, "sg-text", 60); f.FontFamily = fam; f.FontSize = 26; f.Foreground = Theme.Dark ? Theme.B("Text") : ink; f.MinHeight = 64; body.Content = Ui.Labelled(T("Name", "Nome"), f); Dispatcher.BeginInvoke(System.Windows.Threading.DispatcherPriority.Input, () => f.Focus()); } else { var im = new Image { MaxHeight = 150, Stretch = Stretch.Uniform }; if (photo != null) im.Source = WinSystem.Show(photo); body.Content = Ui.Col(10, Ui.Btn("image", T("Choose a picture", "Scegli un’immagine"), async () => { var l = Ui.Open(PicKind, false); if (l.Length == 0) return; try { photo = await S.Light.Run(() => Lift(File.ReadAllBytes(l[0]))); name.Text = Path.GetFileName(l[0]); Look(); } catch (IOException) { Oops(new PdfFail("read")); } catch (Exception e) { Oops(e); } }), name.Parent is StackPanel ? Again() : name, photo != null ? Ui.Box(im, "Alt") : null); TextBlock Again() { ((StackPanel)name.Parent).Children.Remove(name); return name; } } } Look();
        var r = await Ask(T("Your signature", "La tua firma"), Ui.Col(16, Ui.Seg(how, v => { how = v; Look(); }, ("draw", T("Draw", "Disegna")), ("type", T("Write", "Scrivi")), ("pic", T("Picture", "Immagine"))), body, Ui.Hint(T("It stays in this window and disappears when you close it. It is a picture of a signature, not a digital signature with legal value.", "Resta in questa finestra e sparisce quando la chiudi. È l’immagine di una firma, non una firma digitale con valore legale."))), T("Put it on the page", "Mettila sulla pagina"), null, () =>
        {
            if (how == "pic") return photo == null ? null : Trim(photo); if (how == "draw" ? strokes.Count == 0 : written.Trim() == "") return null; var v = new DrawingVisual(); using (var d = v.RenderOpen()) if (how == "draw") SignPad.Paint(d, strokes); else { double s = 170; FormattedText t; do { t = new FormattedText(written.Trim(), System.Globalization.CultureInfo.InvariantCulture, FlowDirection.LeftToRight, new Typeface(fam, FontStyles.Normal, FontWeights.Normal, FontStretches.Normal), s, ink, 1); s -= 8; } while (t.WidthIncludingTrailingWhitespace > 1140 && s > 20); d.DrawText(t, new Point(30, 210 - t.Height / 2)); } var b = new RenderTargetBitmap(1200, 420, 96, 96, PixelFormats.Pbgra32); b.Render(v); return Trim(WinSystem.Read(b));
        }); if (r != null) PutPicture(Engine.Sys.Png(r), r, 170);
    }
    /// <summary>Ink without the paper.</summary>
    static Pixels Lift(byte[] raw) { var p = Engine.Sys.Decode(raw) ?? throw new PdfFail("damaged"); double k = Math.Min(1, 1200.0 / Math.Max(p.W, p.H)); if (k < 1) p = p.Scale(Math.Max(1, (int)Math.Round(p.W * k)), Math.Max(1, (int)Math.Round(p.H * k))); var b = (byte[])p.Rgba.Clone(); for (int i = 0; i < b.Length; i += 4) { double l = Math.Min(b[i], Math.Min(b[i + 1], b[i + 2])) * .5 + (b[i] + b[i + 1] + b[i + 2]) / 6.0; b[i + 3] = Math.Min(b[i + 3], (byte)(l > 200 ? 0 : l > 140 ? Math.Round((200 - l) / 60 * 255) : 255)); } return new Pixels(p.W, p.H, b); }
    static Pixels? Trim(Pixels p) { int a = p.W, b = p.H, c = -1, e = -1; for (int y = 0; y < p.H; y++) for (int x = 0; x < p.W; x++) if (p.Rgba[(y * p.W + x) * 4 + 3] > 12) { a = Math.Min(a, x); c = Math.Max(c, x); b = Math.Min(b, y); e = Math.Max(e, y); } if (c < 0) return null; int w = c - a + 9, h = e - b + 9; var o = new byte[w * h * 4]; for (int y = b; y <= e; y++) Buffer.BlockCopy(p.Rgba, (y * p.W + a) * 4, o, ((y - b + 4) * w + 4) * 4, (c - a + 1) * 4); return new Pixels(w, h, o); }
}

/// <summary>Where the signature is drawn: the line is thinner when the hand is quick.</summary>
public sealed class SignPad : FrameworkElement
{
    readonly List<List<Point>> _s; public SignPad(List<List<Point>> s) { _s = s; Height = 166; Cursor = Cursors.Pen; ClipToBounds = true; this.Key("sg-pad"); this.Named(T("Draw your signature here", "Disegna qui la firma")); }
    static readonly SolidColorBrush Ink = Make(); static SolidColorBrush Make() { var b = new SolidColorBrush(Color.FromRgb(0x12, 0x25, 0x6b)); b.Freeze(); return b; }
    public static void Paint(DrawingContext d, List<List<Point>> strokes)
    {
        foreach (var s in strokes) { if (s.Count < 3) { d.DrawEllipse(Ink, null, s[0], 4, 4); continue; } for (int i = 1; i < s.Count - 1; i++) { var (a, b, c) = (s[i - 1], s[i], s[i + 1]); var g = new StreamGeometry(); using (var x = g.Open()) { x.BeginFigure(new Point((a.X + b.X) / 2, (a.Y + b.Y) / 2), false, false); x.QuadraticBezierTo(b, new Point((b.X + c.X) / 2, (b.Y + c.Y) / 2), true, true); } d.DrawGeometry(null, new Pen(Ink, Math.Max(3.5, 9 - (c - a).Length / 14)) { StartLineCap = PenLineCap.Round, EndLineCap = PenLineCap.Round, LineJoin = PenLineJoin.Round }, g); } }
    }
    public void Draw(params Point[] l) { _s.Add([.. l.Select(p => new Point(p.X / K, p.Y / K))]); InvalidateVisual(); }
    double K => ActualWidth / 1200; protected override void OnRender(DrawingContext d) { d.DrawRoundedRectangle(Brushes.White, new Pen(Theme.B("BorderStrong"), 1), new Rect(.5, .5, ActualWidth - 1, ActualHeight - 1), 10, 10); d.PushTransform(new ScaleTransform(K, K)); Paint(d, _s); d.Pop(); }
    protected override void OnMouseLeftButtonDown(MouseButtonEventArgs e) { CaptureMouse(); _s.Add([At(e)]); InvalidateVisual(); e.Handled = true; } Point At(MouseEventArgs e) { var p = e.GetPosition(this); return new Point(p.X / K, p.Y / K); }
    protected override void OnMouseMove(MouseEventArgs e) { if (!IsMouseCaptured) return; var p = At(e); if ((p - _s[^1][^1]).Length < 1) return; _s[^1].Add(p); InvalidateVisual(); } protected override void OnMouseLeftButtonUp(MouseButtonEventArgs e) => ReleaseMouseCapture();
}
