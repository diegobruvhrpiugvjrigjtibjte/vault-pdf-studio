package com.vaultsemplice.pdfstudio;

import android.graphics.Typeface;
import android.graphics.fonts.Font;
import android.graphics.fonts.FontFamily;
import com.vaultsemplice.kit.Kit;
import com.vaultsemplice.pdfstudio.core.FontFile;
import com.vaultsemplice.pdfstudio.core.PdfFont;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** The font to write with: the one inside the document, or one with the same measures as the standard ones of the PDF. */
final class Faces {
    private Faces() { }
    private static final Map<String, Typeface> STD = new HashMap<>(); private static final Map<PdfFont, Typeface> MINE = new WeakHashMap<>(); private static final Typeface NONE = Typeface.MONOSPACE;
    static synchronized Typeface std(String fam, boolean bold, boolean italic) {
        var n = (fam.equals("serif") ? "Serif" : fam.equals("mono") ? "Mono" : "Sans") + "-" + (bold && italic ? "BoldItalic" : bold ? "Bold" : italic ? "Italic" : "Regular"); var t = STD.get(n); if (t != null) return t;
        try { t = whole(new Font.Builder(Kit.app().getAssets(), "fonts/Liberation" + n + ".ttf").build()); } catch (IOException e) { t = Typeface.create(fam.equals("serif") ? Typeface.SERIF : fam.equals("mono") ? Typeface.MONOSPACE : Typeface.SANS_SERIF, bold ? italic ? Typeface.BOLD_ITALIC : Typeface.BOLD : italic ? Typeface.ITALIC : Typeface.NORMAL); } STD.put(n, t); return t;
    }
    /** The letters that the font does not have come from those of the phone. */
    private static Typeface whole(Font f) { return new Typeface.CustomFallbackBuilder(new FontFamily.Builder(f).build()).setStyle(f.getStyle()).setSystemFallback("sans-serif").build(); }
    /** The font inside the document, or null. */
    static synchronized Typeface own(PdfFont f) {
        var t = MINE.get(f); if (t == null) { t = NONE; var b = FontFile.make(f, "VaultPdf"); if (b != null) try { var d = ByteBuffer.allocateDirect(b.length); d.put(b); d.flip(); t = whole(new Font.Builder(d).build()); } catch (IOException | RuntimeException e) { android.util.Log.w("PdfStudio", "font not used: " + f.name + " " + e.getMessage()); } MINE.put(f, t); } return t == NONE ? null : t;
    }
    static Typeface of(PdfFont f) { var t = own(f); return t != null ? t : std(f.fam, f.bold, f.italic); }
}
