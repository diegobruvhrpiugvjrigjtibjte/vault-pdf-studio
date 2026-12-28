package com.vaultsemplice.pdfstudio.core;

import java.net.IDN;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Small pieces shared by the engine and by the interface. */
public final class Core {
    private Core() { }
    public static final int MAX_PAGES = 3000, MAX_ITEMS = 300, MAX_TEXT = 4000;
    public static final long MAX_BYTES = 200_000_000;
    public static String uid() { return Bytes.hex(Bytes.random(8)); }
    public static boolean blank(String s) { return s == null || s.trim().isEmpty(); }

    private static final Pattern RANGE = Pattern.compile("^(\\d{0,9})(?:([-–])(\\d{0,9}))?$");
    /** "1-3, 5, 8-" becomes groups of pages counted from 0; null when something is wrong. */
    public static List<List<Integer>> ranges(String text, int n) {
        var o = new ArrayList<List<Integer>>();
        for (var raw : text.split("[,;\n]+")) {
            var s = raw.replaceAll("\\s+", ""); if (s.isEmpty()) continue;
            var m = RANGE.matcher(s); if (!m.matches()) return null; String g1 = m.group(1), g3 = m.group(3) == null ? "" : m.group(3); if (g1.isEmpty() && g3.isEmpty()) return null;
            int a = g1.isEmpty() ? 1 : Integer.parseInt(g1), b = m.group(2) == null ? a : g3.isEmpty() ? n : Integer.parseInt(g3);
            if (a < 1 || b < 1 || a > n || b > n) return null;
            var l = new ArrayList<Integer>(); if (a <= b) for (int i = a; i <= b; i++) l.add(i - 1); else for (int i = a; i >= b; i--) l.add(i - 1); o.add(l);
        }
        return o.isEmpty() ? null : o;
    }
    public static String spell(Collection<Integer> list) {
        var l = new ArrayList<>(new TreeSet<>(list)); var o = new StringBuilder();
        for (int i = 0; i < l.size(); i++) { int a = l.get(i); while (i + 1 < l.size() && l.get(i + 1) == l.get(i) + 1) i++; if (o.length() > 0) o.append(", "); o.append(a + 1); if (l.get(i) != a) o.append('-').append(l.get(i) + 1); }
        return o.toString();
    }

    public static int turn(int r) { return (r % 360 + 360) % 360; }
    public static boolean flat(int r) { return r == 90 || r == 270; }
    public static double[] toView(double x, double y, int r, double w, double h) { return r == 90 ? new double[]{h - y, x} : r == 180 ? new double[]{w - x, h - y} : r == 270 ? new double[]{y, w - x} : new double[]{x, y}; }
    public static double[] fromView(double x, double y, int r, double w, double h) { return r == 90 ? new double[]{y, h - x} : r == 180 ? new double[]{w - x, h - y} : r == 270 ? new double[]{w - y, x} : new double[]{x, y}; }

