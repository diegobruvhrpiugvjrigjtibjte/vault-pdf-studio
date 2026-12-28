package com.vaultsemplice.pdfstudio;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.system.ErrnoException;
import android.system.Os;
import com.vaultsemplice.kit.Kit;
import com.vaultsemplice.pdfstudio.core.PdfFail;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;

/** Draws the pages of a document with the system itself. Used by one thread at a time. */
final class Paper {
    private final PdfRenderer r; private final ParcelFileDescriptor fd;
    Paper(byte[] pdf) {
        try { fd = hold(pdf); } catch (IOException | ErrnoException e) { throw new PdfFail("failed", e.toString()); }
        try { r = new PdfRenderer(fd); } catch (IOException | RuntimeException e) { try { fd.close(); } catch (IOException x) { /* gone */ } throw new PdfFail("damaged", e.toString()); }
    }
    /** The system wants a file: this one lives in memory, or on Android 10 it has no name and disappears with the app. */
    private static ParcelFileDescriptor hold(byte[] b) throws IOException, ErrnoException {
        if (Build.VERSION.SDK_INT >= 30) { FileDescriptor m = Os.memfd_create("page", 0); try { for (int n = 0; n < b.length; ) n += Os.write(m, b, n, Math.min(1 << 20, b.length - n)); Os.lseek(m, 0, android.system.OsConstants.SEEK_SET); return ParcelFileDescriptor.dup(m); } finally { Os.close(m); } }
        var f = File.createTempFile("page", null, Kit.app().getCacheDir()); try (var o = new FileOutputStream(f)) { o.write(b); return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY); } finally { f.delete(); }
    }
    int count() { return r.getPageCount(); }
    /** turn: quarters of a turn added to the ones of the page. */
    Bitmap draw(int i, int w, int h, int turn) {
        var b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(0xFFFFFFFF); try (var p = r.openPage(i)) {
            float pw = p.getWidth(), ph = p.getHeight(); boolean flat = turn % 2 != 0; var m = new Matrix(); m.setScale((flat ? h : w) / pw, (flat ? w : h) / ph); m.postRotate(turn * 90); if (turn == 1) m.postTranslate(w, 0); else if (turn == 2) m.postTranslate(w, h); else if (turn == 3) m.postTranslate(0, h); p.render(b, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
        }
        b.setHasAlpha(false); return b;
    }
    void close() { try { r.close(); } catch (RuntimeException e) { /* already closed */ } }
}
