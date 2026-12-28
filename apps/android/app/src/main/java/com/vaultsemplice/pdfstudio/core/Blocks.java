package com.vaultsemplice.pdfstudio.core;

import com.vaultsemplice.pdfstudio.core.PageText.Cut;
import com.vaultsemplice.pdfstudio.core.PageText.Glyph;
import com.vaultsemplice.pdfstudio.core.PageText.Piece;
import com.vaultsemplice.pdfstudio.core.PageText.Style;
import com.vaultsemplice.pdfstudio.core.PageText.TextEdit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import java.util.regex.Pattern;

/** From the letters of a page to lines and paragraphs that can be changed, and back. */
public final class Blocks {
    private Blocks() { }
    public static final class Line { public List<Glyph> g = new ArrayList<>(), twin = new ArrayList<>(); public double s0, s1, t, size, word; public String main = "", face = "", color = "", text = ""; double mid() { return (s0 + s1) / 2; } }
    /** Centre, size and angle, from the top left corner. */
    public record Rect4(double x, double y, double w, double h, double a) { }
    public record Ch(char c, int s) { }
    public record Run(int s, String text) { }
    /** A paragraph that can be changed. S goes along the line, T is the height of the baseline. */
    public static final class Block {
        public List<Line> lines = new ArrayList<>(); public double th, size, lead, left, right, indent, limit, gap; public String align = "left", text = ""; public List<Style> styles = new ArrayList<>(); public List<Ch> chars = new ArrayList<>(); public List<Integer> starts = new ArrayList<>(); public int main; public boolean locked; public Rect4 box;
        public List<Run> runs() { var o = new ArrayList<Run>(); var s = new StringBuilder(); for (int i = 0; i < chars.size(); i++) { s.append(chars.get(i).c); if (i + 1 == chars.size() || chars.get(i + 1).s != chars.get(i).s) { o.add(new Run(chars.get(i).s, s.toString())); s.setLength(0); } } return o; }
    }
    public static final class PageBlocks { public List<Block> list = new ArrayList<>(); public int total, scan; public double[] view = {}; }
    public static final class Look { public Double size; public String color, align, font; public boolean bold, italic; }
    public static final class Change { public List<Cut> cuts = new ArrayList<>(); public List<Piece> puts = new ArrayList<>(); public Set<String> other = new LinkedHashSet<>(), none = new LinkedHashSet<>(); public int more; }
    /** A piece of text of a page with the place of every letter, for searching. */
    public static final class TextRow { public String text = ""; public List<Integer> at = new ArrayList<>(); public List<Glyph> g = new ArrayList<>(); public double th; }
    public record Swapped(int n, List<Run> runs) { }

    private static boolean blank(String u) { for (int i = 0; i < u.length(); i++) if (!Character.isWhitespace(u.charAt(i)) && u.charAt(i) != '\u00a0') return false; return true; }
    private static final Pattern BULLET = Pattern.compile("^\\s*([^\\p{L}\\p{N}\\s]|\\(?[\\p{L}\\p{N}]{1,3}[.)])\\s*$"), LETTER = Pattern.compile("\\p{L}"), SMALL = Pattern.compile("^\\p{Ll}"), DOT = Pattern.compile("^[•▪◦‣●■–—]"), LIGA = Pattern.compile("^f[fil]+$");
    private static String text(List<Glyph> l) { var s = new StringBuilder(); for (var g : l) s.append(g.u); return s.toString(); }

    private static Map<Double, List<Glyph>> directions(List<Glyph> l, Predicate<Glyph> ok) {
        var o = new LinkedHashMap<Double, List<Glyph>>(); for (var g : l) if (ok.test(g)) o.computeIfAbsent(Math.toRadians(Math.rint(Math.atan2(g.st.mat[1], g.st.mat[0]) * 360 / Math.PI) / 2) + 0.0, q -> new ArrayList<>()).add(g);
        for (var e : o.entrySet()) { double c = Math.cos(e.getKey()), s = Math.sin(e.getKey()); for (var g : e.getValue()) { g.s = g.x * c + g.y * s; g.t = -g.x * s + g.y * c; } } return o;
    }
    private static List<List<Glyph>> rows(List<Glyph> gl) {
        gl = new ArrayList<>(gl); gl.sort((a, b) -> Double.compare(b.t, a.t)); var rows = new ArrayList<List<Glyph>>(); double t = 0; for (var g : gl) { if (rows.isEmpty() || t - g.t >= 0.12 * Math.max(4, g.st.size)) { rows.add(new ArrayList<>()); t = g.t; } rows.get(rows.size() - 1).add(g); }
        for (var r : rows) r.sort((a, b) -> a.s != b.s ? Double.compare(a.s, b.s) : a.k != b.k ? a.k - b.k : a.i - b.i); return rows;
    }