    private static String fill(String s, Map<String, String> v) { for (var k : new String[]{"n", "N", "date", "file"}) if (v.get(k) != null) s = s.replace("{" + k + "}", v.get(k)); return s; }
    /** Numbers, heading and watermark of a page. w, h: the page before it is turned; r: how much it is turned. */
    public static List<Item> marksOf(Marks o, int i, int total, double w, double h, int r, Map<String, String> vars) {
        double W = flat(r) ? h : w, H = flat(r) ? w : h; var l = new ArrayList<Item>(); var v = new HashMap<>(vars); v.put("n", "" + (i + 1)); v.put("N", "" + total);
        if (o.num && i + 1 >= o.from) {
            int n = i + 1 - o.from + o.start, N = total - o.from + o.start;
            line(l, switch (o.numStyle) { case "of" -> n + " / " + N; case "dash" -> "- " + n + " -"; case "zero" -> String.format(Locale.ROOT, "%06d", n); default -> "" + n; }, o.numPos, o.numSize, o.numColor, W, H, r, w, h);
        }
        if (o.head) line(l, fill(o.headText, v), o.headPos, o.headSize, o.headColor, W, H, r, w, h);
        if (o.water && !blank(o.waterText)) {
            var text = fill(o.waterText.trim().replace("\r", ""), v); if (text.length() > 300) text = text.substring(0, 300); var lines = text.split("\n", -1); int longest = 4, rows = lines.length; for (var x : lines) longest = Math.max(longest, x.length());
            if (o.tile) {
                double size = Math.max(8, Math.min(W, H) * 0.034), bw = size * 0.62 * longest + size * 3, bh = size * 1.2 * rows + size * 4, D = Math.sqrt(W * W + H * H), c = Math.cos(Math.PI / 6), s = Math.sin(Math.PI / 6); int row = 0;
                for (double y = -D / 2; y < D / 2 && l.size() < 400; y += bh, row++) for (double x = -D / 2 + row % 2 * bw / 2; x < D / 2; x += bw) { double px = W / 2 + x * c + y * s, py = H / 2 - x * s + y * c; if (px > -bw / 2 && px < W + bw / 2 && py > -bw / 2 && py < H + bw / 2) put(l, look(o, text, size), px, py, bw, size * 1.2 * rows, -30, r, w, h); }
            } else { double D = Math.sqrt(W * W + H * H), size = Math.max(10, Math.min(D * 0.72 / (longest * 0.6), H * 0.16)); put(l, look(o, text, size), W / 2, H / 2, D, size * 1.2 * rows, -Math.toDegrees(Math.atan2(H, W)), r, w, h); }
        }
        return l;
    }
    private static Item look(Marks o, String text, double size) { var t = new Item(); t.text = text; t.color = o.waterColor; t.op = o.waterOp; t.bold = true; t.align = "center"; t.size = size; return t; }
    private static void put(List<Item> l, Item it, double x, double y, double bw, double bh, double ang, int r, double w, double h) { var p = fromView(x, y, r, w, h); it.at(p[0], p[1], bw, bh); it.a = ang - r; it.id = "m" + l.size(); l.add(it); }
    private static void line(List<Item> l, String text, String pos, double size, String color, double W, double H, int r, double w, double h) {
        if (text.isEmpty()) return; double m = Math.max(14, Math.min(W, H) * 0.045), lh = size * 1.2; var t = new Item(); t.text = text; t.size = size; t.color = color; t.align = pos.charAt(1) == 'l' ? "left" : pos.charAt(1) == 'c' ? "center" : "right";
        put(l, t, W / 2, pos.charAt(0) == 't' ? m + lh / 2 : H - m - lh / 2, W - 2 * m, lh, 0, r, w, h);
    }

