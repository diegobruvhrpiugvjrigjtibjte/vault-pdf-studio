package com.vaultsemplice.pdfstudio;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorSpace;
import android.graphics.Matrix;
import android.graphics.Paint;
import com.vaultsemplice.kit.Kit;
import com.vaultsemplice.pdfstudio.core.Core;
import com.vaultsemplice.pdfstudio.core.Item;
import com.vaultsemplice.pdfstudio.core.Pixels;
import com.vaultsemplice.pdfstudio.core.Sys;
import java.io.ByteArrayOutputStream;

/** Pictures and letters, with what Android already has. */
final class Droid implements Sys {
    /** Above this many points a picture is read smaller: the memory of a phone would not be enough. */
    private static final long MOST = 32_000_000;
    static Bitmap open(byte[] b, boolean turn, long most) {
        var o = new BitmapFactory.Options(); o.inJustDecodeBounds = true; BitmapFactory.decodeByteArray(b, 0, b.length, o); if (o.outWidth <= 0 || o.outHeight <= 0) return null; int k = 1; while ((long) (o.outWidth / k) * (o.outHeight / k) > most) k *= 2;
        o.inJustDecodeBounds = false; o.inSampleSize = k; o.inPreferredConfig = Bitmap.Config.ARGB_8888; o.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB); var r = BitmapFactory.decodeByteArray(b, 0, b.length, o); if (r == null) return null;
        int e = turn && b.length > 2 && (b[0] & 255) == 0xFF && (b[1] & 255) == 0xD8 ? Core.exif(b).orientation : 1; if (e < 2 || e > 8) return r; var m = new Matrix(); if (e == 2 || e == 4 || e == 5 || e == 7) m.postScale(-1, 1); m.postRotate(switch (e) { case 3, 4 -> 180; case 5, 8 -> 270; case 6, 7 -> 90; default -> 0; }); var t = Bitmap.createBitmap(r, 0, 0, r.getWidth(), r.getHeight(), m, true); if (t != r) r.recycle(); return t;
    }
    static Pixels read(Bitmap b) { int w = b.getWidth(), h = b.getHeight(); var o = new byte[w * h * 4]; var row = new int[w]; for (int y = 0, i = 0; y < h; y++) { b.getPixels(row, 0, w, 0, y, w, 1); for (int v : row) { o[i++] = (byte) (v >> 16); o[i++] = (byte) (v >> 8); o[i++] = (byte) v; o[i++] = (byte) (v >>> 24); } } return new Pixels(w, h, o); }
    static Bitmap show(Pixels p) { var b = Bitmap.createBitmap(p.w(), p.h(), Bitmap.Config.ARGB_8888); var row = new int[p.w()]; var s = p.rgba(); for (int y = 0, i = 0; y < p.h(); y++) { for (int x = 0; x < row.length; x++, i += 4) row[x] = (s[i + 3] & 255) << 24 | (s[i] & 255) << 16 | (s[i + 1] & 255) << 8 | s[i + 2] & 255; b.setPixels(row, 0, row.length, 0, y, row.length, 1); } return b; }
    static byte[] pack(Bitmap b, boolean png, double q) { var o = new ByteArrayOutputStream(1 << 18); b.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, (int) Math.min(100, Math.max(1, Math.round(q * 100))), o); return png ? o.toByteArray() : Core.cleanJpeg(o.toByteArray()); }
    static Bitmap fit(Bitmap b, double most) { double k = Math.min(1, most / Math.max(b.getWidth(), b.getHeight())); if (k == 1) return b; return show(read(b).scale(Math.max(1, (int) Math.round(b.getWidth() * k)), Math.max(1, (int) Math.round(b.getHeight() * k)))); }

    @Override public Pixels decode(byte[] file, boolean turn) { var b = open(file, turn, MOST); if (b == null) return null; var p = read(b); b.recycle(); return p; }
    @Override public byte[] jpeg(Pixels p, double q) { var b = show(p); var w = Bitmap.createBitmap(p.w(), p.h(), Bitmap.Config.ARGB_8888); w.eraseColor(0xFFFFFFFF); new Canvas(w).drawBitmap(b, 0, 0, null); b.recycle(); var o = pack(w, false, q); w.recycle(); return o; }
    @Override public Pixels text(Item it, double k) { var b = Bitmap.createBitmap(Math.max(1, (int) Math.ceil(it.w * k)), Math.max(1, (int) Math.ceil(it.h * k)), Bitmap.Config.ARGB_8888); var c = new Canvas(b); c.scale((float) k, (float) k); var p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG); p.setColor(Kit.hex(it.color)); c.translate((float) it.w / 2, (float) it.h / 2); Draw.words(c, it, p); var o = read(b); b.recycle(); return o; }
}