    /** The text of a page as one reads it, also when it is invisible (scans with recognised text). */
    public static List<TextRow> words(List<Glyph> glyphs) {
        var o = new ArrayList<TextRow>();
        for (var e : directions(glyphs, g -> !g.u.isEmpty() && !g.st.f.vertical && g.st.size > 0).entrySet())
            for (var l : rows(e.getValue())) {
                var r = new TextRow(); r.th = e.getKey(); var s = new StringBuilder(); Glyph p = null;
                for (var g : l) {
                    if (p != null && p.u.equals(g.u) && !blank(g.u) && g.s - p.s < 0.12 * g.st.size) { r.at.add(r.at.get(r.at.size() - 1)); r.g.add(g); continue; }
                    if (p != null) { double gap = g.s - (p.s + Math.max(p.body, p.adv)); if (gap > 1.5 * g.st.size) s.append("  "); else if (gap > 0.17 * g.st.size && !blank(g.u) && !blank(p.u)) s.append(' '); }
                    r.at.add(s.length()); r.g.add(g); s.append(g.u); p = g;
                }
                r.text = s.toString(); o.add(r);
            }
        return o;
    }

    private static void flush(Line cur, List<Line> segs) { if (cur == null) return; while (!cur.g.isEmpty() && blank(cur.g.get(cur.g.size() - 1).u)) cur.g.remove(cur.g.size() - 1); if (!cur.g.isEmpty()) segs.add(cur); }
    public static PageBlocks find(Doc doc, Dict page) {
        var read = PageText.read(doc, page); var area = doc.area(page); var res = new PageBlocks(); res.total = read.total(); res.view = new double[]{area.x(), area.y(), area.x() + area.w(), area.y() + area.h()}; for (var g : read.glyphs()) if (g.dead && !blank(g.u)) res.scan++;
        for (var e : directions(read.glyphs(), g -> !g.dead && (!g.u.isEmpty() || g.w != 0)).entrySet()) {
            double th = e.getKey(); var segs = new ArrayList<Line>();
            for (var row : rows(e.getValue())) {
                Line cur = null; double end = 0; int blanks = 0;
                for (var g : row) {
                    double z = g.st.size; boolean blank = blank(g.u); if (cur != null) { var p = cur.g.get(cur.g.size() - 1); if (!blank && p.u.equals(g.u) && g.s - p.s < 0.12 * z && g.s >= p.s) { cur.twin.add(g); continue; } } // the same letter drawn twice to look bold
                    double gap = g.s - end; if (cur != null && (gap > 1.05 * z || gap > 0.35 * z && !blank && cur.g.size() < 8 && BULLET.matcher(text(cur.g)).find() || gap < -0.9 * z || blank && ++blanks > 3 || Math.abs(z / cur.g.get(0).st.size - 1) > 0.6)) { flush(cur, segs); cur = null; }
                    if (!blank) blanks = 0; if (cur == null) { if (blank) continue; cur = new Line(); cur.t = g.t; } else if (gap > 0.17 * z && !blank && !blank(cur.g.get(cur.g.size() - 1).u)) { var v = new Glyph(); v.u = " "; v.v = true; v.s = end; v.t = g.t; v.body = gap; v.st = cur.g.get(cur.g.size() - 1).st; cur.g.add(v); }
                    cur.g.add(g); end = Math.max(g.s + g.body, g.s + g.adv);
                }
                flush(cur, segs);
            }
            for (var l : segs) {
                var many = new LinkedHashMap<String, Integer>(); int most = 0; for (var g : l.g) if (!g.v) many.merge(g.st.key(), 1, Integer::sum); for (var m : many.entrySet()) if (m.getValue() > most) { most = m.getValue(); l.main = m.getKey(); }
                var last = l.g.get(l.g.size() - 1); l.s0 = l.g.get(0).s; l.s1 = last.s + last.body; Style s = null; for (var g : l.g) if (!g.v && g.st.key().equals(l.main)) { s = g.st; break; } l.size = s.size; l.face = s.f.id; l.color = s.color; l.text = text(l.g); l.word = l.s1 - l.s0; for (var g : l.g) if (blank(g.u)) { l.word = g.s - l.s0; break; }
            }
            segs.sort((a, b) -> a.t != b.t ? Double.compare(b.t, a.t) : Double.compare(a.s0, b.s0)); var pars = new ArrayList<List<Line>>();
            for (var l : segs) {
                List<Line> best = null;
                for (int i = pars.size() - 1; i >= 0 && best == null; i--) {
                    var p = pars.get(i); var z = p.get(p.size() - 1); double d = z.t - l.t; if (d > 2.2 * l.size + 40) break;
                    if (Math.abs(z.size / l.size - 1) > 0.04 || !z.face.equals(l.face) || !z.color.equals(l.color) || d < 0.85 * l.size || d > 1.9 * l.size || z.text.length() < 30 || DOT.matcher(l.text).find()) continue; if (p.size() > 1 && Math.abs((p.get(p.size() - 2).t - z.t) / d - 1) > 0.07) continue;
                    double near = 0.4 * l.size; boolean lined = p.size() > 1 ? Math.abs(p.get(1).s0 - l.s0) < near : Math.abs(z.s0 - l.s0) < 3.5 * l.size, middle = Math.abs(z.mid() - l.mid()) < near; if (!lined && !middle) continue;
                    double right = z.s1; for (var x : segs) if (Math.abs(x.s0 - l.s0) < 3 * l.size && Math.abs(x.t - l.t) < 40 * l.size) right = Math.max(right, x.s1); if (z.s1 + 0.2 * l.size + l.word < right - 0.3 * l.size) continue;
                    boolean between = false; for (var x : segs) if (x != l && x != z && x.t < z.t - 0.2 * l.size && x.t > l.t + 0.2 * l.size && x.s0 < l.s1 && x.s1 > l.s0) { between = true; break; } if (!between) best = p;
                }
                if (best != null) best.add(l); else { best = new ArrayList<>(); best.add(l); pars.add(best); }
            }
            for (var p : pars) res.list.add(make(p, th, res.view, segs));
        }
        return res;
    }