    // ---------------------------------------------------------------- JPEG: the hidden data is dropped without touching the picture
    private static int u2(byte[] b, int i) { return (b[i] & 255) << 8 | b[i + 1] & 255; }
    private static List<int[]> segments(byte[] b) {
        if (b.length < 4 || b[0] != (byte) 0xFF || b[1] != (byte) 0xD8) return null; var o = new ArrayList<int[]>(); int i = 2;
        while (i + 4 <= b.length) {
            if (b[i] != (byte) 0xFF) return null; while (i + 1 < b.length && b[i + 1] == (byte) 0xFF) i++; if (i + 4 > b.length) return null;
            int m = b[i + 1] & 255; if (m == 0xDA || m == 0xD9) { o.add(new int[]{m, i, b.length}); return o; }
            int n = u2(b, i + 2); if (n < 2 || i + 2 + n > b.length) return null; o.add(new int[]{m, i, i + 2 + n}); i += 2 + n;
        }
        return null;
    }
    private static boolean secret(int m) { return m == 0xE1 || m == 0xFE || m >= 0xE3 && m <= 0xEF && m != 0xEE; } // colours (APP2, APP14) stay
    public static byte[] cleanJpeg(byte[] b) {
        var s = segments(b); if (s == null) return b; boolean any = false; for (var x : s) any |= secret(x[0]); if (!any) return b;
        var o = new Bytes.Out(b.length); o.put(new byte[]{(byte) 0xFF, (byte) 0xD8}); for (var x : s) if (!secret(x[0])) o.write(b, x[1], x[2] - x[1]); return o.toByteArray();
    }
    public static final class Exif { public boolean any, gps; public String make = "", model = "", date = "", artist = ""; public int orientation = 1; public String camera() { return (make + " " + model).trim(); } }
    private static final class Tiff {
        final byte[] b; final int o; final boolean le; Tiff(byte[] b, int o) { this.b = b; this.o = o; le = b[o] == 'I'; }
        int u(int at, int n) { if (at < 0 || o + at + n > b.length) return 0; int v = 0; for (int k = 0; k < n; k++) v |= (b[o + at + k] & 255) << (8 * (le ? k : n - 1 - k)); return v; }
        String txt(int at, int len) { var q = new StringBuilder(); for (int k = 0; k < Math.min(len, 80) && at + k >= 0 && o + at + k < b.length && b[o + at + k] != 0; k++) q.append((char) (b[o + at + k] & 255)); return q.toString().trim(); }
    }
    public static Exif exif(byte[] b) {
        var r = new Exif(); var s = segments(b); if (s == null) return r;
        for (var x : s) {
            if (x[0] != 0xE1) continue; r.any = true; if (x[2] - x[1] < 20 || !Bytes.latin(b, x[1] + 4, 4).equals("Exif")) continue; var t = new Tiff(java.util.Arrays.copyOfRange(b, x[1], x[2]), 10); int d = t.u(4, 4), c = Math.min(100, t.u(d, 2));
            for (int i = 0; i < c; i++) {
                int p = d + 2 + i * 12, tag = t.u(p, 2), len = t.u(p + 4, 4), at = len > 4 ? t.u(p + 8, 4) : p + 8;
                switch (tag) { case 0x112 -> r.orientation = Math.min(8, Math.max(1, t.u(p + 8, 2))); case 0x10F -> r.make = t.txt(at, len); case 0x110 -> r.model = t.txt(at, len); case 0x132 -> r.date = t.txt(at, len); case 0x13B -> r.artist = t.txt(at, len); case 0x8825 -> r.gps = true; default -> { } }
            }
            break;
        }
        return r;
    }

