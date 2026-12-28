using System.Runtime.InteropServices;

namespace PdfStudio;

/// <summary>Draws the pages, with the same library that Chrome uses.</summary>
public sealed partial class Paper : IDisposable
{
    static readonly Lock Gate = new(); static bool _on;
    nint _doc; readonly byte[] _bytes; GCHandle _pin; public int Count { get; }
    [LibraryImport("pdfium")] private static partial void FPDF_InitLibrary();
    [LibraryImport("pdfium")] private static partial nint FPDF_LoadMemDocument64(nint data, nuint size, nint password);
    [LibraryImport("pdfium")] private static partial void FPDF_CloseDocument(nint d);
    [LibraryImport("pdfium")] private static partial int FPDF_GetPageCount(nint d);
    [LibraryImport("pdfium")] private static partial nint FPDF_LoadPage(nint d, int i);
    [LibraryImport("pdfium")] private static partial void FPDF_ClosePage(nint p);
    [LibraryImport("pdfium")] private static partial nint FPDFBitmap_CreateEx(int w, int h, int format, nint data, int stride);
    [LibraryImport("pdfium")] private static partial void FPDFBitmap_Destroy(nint b);
    [LibraryImport("pdfium")] private static partial int FPDFBitmap_FillRect(nint b, int x, int y, int w, int h, uint c);
    [LibraryImport("pdfium")] private static partial void FPDF_RenderPageBitmap(nint b, nint p, int x, int y, int w, int h, int turn, int flags);

    public Paper(byte[] pdf)
    {
        _bytes = pdf; _pin = GCHandle.Alloc(_bytes, GCHandleType.Pinned);
        lock (Gate) { if (!_on) { FPDF_InitLibrary(); _on = true; } _doc = FPDF_LoadMemDocument64(_pin.AddrOfPinnedObject(), (nuint)pdf.Length, 0); if (_doc == 0) { _pin.Free(); throw new PdfFail("damaged"); } Count = FPDF_GetPageCount(_doc); }
    }
    /// <summary>A page on white, w × h points of the screen, turned by turn × 90 degrees more than it already is; blue, green, red, opacity.</summary>
    public byte[] Draw(int page, int w, int h, int turn = 0)
    {
        var o = new byte[w * h * 4]; var pin = GCHandle.Alloc(o, GCHandleType.Pinned);
        try { lock (Gate) { if (_doc == 0) return o; var p = FPDF_LoadPage(_doc, page); var b = FPDFBitmap_CreateEx(w, h, 4, pin.AddrOfPinnedObject(), w * 4); FPDFBitmap_FillRect(b, 0, 0, w, h, 0xFFFFFFFF); if (p != 0) { FPDF_RenderPageBitmap(b, p, 0, 0, w, h, turn, 1); FPDF_ClosePage(p); } FPDFBitmap_Destroy(b); } } finally { pin.Free(); }
        return o;
    }
    public void Dispose() { lock (Gate) { if (_doc == 0) return; FPDF_CloseDocument(_doc); _doc = 0; _pin.Free(); } GC.SuppressFinalize(this); }
    ~Paper() => Dispose();
}