    private static double min(List<Line> l, ToDoubleFunction<Line> f) { double v = Double.MAX_VALUE; for (var x : l) v = Math.min(v, f.applyAsDouble(x)); return v; }
    private static boolean same(List<Line> l, double z, ToDoubleFunction<Line> f) { double a = f.applyAsDouble(l.get(0)); for (var x : l) if (Math.abs(f.applyAsDouble(x) - a) >= 0.35 * z + 0.4) return false; return true; }
    private static Block make(List<Line> lines, double th, double[] view, List<Line> segs) {
        double c = Math.cos(th), q = Math.sin(th), z = lines.get(0).size; int n = lines.size(); var b = new Block(); b.lines = lines; b.th = th; b.size = z; var first = lines.get(0); var end = lines.get(n - 1); var rest = lines.subList(Math.min(1, n - 1), n);
        b.lead = n > 1 ? (first.t - end.t) / (n - 1) : z * 1.2; b.left = min(rest, l -> l.s0); b.right = -min(lines, l -> -l.s1); b.indent = first.s0 - b.left;
        double lo = Double.MAX_VALUE, hi = -lo; for (int i = 0; i < 4; i++) { double v = view[i % 2 * 2] * c + view[i / 2 * 2 + 1] * q; lo = Math.min(lo, v); hi = Math.max(hi, v); }
        if (n > 1) { boolean left = same(rest, z, l -> l.s0), full; if (n > 2) full = same(lines.subList(0, n - 1), z, l -> l.s1); else { int k = 0; for (var l : segs) if (Math.abs(l.s1 - first.s1) < 0.5) k++; full = k > 2; } b.align = !left && same(lines, z, Line::mid) ? "center" : !left && same(lines, z, l -> l.s1) ? "right" : full ? "justify" : "left"; }
        else { b.align = Math.abs(first.mid() - (lo + hi) / 2) < 1.5 && first.s0 - lo > 0.14 * (hi - lo) ? "center" : "left"; b.indent = 0; }
        if (b.align.equals("center") || b.align.equals("right")) { b.left = min(lines, l -> l.s0); b.indent = 0; }
        double pad = Math.min(36, Math.max(6, b.left - lo)), next = hi - pad; for (var x : segs) if (x.s0 >= b.right) for (var l : lines) if (x != l && Math.abs(x.t - l.t) < z * 0.8) { next = Math.min(next, x.s0 - 0.6 * z); break; } b.limit = n > 1 ? b.right : Math.max(b.right, next);
        if (n == 1 && b.align.equals("center")) { double m = first.mid(), h = Math.max(b.right - m, Math.min(m - lo, hi - m) - pad); b.left = m - h; b.limit = m + h; }
        var keys = new HashMap<String, Integer>(); var gaps = new ArrayList<Double>(); boolean op = false;
        for (int i = 0; i < n; i++) {
            b.starts.add(b.chars.size()); var g = lines.get(i).g; var last = g.get(g.size() - 1); var nx = i + 1 < n ? lines.get(i + 1) : null; boolean soft = nx != null && last.u.equals("-") && g.size() > 2 && LETTER.matcher(g.get(g.size() - 2).u).find() && SMALL.matcher(nx.g.get(0).u).find(); if (soft) g = g.subList(0, g.size() - 1);
            for (var x : lines.get(i).g) if (x.u.equals(" ")) gaps.add(x.body);
            for (var x : g) { var k = keys.get(x.st.key()); if (k == null) { keys.put(x.st.key(), k = b.styles.size()); b.styles.add(x.st); op |= x.st.f.op < 0; } x.sk = k; for (int j = 0; j < x.u.length(); j++) b.chars.add(new Ch(x.u.charAt(j), k)); }
            int sk = g.get(g.size() - 1).sk; if (soft) b.chars.add(new Ch('\u00ad', sk)); else if (nx != null) b.chars.add(new Ch(' ', sk));
        }
        var s = new StringBuilder(); for (var x : b.chars) s.append(x.c); b.text = s.toString(); for (int i = b.styles.size() - 1; i >= 0; i--) if (b.styles.get(i).key().equals(first.main)) b.main = i; b.locked = op;
        double top = first.t + 0.95 * z, low = end.t - 0.28 * z, s0 = min(lines, l -> l.s0), w = b.right - s0, sm = s0 + w / 2, tm = (top + low) / 2; b.box = new Rect4(sm * c - tm * q - view[0], view[3] - (sm * q + tm * c), w, top - low, -Math.toDegrees(th));
        Collections.sort(gaps); b.gap = gaps.isEmpty() ? 0.27 * z : gaps.get(gaps.size() / 2); return b;
    }