    // ---------------------------------------------------------------- personal data recognised by its shape
    private static boolean luhn(String s) { int t = 0, n = 0; for (int i = s.length() - 1; i >= 0; i--) { int x = s.charAt(i) - '0'; if (x < 0 || x > 9) continue; if (n++ % 2 == 1) { x *= 2; if (x > 9) x -= 9; } t += x; } return n >= 13 && t % 10 == 0; }
    private static boolean iban(String s) { var x = s.replaceAll("\\s", "").toUpperCase(Locale.ROOT); if (x.length() < 15 || x.length() > 34) return false; int m = 0; x = x.substring(4) + x.substring(0, 4); for (int i = 0; i < x.length(); i++) { char c = x.charAt(i); int v = c >= 'A' && c <= 'Z' ? c - 55 : c - '0'; m = v > 9 ? (m * 100 + v) % 97 : (m * 10 + v) % 97; } return m == 1; }
    private static final Pattern PHONE_START = Pattern.compile("^(\\+|00|3|0|\\()"), A_DATE = Pattern.compile("^[0-9]{1,2}[./-][0-9]{1,2}[./-][0-9]{4}$");
    private record Kind(Pattern re, Predicate<String> ok, boolean trim) { }
    private static final Map<String, Kind> KINDS = new LinkedHashMap<>();
    static {
        KINDS.put("email", new Kind(Pattern.compile("[\\p{L}0-9._%+-]+@[\\p{L}0-9.-]+\\.\\p{L}{2,}"), null, false));
        KINDS.put("phone", new Kind(Pattern.compile("(?<![\\p{L}0-9])(?:(?:\\+|00)[0-9]{1,3}[ .\\-/]?)?(?:\\([0-9]{1,4}\\)[ .\\-/]?)?[0-9](?:[ .\\-/]?[0-9]){7,12}(?![\\p{L}0-9])"), s -> PHONE_START.matcher(s).find() && !A_DATE.matcher(s).find(), false));
        KINDS.put("iban", new Kind(Pattern.compile("(?<![A-Za-z0-9])[A-Z]{2}[0-9]{2}(?: ?[A-Z0-9]){11,30}(?![A-Za-z0-9])"), Core::iban, true));
        KINDS.put("card", new Kind(Pattern.compile("(?<![0-9])[0-9](?:[ -]?[0-9]){12,18}(?![0-9])"), Core::luhn, false));
        KINDS.put("cf", new Kind(Pattern.compile("(?<![A-Za-z0-9])[A-Z]{6}[0-9LMNPQRSTUV]{2}[ABCDEHLMPRST][0-9LMNPQRSTUV]{2}[A-Z][0-9LMNPQRSTUV]{3}[A-Z](?![A-Za-z0-9])", Pattern.CASE_INSENSITIVE), null, false));
        KINDS.put("date", new Kind(Pattern.compile("(?<![0-9])(?:0?[1-9]|[12][0-9]|3[01])[./-](?:0?[1-9]|1[0-2])[./-](?:19|20)[0-9]{2}(?![0-9])"), null, false));
    }
    /** Where a text has these kinds of data, or this word: from and to of every place. */
    public static List<int[]> find(String text, Collection<String> kinds, String word) {
        var o = new ArrayList<int[]>();
        for (var k : kinds) {
            var f = KINDS.get(k); if (f == null) continue; var m = f.re.matcher(text);
            while (m.find()) { var s = m.group(); if (f.trim) while (s.length() > 14 && !f.ok.test(s)) { s = s.substring(0, s.length() - 1); while (s.endsWith(" ")) s = s.substring(0, s.length() - 1); } if (f.ok == null || f.ok.test(s)) o.add(new int[]{m.start(), m.start() + s.length()}); }
        }
        if (!blank(word)) { var w = word.trim(); for (int i = 0; i + w.length() <= text.length(); ) if (text.regionMatches(true, i, w, 0, w.length())) { o.add(new int[]{i, i + w.length()}); i += w.length(); } else i++; }
        o.sort((a, b) -> a[0] != b[0] ? a[0] - b[0] : a[1] - b[1]); var r = new ArrayList<int[]>(); for (var x : o) { var z = r.isEmpty() ? null : r.get(r.size() - 1); if (z != null && x[0] <= z[1]) z[1] = Math.max(z[1], x[1]); else r.add(x); } return r;
    }

    private static final Pattern ENDING = Pattern.compile("\\.(pdf|jpe?g|png|webp|gif|bmp|tiff?|heic)$", Pattern.CASE_INSENSITIVE);
    public static String fileName(String s) {
        s = ENDING.matcher(s).replaceAll("").replaceAll("[\\x00-\\x1f<>:\"/\\\\|?*]+", " ").replaceAll("\\s+", " "); int a = 0, z = s.length(); while (a < z && (s.charAt(a) == '.' || s.charAt(a) == ' ')) a++; while (z > a && (s.charAt(z - 1) == '.' || s.charAt(z - 1) == ' ')) z--; s = s.substring(a, z); return s.length() > 100 ? s.substring(0, 100) : s;
    }
    public static String size(long n, boolean it) {
        double v = n < 1000 ? n : n < 1e6 ? n / 1e3 : n / 1e6; var u = n < 1000 ? "B" : n < 1e6 ? "KB" : "MB"; var s = v >= 100 || u.equals("B") ? "" + Math.round(v) : String.format(Locale.ROOT, "%.1f", v); return (it ? s.replace('.', ',') : s) + " " + u;
    }

