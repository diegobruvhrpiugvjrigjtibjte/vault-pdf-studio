using System.IO;
using System.Windows;
using VaultKit;

namespace PdfStudio;

public partial class App : Application
{
    protected override void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e); Prefs.App = "Vault PDF Studio"; string? tool = null, test = null, shots = null; var files = new List<string>(); string? lang = null, look = null;
        foreach (var a in e.Args) { if (a.StartsWith("--tool=")) tool = a[7..]; else if (a.StartsWith("--lang=")) lang = a[7..]; else if (a.StartsWith("--theme=")) look = a[8..]; else if (a.StartsWith("--uitest=")) test = a[9..]; else if (a.StartsWith("--shots=")) shots = a[8..]; else if (a == "--no-save") Prefs.NoSave = true; else if (File.Exists(a)) files.Add(Path.GetFullPath(a)); }
        if (test != null || shots != null) Prefs.NoSave = true; else Prefs.Load(); if (lang is "en" or "it") Prefs.Lang = lang; if (look is "light" or "dark" or "system") Prefs.Look = look; Theme.Apply(); Microsoft.Win32.SystemEvents.UserPreferenceChanged += (_, x) => { if (x.Category == Microsoft.Win32.UserPreferenceCategory.General && Prefs.Look == "system") Dispatcher.BeginInvoke(Theme.Apply); };
        Faces.Sweep(); Engine.Sys = new WinSystem(); var w = new MainWindow(tool); MainWindow = w; w.Show(); DispatcherUnhandledException += (_, x) => { if (test != null) { UiTest.Crash(x.Exception); return; } x.Handled = true; w.Oops(x.Exception); };
        if (test != null) UiTest.Run(w, test, shots, files); else if (files.Count > 0) w.OpenFiles(files);
    }
}