    // ---------------------------------------------------------------- writing
    private static final Map<String, String[]> STD = Map.of("sans", new String[]{"Helvetica", "Helvetica-Bold", "Helvetica-Oblique", "Helvetica-BoldOblique"}, "serif", new String[]{"Times-Roman", "Times-Bold", "Times-Italic", "Times-BoldItalic"}, "mono", new String[]{"Courier", "Courier-Bold", "Courier-Oblique", "Courier-BoldOblique"});
    private static final class Lt implements Cloneable { String u = "", hex = "", std; int n = 1, k = -1; double w, a, s, t; boolean gap, none; Style st; Lt(String u, Style st) { this.u = u; this.st = st; } Lt copy() { try { return (Lt) clone(); } catch (CloneNotSupportedException e) { throw new AssertionError(e); } } }
    private static String hexOf(int code, int len) { var o = new byte[len]; for (int i = len - 1; i >= 0; i--, code >>= 8) o[i] = (byte) code; return Bytes.hex(o); }
    private static Lt letter(Style st, String text, int i, Look o, String std) {
        var f = st.f;
        if (o.font == null && std == null) for (int n = 3; n > 0; n--) {
            if (i + n > text.length()) continue; var u = text.substring(i, i + n); var sc = f.seen.get(u); if (n > 1 && sc == null && !LIGA.matcher(u).find()) continue; int code; double w;
            if (sc != null) { code = sc.code(); w = sc.w(); } else { var m = f.unit == 0 ? null : f.map.get(u); if (m == null) continue; code = m; w = f.width(code); }
            if (w == 0) { if (!u.equals(" ")) continue; break; } var l = new Lt(u, st); l.n = n; l.w = w; l.hex = hexOf(code, f.wide ? 2 : 1); return l;
        }
        var c = std != null ? std : text.substring(i, i + Character.charCount(text.codePointAt(i))); var fam = o.font != null ? o.font : f.fam; boolean b = o.font != null ? o.bold : f.bold, it = o.font != null ? o.italic : f.italic; var l = new Lt(c, st); if (c.equals(" ")) { l.gap = true; return l; }
        l.n = c.length(); int sw = PdfFont.stdWidth(fam, b, it, c); if (sw > 0) { l.w = sw; l.std = STD.get(fam)[(b ? 1 : 0) + (it ? 2 : 0)]; } else l.none = true; return l;
    }
    private static List<Cut> cutsOf(List<Line> lines) {
        var by = new LinkedHashMap<Integer, List<Glyph>>(); for (var l : lines) for (var h : List.of(l.g, l.twin)) for (var g : h) if (!g.v) by.computeIfAbsent(g.k, q -> new ArrayList<>()).add(g); var o = new ArrayList<Cut>();
        for (var g : by.values()) { g.sort((a, b) -> a.i - b.i); Cut c = null; for (var x : g) if (c != null && c.to() == x.i) o.set(o.size() - 1, c = new Cut(c.k(), c.from(), x.i + 1, c.count(), c.skip() - x.skip)); else o.add(c = new Cut(x.k, x.i, x.i + 1, x.count, -x.skip)); } return o;
    }
    private static List<Piece> emit(List<Lt> l, Block b, Look o, double k, double dx, double dy) {
        double c = Math.cos(b.th), q = Math.sin(b.th), at = 0, ct = 0; var r = new ArrayList<Piece>(); Piece cur = null; String key = ""; boolean part = false, word = false; int run = -1; // readers round widths with decimals: every word starts again from its exact place
        for (var g : l) {
            if (g.gap) { word = true; continue; } var st = g.st; double size = st.size * k, x = g.s + dx, t = g.t + dy; Object font = g.std != null ? g.std : (Object) st.f.op; var color = o.color != null ? o.color : st.color; var mk = font + "|" + Math.round(size * 1000) + "|" + color + "|" + st.key();
            if (cur == null || !key.equals(mk) || Math.abs(ct - t) > 0.01 || part && (g.k < 0 ? word : g.k != run)) { part = false; cur = new Piece(); cur.m = new double[]{st.mat[0], st.mat[1], st.mat[2], st.mat[3], x * c - t * q, x * q + t * c}; cur.tr = st.tr; cur.lw = st.lw * k; cur.color = color; cur.op = st.al; cur.font = font; cur.size = size; r.add(cur); key = mk; ct = t; at = x; }
            double d = x - at; if (Math.abs(d) > 0.003 * size) { cur.items.add(-d / (size * st.hs) * 1000); at = x; } var v = g.std != null ? g.u : g.hex; int z = cur.items.size() - 1; if (z >= 0 && cur.items.get(z) instanceof String s) cur.items.set(z, s + v); else cur.items.add(v); at += g.w / 1000 * size * st.hs; word = g.u.equals(" "); run = g.k; part |= g.w != Math.floor(g.w);
        }
        return r;
    }