    /** One step of a drawing: k is M, L, C, Q or Z. */
    public record Step(char k, double... p) { }
    /** Lines, arrows, frames, ovals and strokes, around the centre of the item: the same for the screen and for the file. */
    public static List<Step> shape(Item it) {
        double w = it.w / 2, h = it.h / 2, k = 0.5523; var o = new ArrayList<Step>();
        switch (it.t) {
            case "rect" -> { o.add(new Step('M', -w, -h)); o.add(new Step('L', w, -h)); o.add(new Step('L', w, h)); o.add(new Step('L', -w, h)); o.add(new Step('Z')); }
            case "oval" -> { o.add(new Step('M', w, 0)); o.add(new Step('C', w, h * k, w * k, h, 0, h)); o.add(new Step('C', -w * k, h, -w, h * k, -w, 0)); o.add(new Step('C', -w, -h * k, -w * k, -h, 0, -h)); o.add(new Step('C', w * k, -h, w, -h * k, w, 0)); o.add(new Step('Z')); }
            case "line", "arrow" -> { double l = Math.min(it.w, 6 + it.line * 3); o.add(new Step('M', -w, 0)); o.add(new Step('L', w, 0)); if (it.t.equals("arrow")) { o.add(new Step('M', w - l * 0.88, -l * 0.48)); o.add(new Step('L', w, 0)); o.add(new Step('L', w - l * 0.88, l * 0.48)); } }
            default -> {
                if (it.pts == null || it.pts.isEmpty()) return o; var p = new ArrayList<double[]>(); for (var q : it.pts) p.add(new double[]{q[0] * it.w, q[1] * it.h}); o.add(new Step('M', p.get(0)[0], p.get(0)[1]));
                for (int i = 1; i < p.size() - 1; i++) { double[] a = p.get(i), b = p.get(i + 1); o.add(new Step('Q', a[0], a[1], (a[0] + b[0]) / 2, (a[1] + b[1]) / 2)); } var z = p.get(p.size() - 1); o.add(new Step('L', z[0], z[1]));
            }
        }
        return o;
    }
    private static final Pattern MAIL = Pattern.compile("^[^\\s@/:]+@[^\\s@/]+\\.[^\\s@/]+$"), TEL = Pattern.compile("^\\+?[0-9][0-9\\s().-]{5,}$"), WEB = Pattern.compile("^(https?|mailto|tel):", Pattern.CASE_INSENSITIVE), OTHER = Pattern.compile("^[a-z][a-z0-9+-]*:(?![0-9])", Pattern.CASE_INSENSITIVE);
    /** An address that can safely be put in a file, or nothing. */
    public static String link(String s) {
        s = s == null ? "" : s.trim(); if (s.isEmpty()) return "";
        if (MAIL.matcher(s).find()) s = "mailto:" + s; else if (TEL.matcher(s).find()) return "tel:" + s.replaceAll("[^0-9+]", ""); else if (!WEB.matcher(s).find()) { if (OTHER.matcher(s).find()) return ""; s = "https://" + s; }
        var scheme = s.substring(0, s.indexOf(':')).toLowerCase(Locale.ROOT); var rest = s.substring(s.indexOf(':') + 1); String o;
        if (scheme.startsWith("http")) {
            while (rest.startsWith("/")) rest = rest.substring(1); int e = 0; while (e < rest.length() && "/?#\\".indexOf(rest.charAt(e)) < 0) e++; var host = rest.substring(0, e); var tail = rest.substring(e).replace('\\', '/'); int at = host.lastIndexOf('@'); var user = at >= 0 ? host.substring(0, at + 1) : ""; host = host.substring(at + 1); int c = host.lastIndexOf(':'); var port = c > host.lastIndexOf(']') ? host.substring(c) : ""; host = host.substring(0, host.length() - port.length());
            if (!host.startsWith("[")) try { host = IDN.toASCII(host).toLowerCase(Locale.ROOT); } catch (IllegalArgumentException x) { return ""; }
            if (host.isEmpty() || !(host.contains(".") || host.equals("localhost") || host.startsWith("["))) return ""; o = scheme + "://" + escape(user) + host + port + (tail.isEmpty() || tail.charAt(0) != '/' ? "/" : "") + escape(tail);
        } else o = scheme + ":" + escape(rest);
        try { URI.create(o); } catch (IllegalArgumentException x) { return ""; } return o.length() > 2000 ? o.substring(0, 2000) : o;
    }
    private static String escape(String s) {
        var o = new StringBuilder(); for (byte x : s.getBytes(java.nio.charset.StandardCharsets.UTF_8)) { int c = x & 255; if (c <= 32 || c >= 127 || "()\\\"<>^`{|}".indexOf(c) >= 0) o.append(String.format(Locale.ROOT, "%%%02x", c)); else o.append((char) c); } return o.toString();
    }
}
