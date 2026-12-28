package com.vaultsemplice.pdfstudio;

import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import com.vaultsemplice.kit.Kit;
import com.vaultsemplice.pdfstudio.core.Core;
import com.vaultsemplice.pdfstudio.core.Item;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What was added to a page, drawn in the same way on the screen and in the pictures. */
final class Draw {
    private Draw() { }
    static final Set<String> LINES = Set.of("rect", "oval", "line", "arrow", "pen");
    static final int BLUE = 0xFF1F5EFF;
    private static Paint ready(Item it, Paint p) { p.setTypeface(Faces.std(it.font, it.bold, false)); p.setTextSize((float) it.size); p.setSubpixelText(true); p.setLinearText(true); return p; }
    /** The box of a text, as large as its words. */
    static void fit(Item it) { var p = ready(it, new Paint()); var l = it.text.replace("\r", "").split("\n", -1); double w = it.size; for (var s : l) w = Math.max(w, p.measureText(s)); it.w = w + 1; it.h = it.size * 1.2 * l.length; }
    static Path path(Item it) { var g = new Path(); boolean shut = it.t.equals("rect") || it.t.equals("oval"); for (var s : Core.shape(it)) { var p = s.p(); switch (s.k()) { case 'M' -> { if (shut && !g.isEmpty()) g.close(); g.moveTo((float) p[0], (float) p[1]); } case 'L' -> g.lineTo((float) p[0], (float) p[1]); case 'C' -> g.cubicTo((float) p[0], (float) p[1], (float) p[2], (float) p[3], (float) p[4], (float) p[5]); case 'Q' -> g.quadTo((float) p[0], (float) p[1], (float) p[2], (float) p[3]); default -> { } } } if (shut) g.close(); return g; }
    /** The rows of a text, with 0, 0 in the middle of its box. */
    static void words(Canvas c, Item it, Paint p) { ready(it, p); p.setStyle(Paint.Style.FILL); int n = 0; for (var s : it.text.replace("\r", "").split("\n", -1)) { float w = p.measureText(s); double x = it.align.equals("right") ? it.w / 2 - w : it.align.equals("center") ? -w / 2 : -it.w / 2; c.drawText(s, (float) x, (float) (-it.h / 2 + n++ * it.size * 1.2 + it.size * .95), p); } }

    /** r: how much the page is turned as it is seen. The canvas measures in points of the page. */
    static void items(Canvas c, List<Item> l, Map<String, Asset> pics, double w, double h, int r) {
        var p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG); for (var it : l) if (it.t.equals("mark")) one(c, it, pics, w, h, r, p); for (var it : l) if (!it.t.equals("mark")) one(c, it, pics, w, h, r, p);
    }
    private static void one(Canvas c, Item it, Map<String, Asset> pics, double w, double h, int r, Paint p) {
        var v = Core.toView(it.x, it.y, r, w, h); c.save(); c.translate((float) v[0], (float) v[1]); c.rotate((float) (it.a + r)); p.reset(); p.setAntiAlias(true); p.setFilterBitmap(true); p.setColor(Kit.hex(it.color)); p.setAlpha((int) Math.round(255 * Math.min(1, Math.max(0, it.op)))); var box = new RectF((float) -it.w / 2, (float) -it.h / 2, (float) it.w / 2, (float) it.h / 2);
        switch (it.t) {
            case "mark" -> { p.setBlendMode(BlendMode.MULTIPLY); c.drawRect(box, p); } // the words stay as dark as they are
            case "text" -> words(c, it, p);
            case "image" -> { var a = pics.get(it.img); if (a != null) c.drawBitmap(a.look(), null, box, p); }
            case "link" -> { p.setColor(0x141F5EFF); c.drawRoundRect(box, 2, 2, p); p.setColor(BLUE); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1); p.setPathEffect(new DashPathEffect(new float[]{5, 3}, 0)); c.drawRoundRect(box, 2, 2, p); }
            case "rect", "oval", "line", "arrow", "pen" -> { boolean sharp = it.t.equals("rect") || it.t.equals("oval"); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth((float) (it.line <= 0 ? 2 : it.line)); p.setStrokeCap(sharp ? Paint.Cap.BUTT : Paint.Cap.ROUND); p.setStrokeJoin(it.t.equals("rect") ? Paint.Join.MITER : Paint.Join.ROUND); c.drawPath(path(it), p); }
            default -> { p.setColor(0xFF000000); c.drawRect(box, p); }
        }
        c.restore();
    }
    /** The page as a picture, with the things drawn into it. */
    static byte[] flat(Bitmap back, List<Item> items, Map<String, Asset> pics, double pw, double ph, int w, int h, boolean gray, double q) {
        var b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(0xFFFFFFFF); var c = new Canvas(b); if (back != null) c.drawBitmap(back, null, new Rect(0, 0, w, h), new Paint(Paint.FILTER_BITMAP_FLAG)); c.scale((float) (w / pw), (float) (h / ph)); items(c, items, pics, pw, ph, 0);
        if (gray) { var row = new int[w]; for (int y = 0; y < h; y++) { b.getPixels(row, 0, w, 0, y, w, 1); for (int i = 0; i < w; i++) { int v = row[i], g = (int) Math.round(.3 * (v >> 16 & 255) + .59 * (v >> 8 & 255) + .11 * (v & 255)); row[i] = 0xFF000000 | g << 16 | g << 8 | g; } b.setPixels(row, 0, w, 0, y, w, 1); } } var o = Droid.pack(b, false, q); b.recycle(); return o;
    }
}