    private static final class Word { List<Lt> l; Lt sp; boolean nl; Word(List<Lt> l, Lt sp, boolean nl) { this.l = l; this.sp = sp; this.nl = nl; } }
    private static final class Row { List<Lt> l = new ArrayList<>(); double w; boolean hard; }
    private static double wide(Lt g, Block b, double k, String align) { return g.gap ? b.gap * k : g.w / 1000 * g.st.size * k * g.st.hs + (align.equals("justify") ? 0 : g.st.tc * k + (g.u.equals(" ") ? g.st.tw * k : 0)); }
    private static double base(Block b, double k, int i) { int n = b.lines.size(); return k != 1 ? b.lines.get(0).t - i * b.lead * k : i < n ? b.lines.get(i).t : b.lines.get(n - 1).t - (i - n + 1) * b.lead; }

    /** The paragraph with other words or another look; null when nothing changes. */
    public static Change rewrite(Block b, List<Run> list, Look look) {
        var o = look != null ? look : new Look(); var chars = new ArrayList<Ch>(); for (var r : list) for (int i = 0; i < r.text.length(); i++) { char c = r.text.charAt(i); if (c != '\r') chars.add(new Ch(c == '\u00a0' ? ' ' : c, r.s >= 0 && r.s < b.styles.size() ? r.s : b.main)); } while (!chars.isEmpty() && Character.isWhitespace(chars.get(chars.size() - 1).c)) chars.remove(chars.size() - 1);
        var sb = new StringBuilder(); for (var c : chars) sb.append(c.c); var text = sb.toString(); double k = o.size != null ? o.size / b.styles.get(b.main).size : 1; var align = o.align != null ? o.align : b.align; boolean restyle = Math.abs(k - 1) > 1e-3 || o.color != null || !align.equals(b.align) || o.font != null; int from = 0;
        if (!restyle) {
            int same = 0; while (same < text.length() && same < b.chars.size() && chars.get(same).equals(b.chars.get(same))) same++; if (same == text.length() && same == b.chars.size()) return null;
            while (from + 1 < b.lines.size()) { int w = b.starts.get(from + 1); while (w < b.text.length() && " \t\n\u00ad".indexOf(b.text.charAt(w)) < 0) w++; if (same < w + 1) break; from++; }
        }
        var res = new Change(); var words = new ArrayList<Word>(); var softs = new IdentityHashMap<List<Lt>, Lt>(); List<Lt> cw = null;
        for (int i = from < b.starts.size() ? b.starts.get(from) : 0; i < text.length(); ) {
            var st = b.styles.get(chars.get(i).s); char ch = text.charAt(i); if (ch == '\n') { words.add(new Word(null, null, true)); cw = null; i++; continue; } if (ch == '\u00ad') { if (cw != null) { var h = letter(st, "-", 0, o, null); if (!h.none) { h.a = wide(h, b, k, align); softs.put(cw, h); } } cw = null; i++; continue; }
            var g = letter(st, text, i, o, null);
            if (g.none) { var alt = switch (g.u) { case "\t" -> " "; case "′" -> "'"; case "‐", "‑", "−" -> "-"; default -> null; }; if (alt != null) { g = letter(st, alt, 0, o, null); g.n = 1; } else { res.none.add(g.u); i += g.n; continue; } }
            if (g.std != null && o.font == null) res.other.add(g.u); g.a = wide(g, b, k, align); i += g.n; if (g.u.equals(" ")) { words.add(new Word(null, g, false)); cw = null; } else { if (cw == null) words.add(new Word(cw = new ArrayList<>(), null, false)); cw.add(g); if (ch == '-' && cw.size() > 1) cw = null; }
        }
        for (var word : words) { // a word is never half in one font and half in another
            if (word.l == null) continue; int std = 0; for (var g : word.l) if (g.std != null) std++; if (std == 0 || std == word.l.size()) continue; var n = new ArrayList<Lt>(); boolean bad = false;
            for (var g : word.l) { if (g.std != null) { n.add(g); continue; } for (int i = 0; i < g.u.length(); i++) { var u = g.u.substring(i, i + 1); var h = letter(g.st, u, 0, o, u); bad |= h.none; h.a = wide(h, b, k, align); n.add(h); } } if (bad) continue; var sf = softs.remove(word.l); if (sf != null) softs.put(n, sf); word.l = n;
        }
        var lines = new ArrayList<Row>(); var line = new Row(); Lt soft = null; var sp = new ArrayList<Lt>(); boolean side = align.equals("center") || align.equals("right");
        for (var word : words) {
            if (word.nl) { line.hard = true; lines.add(line); line = new Row(); sp.clear(); soft = null; continue; } if (word.sp != null) { sp.add(word.sp); continue; } double gap = 0, w = 0; for (var y : sp) gap += y.a; for (var g : word.l) w += g.a;
            if (!line.l.isEmpty() && line.w + gap + w > (b.limit - b.left - (from + lines.size() == 0 && !side ? b.indent : 0)) * 1.002 + 0.05) { if (sp.isEmpty() && soft != null) { line.l.add(soft.copy()); line.w += soft.a; } lines.add(line); line = new Row(); } else if (!line.l.isEmpty() || !sp.isEmpty() && lines.isEmpty() && from == 0) { line.l.addAll(sp); line.w += gap; }
            line.l.addAll(word.l); line.w += w; soft = softs.get(word.l); sp.clear();
        }
        line.hard = true; lines.add(line); while (!lines.isEmpty() && lines.get(lines.size() - 1).l.isEmpty()) lines.remove(lines.size() - 1); var done = new ArrayList<Lt>();
        for (int j = 0; j < lines.size(); j++) {
            var r = lines.get(j); int i = from + j; double full = b.limit - b.left, ind = i == 0 && !side ? b.indent : 0, s = align.equals("center") ? b.left + (full - r.w) / 2 : align.equals("right") ? b.limit - r.w : b.left + ind, extra = 0; if (align.equals("justify") && !r.hard) { int n = 0; for (var g : r.l) if (g.u.equals(" ")) n++; double d = n > 0 ? (full - ind - r.w) / n : 0; if (n > 0 && d < 1.5 * b.size * k && d > -0.1 * b.size) extra = d; }
            for (var g : r.l) { var x = g.copy(); x.s = s; x.t = base(b, k, i); done.add(x); s += g.a + (g.u.equals(" ") ? extra : 0); }
        }
        res.cuts = cutsOf(b.lines.subList(from, b.lines.size())); res.puts = emit(done, b, o, k, 0, 0); res.more = from + lines.size() - b.lines.size(); return res;
    }
    public static Change shift(Block b, double dx, double dy) {
        double c = Math.cos(b.th), q = Math.sin(b.th); var l = new ArrayList<Lt>(); for (var r : b.lines) for (var g : r.g) { var x = new Lt(g.u, g.st); x.k = g.v ? -1 : g.k; x.s = g.s; x.t = g.t; x.w = g.w; x.gap = g.v; if (!g.v) x.hex = hexOf(g.code, g.len); l.add(x); } var o = gone(b); o.puts = emit(l, b, new Look(), 1, dx * c + dy * q, -dx * q + dy * c); return o;
    }
    public static Change gone(Block b) { var c = new Change(); c.cuts = cutsOf(b.lines); return c; }
    public static TextEdit edit(PageBlocks p, List<Change> l) { var e = new TextEdit(); e.total = p.total; for (var c : l) { e.cuts.addAll(c.cuts); e.puts.addAll(c.puts); } return e; }

