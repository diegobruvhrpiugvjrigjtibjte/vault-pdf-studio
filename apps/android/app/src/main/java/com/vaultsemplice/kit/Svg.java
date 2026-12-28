package com.vaultsemplice.kit;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import java.util.HashMap;
import java.util.Map;

/** The icons: drawn from their outline, so they are sharp at every size. */
public final class Svg extends Drawable {
    private static final Map<String, Path> PATHS = new HashMap<>();
    private final IconData.Shape s; private final Path p; private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG); private final int size; private final float turn;
    public Svg(String name, double dp, int color) { this(name, dp, color, 0); }
    public Svg(String name, double dp, int color, float turn) { s = IconData.ALL.get(name); if (s == null) throw new IllegalArgumentException(name); p = path(name); size = Kit.dp(dp); this.turn = turn; paint.setColor(color); }
    public static boolean has(String name) { return IconData.ALL.containsKey(name); }
    static Path path(String n) { return PATHS.computeIfAbsent(n, k -> parse(IconData.ALL.get(k).d())); }
    @Override public int getIntrinsicWidth() { return Math.max(size, Math.round(size * (float) s.w() / s.h())); }
    @Override public int getIntrinsicHeight() { return size; }
    @Override public void draw(Canvas c) { var b = getBounds(); draw(c, b.exactCenterX(), b.exactCenterY(), size); }
    private void draw(Canvas c, float x, float y, float size) { c.save(); c.translate(x, y); c.rotate(turn); float k = size / s.h(); c.scale(k, k); c.translate(-s.w() / 2f, -s.h() / 2f); c.drawPath(p, paint); c.restore(); }
    /** Straight on a canvas, with its centre in x, y. */
    public static void draw(Canvas c, String name, float x, float y, float size, int color) { var d = new Svg(name, 1, color); d.draw(c, x, y, size); }
    @Override public void setAlpha(int a) { paint.setAlpha(a); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    // ---------------------------------------------------------------- the outline written as text
    private static Path parse(String d) {
        var p = new Path(); int n = d.length(); int[] at = {0}; float x = 0, y = 0, sx = 0, sy = 0, cx = 0, cy = 0; char cmd = 'M', was = ' ';
        while (true) {
            while (at[0] < n && " ,".indexOf(d.charAt(at[0])) >= 0) at[0]++; if (at[0] >= n) return p; char c = d.charAt(at[0]); if (Character.isLetter(c)) { cmd = c; at[0]++; } boolean r = Character.isLowerCase(cmd); float ox = r ? x : 0, oy = r ? y : 0;
            switch (Character.toUpperCase(cmd)) {
                case 'M' -> { x = ox + num(d, at); y = oy + num(d, at); p.moveTo(x, y); sx = x; sy = y; cmd = r ? 'l' : 'L'; }
                case 'L' -> { x = ox + num(d, at); y = oy + num(d, at); p.lineTo(x, y); }
                case 'H' -> { x = ox + num(d, at); p.lineTo(x, y); }
                case 'V' -> { y = oy + num(d, at); p.lineTo(x, y); }
                case 'C', 'S' -> { float a, b; if (Character.toUpperCase(cmd) == 'S') { boolean smooth = "CS".indexOf(was) >= 0; a = smooth ? 2 * x - cx : x; b = smooth ? 2 * y - cy : y; } else { a = ox + num(d, at); b = oy + num(d, at); } cx = ox + num(d, at); cy = oy + num(d, at); x = ox + num(d, at); y = oy + num(d, at); p.cubicTo(a, b, cx, cy, x, y); }
                case 'A' -> { float rx = num(d, at), ry = num(d, at), rot = num(d, at); boolean big = flag(d, at), sweep = flag(d, at); float ex = ox + num(d, at), ey = oy + num(d, at); arc(p, x, y, ex, ey, rx, ry, rot, big, sweep); x = ex; y = ey; }
                case 'Z' -> { p.close(); x = sx; y = sy; }
                default -> throw new IllegalArgumentException("outline " + cmd);
            }
            was = Character.toUpperCase(cmd);
        }
    }
    private static float num(String d, int[] at) { int i = at[0], n = d.length(); while (i < n && " ,".indexOf(d.charAt(i)) >= 0) i++; int a = i; boolean dot = false; if (i < n && "+-".indexOf(d.charAt(i)) >= 0) i++; while (i < n) { char c = d.charAt(i); if (c == '.' && !dot) dot = true; else if (c < '0' || c > '9') break; i++; } at[0] = i; return Float.parseFloat(d.substring(a, i)); }
    private static boolean flag(String d, int[] at) { while (" ,".indexOf(d.charAt(at[0])) >= 0) at[0]++; return d.charAt(at[0]++) == '1'; }
    private static void arc(Path p, float x0, float y0, float x1, float y1, float rx, float ry, float rot, boolean big, boolean sweep) {
        double f = Math.toRadians(rot), c = Math.cos(f), s = Math.sin(f), dx = (x0 - x1) / 2.0, dy = (y0 - y1) / 2.0, a = c * dx + s * dy, b = -s * dx + c * dy, k = a * a / (rx * rx) + b * b / (ry * ry); if (k > 1) { rx *= (float) Math.sqrt(k); ry *= (float) Math.sqrt(k); }
        double q = rx * rx * b * b + ry * ry * a * a, m = (big == sweep ? -1 : 1) * Math.sqrt(Math.max(0, ((double) rx * rx * ry * ry - q) / q)), cx = m * rx * b / ry, cy = -m * ry * a / rx, mx = c * cx - s * cy + (x0 + x1) / 2.0, my = s * cx + c * cy + (y0 + y1) / 2.0;
        double t0 = Math.atan2((b - cy) / ry, (a - cx) / rx), t1 = Math.atan2((-b - cy) / ry, (-a - cx) / rx), d = Math.toDegrees(t1 - t0) % 360; if (sweep && d < 0) d += 360; if (!sweep && d > 0) d -= 360;
        p.arcTo(new RectF((float) (mx - rx), (float) (my - ry), (float) (mx + rx), (float) (my + ry)), (float) Math.toDegrees(t0), (float) d, false); // the icons only have circles: they are never turned
    }
}
