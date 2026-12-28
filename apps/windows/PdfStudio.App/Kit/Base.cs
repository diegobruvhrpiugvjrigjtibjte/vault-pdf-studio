using System.Collections.Concurrent;
using System.IO;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Media;

namespace VaultKit;

/// <summary>Language and look chosen by the person; nothing else is ever written on the disk.</summary>
public static class Prefs
{
    public static string App = "Vault"; public static bool NoSave; public static string Lang = "en", Look = "system"; public static event Action? Changed;
    static string File => Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), App, "preferences.txt");
    public static bool It => Lang == "it";
    public static void Load() { try { foreach (var l in System.IO.File.ReadAllLines(File)) { var p = l.Split('='); if (p.Length == 2 && p[0] == "language" && p[1] is "en" or "it") Lang = p[1]; if (p.Length == 2 && p[0] == "theme" && p[1] is "system" or "light" or "dark") Look = p[1]; } } catch (Exception e) when (e is IOException or UnauthorizedAccessException) { } }
    public static void Set(string? lang = null, string? look = null)
    {
        Lang = lang ?? Lang; Look = look ?? Look; if (look != null) Theme.Apply(); Changed?.Invoke(); if (NoSave) return;
        try { Directory.CreateDirectory(Path.GetDirectoryName(File)!); System.IO.File.WriteAllText(File, $"language={Lang}\ntheme={Look}\n"); } catch (Exception e) when (e is IOException or UnauthorizedAccessException) { }
    }
}
public static class Say
{
    /// <summary>The same sentence in the two languages.</summary>
    public static string T(string en, string it) => Prefs.It ? it : en;
    public static string N(int n, string one, string many) => n == 1 ? one : many;
}

public static class Theme
{
    public static bool Dark { get; private set; }
    static readonly Dictionary<string, (string light, string dark)> Colours = new()
    {
        ["Bg"] = ("#FFFFFF", "#0A0E16"), ["Panel"] = ("#FFFFFF", "#101623"), ["Alt"] = ("#F6F7F9", "#0D121D"), ["Text"] = ("#0B1220", "#E9EDF5"), ["Muted"] = ("#566074", "#9AA5BA"),
        ["Accent"] = ("#1F5EFF", "#6B97FF"), ["AccentDark"] = ("#1747C9", "#4F7DF0"), ["AccentSoft"] = ("#EAF0FF", "#15233F"), ["OnAccent"] = ("#FFFFFF", "#07101F"), ["Line"] = ("#E2E6EC", "#212B3D"), ["BorderStrong"] = ("#CFD5DF", "#2F3B52"),
        ["Ok"] = ("#0F7B4F", "#4ADE80"), ["Bad"] = ("#C2352F", "#F87171"), ["Warn"] = ("#9A5B00", "#FBBF24"), ["WarnSoft"] = ("#FFF6E6", "#2A1D0B"), ["Toast"] = ("#0B1220", "#E9EDF5"), ["ToastText"] = ("#FFFFFF", "#0B1220"), ["ToastIcon"] = ("#4ADE80", "#0F7B4F"), ["Shade"] = ("#730B1220", "#99000000"),
    };
    static bool System() { try { return Microsoft.Win32.Registry.GetValue(@"HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Themes\Personalize", "AppsUseLightTheme", 1) is 0; } catch { return false; } }
    public static event Action? Changed;
    public static void Apply()
    {
        Dark = Prefs.Look == "dark" || (Prefs.Look == "system" && System()); var res = Application.Current.Resources;
        foreach (var (k, (l, d)) in Colours) { var b = new SolidColorBrush((Color)ColorConverter.ConvertFromString(Dark ? d : l)); b.Freeze(); res[k] = b; }
        foreach (Window w in Application.Current.Windows) Frame(w); Changed?.Invoke();
    }
    [DllImport("dwmapi.dll")] static extern int DwmSetWindowAttribute(nint h, int k, ref int v, int n);
    public static void Frame(Window w) { var h = new System.Windows.Interop.WindowInteropHelper(w).Handle; if (h == 0) return; int v = Dark ? 1 : 0; DwmSetWindowAttribute(h, 20, ref v, 4); }
    public static Brush B(string k) => (Brush)Application.Current.Resources[k];
}

/// <summary>A thread of its own for work that must not stop the window. Last: the newest request goes first.</summary>
public sealed class Lane
{
    readonly BlockingCollection<Action> _q;
    public Lane(string name, bool last = false)
    {
        _q = last ? new(new ConcurrentStack<Action>()) : new(new ConcurrentQueue<Action>()); var t = new Thread(() => { foreach (var a in _q.GetConsumingEnumerable()) a(); }, 64 << 20) { IsBackground = true, Name = name }; t.SetApartmentState(ApartmentState.STA); t.Start();
    }
    public Task<T> Run<T>(Func<T> f)
    {
        var s = new TaskCompletionSource<T>(TaskCreationOptions.RunContinuationsAsynchronously); _q.Add(() => { try { s.SetResult(f()); } catch (Exception e) { s.SetException(e); } }); return s.Task;
    }
    public Task Run(Action f) => Run(() => { f(); return true; });
}