    /** Find and replace inside a paragraph: how many and the new pieces, or null. */
    public static Swapped swap(Block b, String word, String by, boolean whole, boolean exact) {
        var esc = new StringBuilder(); for (var part : word.trim().split("\\s+")) { if (esc.length() > 0) esc.append("\\s+"); esc.append(Pattern.quote(part)); } if (Core.blank(word)) return null;
        var re = Pattern.compile(whole ? "(?<![\\p{L}\\p{N}_])" + esc + "(?![\\p{L}\\p{N}_])" : esc.toString(), exact ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        var flat = new StringBuilder(); var at = new ArrayList<Integer>(); for (int i = 0; i < b.chars.size(); i++) if (b.chars.get(i).c != '\u00ad') { flat.append(b.chars.get(i).c); at.add(i); } var o = new ArrayList<Run>(); int from = 0, n = 0; var m = re.matcher(flat);
        while (m.find()) { if (m.end() == m.start()) continue; int a = at.get(m.start()), z = at.get(m.end() - 1) + 1; for (int i = from; i < a; i++) o.add(new Run(b.chars.get(i).s, String.valueOf(b.chars.get(i).c))); o.add(new Run(b.chars.get(a).s, by)); from = z; n++; } if (n == 0) return null; for (int i = from; i < b.chars.size(); i++) o.add(new Run(b.chars.get(i).s, String.valueOf(b.chars.get(i).c))); return new Swapped(n, o);
    }
}
