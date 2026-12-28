package com.vaultsemplice.pdfstudio.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** The letters of a page: reading them, taking them away, writing new ones. */
public final class PageText {
    private PageText() { }

    /** The look shared by letters that are written together. */
    public static final class Style {
        public PdfFont f; public int op, tr; public double size, hs = 1, al = 1, lw = 1, tc, tw; public double[] mat = {1, 0, 0, 1}; public String color = "#000000"; private String key;
        public String key() { if (key == null) { var s = new StringBuilder().append(f.id).append(',').append(Math.round(size * 100)).append(',').append(color).append(',').append(tr).append(',').append(al); for (double m : mat) s.append(',').append(Math.round(m * 1000)); key = s.toString(); } return key; }
    }
    /** A letter with its place on the page. */
    public static final class Glyph { public int k, i, count, code, len, sk; public String u = ""; public double w, skip, x, y, adv, body, s, t; public Style st; public boolean dead, v; }
    /** Letters to write. font: the number of an instruction that uses it, or the name of a standard font. items: Double or String. */
    public static final class Piece { public double[] m = {}; public int tr; public double lw, op = 1, size; public String color = "#000000"; public Object font = ""; public List<Object> items = new ArrayList<>(); }
    public record Cut(int k, int from, int to, int count, double skip) { }
    /** A change to the text of a page. */
    public static final class TextEdit { public String id = Core.uid(); public int total; public List<Cut> cuts = new ArrayList<>(); public List<Piece> puts = new ArrayList<>(); }
    public record Letters(List<Glyph> glyphs, int total) { }

    static double[] mul(double[] m, double[] n) { return new double[]{m[0] * n[0] + m[1] * n[2], m[0] * n[1] + m[1] * n[3], m[2] * n[0] + m[3] * n[2], m[2] * n[1] + m[3] * n[3], m[4] * n[0] + m[5] * n[2] + n[4], m[4] * n[1] + m[5] * n[3] + n[5]}; }
    /** The bytes of a picture written inside the page are not instructions. */
    private static void skipPicture(Lexer lx) {
        var s = lx.b; for (;;) { var x = lx.read(); if (x == Lexer.END || Lexer.is(x, "ID")) break; } int i = lx.i + 1;
        for (; i + 2 < s.length; i++) if (Lexer.white(s[i]) && s[i + 1] == 'E' && s[i + 2] == 'I' && (i + 3 >= s.length || Lexer.white(s[i + 3]))) { boolean text = true; for (int q = i + 3; q < Math.min(s.length, i + 13); q++) if (s[q] < 0 || s[q] > 126 || s[q] < 32 && !Lexer.white(s[q])) text = false; if (text) break; }
        lx.i = Math.min(s.length, i + 3);
    }
    /** How many saved states a page leaves open, and how many it closes without having opened them. */
    public static int[] balance(byte[] s) {
        var lx = new Lexer(s); int open = 0, under = 0; try { for (;;) { var t = lx.read(); if (t == Lexer.END) break; if (!(t instanceof Lexer.Word w)) continue; if (w.v().equals("q")) open++; else if (w.v().equals("Q")) { if (open > 0) open--; else under++; } else if (w.v().equals("BI")) skipPicture(lx); } } catch (PdfFail e) { /* what was read is enough */ } return new int[]{open, under};
    }
    private static final class State implements Cloneable {
        double[] ctm = {1, 0, 0, 1, 0, 0}; double tc, tw, th = 1, lead, rise, fs, al = 1, lw = 1; int tr; Object font, cs; String color = "#000000";
        State copy() { try { return (State) clone(); } catch (CloneNotSupportedException e) { throw new AssertionError(e); } }
    }
    private record Show(int k, String op, List<Object> args, Object font) { }
    private interface OnShow { String of(Show s); }
    private static final class Marked { int a, z; List<Object> args; boolean done; }
    private record Run(byte[] text, boolean changed, Dict res, int open, int under) { }
    private record Swap(int z, byte[] t) { }

    private static String hex(double r, double g, double b) { return "#" + two(r) + two(g) + two(b); }
    private static String two(double x) { int v = (int) Math.round(Math.min(1, Math.max(0, x)) * 255); return "" + Character.forDigit(v >> 4, 16) + Character.forDigit(v & 15, 16); }
    private static String cmyk(double c, double m, double y, double k) { return hex((1 - c) * (1 - k), (1 - m) * (1 - k), (1 - y) * (1 - k)); }

    /** Goes through a page as it is drawn. on: may return what replaces an instruction that shows text. glyphs: gets every letter. */
    private static final class Walk {
        final Doc doc; final OnShow on; final List<Glyph> glyphs; int count; final Map<Object, PdfFont> fonts = new HashMap<>();
        Walk(Doc doc, OnShow on, List<Glyph> glyphs) { this.doc = doc; this.on = on; this.glyphs = glyphs; }
        PdfFont font(Object raw) { var d = doc.d(raw); if (d == null) return null; Object key = raw instanceof Ref ? raw : d; var f = fonts.get(key); if (f == null) fonts.put(key, f = PdfFont.read(doc, d, "f" + fonts.size())); return f; }
        String colour(Object cs, List<Object> a) {
            var n = new ArrayList<Double>(); for (var x : a) if (x instanceof Number q) n.add(q.doubleValue()); var v = doc.of(cs); var kind = v instanceof Name x ? x.v() : v instanceof Arr l && !l.isEmpty() && doc.of(l.get(0)) instanceof Name x ? x.v() : "";
            if (kind.equals("Pattern") || kind.equals("Indexed") || n.isEmpty()) return "#000000"; if (kind.equals("Separation") || kind.equals("DeviceN")) { double t = 0; for (double x : n) t = Math.max(t, x); return hex(1 - t, 1 - t, 1 - t); } if (kind.equals("Lab")) { double t = n.get(0) / 100; return hex(t, t, t); }
            return n.size() >= 4 ? cmyk(n.get(0), n.get(1), n.get(2), n.get(3)) : n.size() == 3 ? hex(n.get(0), n.get(1), n.get(2)) : hex(n.get(0), n.get(0), n.get(0));
        }
        private double n(List<Object> args, int i) { return i < args.size() && i >= 0 ? doc.val(args.get(i)) : 0; }
        Run go(byte[] s, Dict res, State st, int deep) {
            var lx = new Lexer(s); var args = new ArrayList<Object>(); var stack = new ArrayDeque<State>(); var marks = new ArrayList<Marked>(); var swaps = new TreeMap<Integer, Swap>(); var own = res; int under = 0, from = -1; double[] tm = {1, 0, 0, 1, 0, 0}, tl = tm;
            for (;;) {
                lx.skip(); int a = lx.i; Object t; try { t = lx.read(); } catch (PdfFail e) { break; } if (t == Lexer.END) break;
                if (!(t instanceof Lexer.Word w)) { if (args.isEmpty()) from = a; args.add(t); if (args.size() > 60000) args.clear(); continue; }
                if (args.isEmpty()) from = a; String nm = null; for (var x : args) if (x instanceof Name q) { nm = q.v(); break; }
                switch (w.v()) {
                    case "q": stack.push(st.copy()); break;
                    case "Q": if (!stack.isEmpty()) st = stack.pop(); else under++; break;
                    case "cm": if (args.size() >= 6) st.ctm = mul(new double[]{n(args, 0), n(args, 1), n(args, 2), n(args, 3), n(args, 4), n(args, 5)}, st.ctm); break;
                    case "BT": tm = tl = new double[]{1, 0, 0, 1, 0, 0}; break;
                    case "Tm": tm = tl = new double[]{n(args, 0), n(args, 1), n(args, 2), n(args, 3), n(args, 4), n(args, 5)}; break;
                    case "Td": tm = tl = mul(new double[]{1, 0, 0, 1, n(args, 0), n(args, 1)}, tl); break;
                    case "TD": st.lead = -n(args, 1); tm = tl = mul(new double[]{1, 0, 0, 1, n(args, 0), n(args, 1)}, tl); break;
                    case "T*": tm = tl = mul(new double[]{1, 0, 0, 1, 0, -st.lead}, tl); break;
                    case "TL": st.lead = n(args, 0); break; case "Tc": st.tc = n(args, 0); break; case "Tw": st.tw = n(args, 0); break; case "Tz": st.th = n(args, 0) / 100; break; case "Ts": st.rise = n(args, 0); break; case "Tr": st.tr = (int) n(args, 0); break; case "w": st.lw = n(args, 0); break;
                    case "Tf": { var fd = doc.sub(res, "Font"); st.font = nm == null || fd == null ? null : fd.get(nm); st.fs = n(args, args.size() - 1); break; }
                    case "gs": { var g = nm == null ? null : doc.sub(doc.sub(res, "ExtGState"), nm); if (g == null) break; if (g.has("ca")) st.al = doc.val(g.get("ca"), 1); if (g.has("LW")) st.lw = doc.val(g.get("LW"), 1); var gf = doc.arr(g, "Font"); if (gf != null && gf.size() > 1) { st.font = gf.get(0); st.fs = doc.val(gf.get(1)); } break; }
                    case "g": st.cs = null; st.color = hex(n(args, 0), n(args, 0), n(args, 0)); break; case "rg": st.cs = null; st.color = hex(n(args, 0), n(args, 1), n(args, 2)); break; case "k": st.cs = null; st.color = cmyk(n(args, 0), n(args, 1), n(args, 2), n(args, 3)); break;
                    case "cs": { var c = nm == null ? null : doc.sub(res, "ColorSpace"); st.cs = nm == null ? null : c != null && c.get(nm) != null ? c.get(nm) : new Name(nm); st.color = "#000000"; break; }
                    case "sc": case "scn": st.color = colour(st.cs, args); break;
                    case "BDC": case "BMC": { var m = new Marked(); m.a = from; m.z = lx.i; m.args = new ArrayList<>(args); marks.add(m); break; }
                    case "EMC": if (!marks.isEmpty()) marks.remove(marks.size() - 1); break;
                    case "BI": skipPicture(lx); break;
                    case "Tj": case "TJ": case "'": case "\"": {
                        if (w.v().equals("\"")) { st.tw = n(args, 0); st.tc = n(args, 1); } if (w.v().equals("'") || w.v().equals("\"")) tm = tl = mul(new double[]{1, 0, 0, 1, 0, -st.lead}, tl); int k = count++;
                        if (glyphs != null) tm = letters(glyphs, st, tm, args, w.v(), k, font(st.font));
                        var r = on == null ? null : on.of(new Show(k, w.v(), args, st.font)); if (r == null) break; swaps.put(from, new Swap(lx.i, Bytes.latin(r)));
                        for (var m : marks) { // the spoken description would still tell the old words
                            if (m.done) continue; m.done = true; if (m.args.size() < 2) continue;
                            if (m.args.get(1) instanceof Dict pd && told(pd)) { var c = new Dict(pd); quiet(c); var o = new Bytes.Out(); Put.value(o, m.args.get(0)); o.write(32); Put.value(o, c); o.put(" BDC"); swaps.put(m.a, new Swap(m.z, o.toByteArray())); }
                            else if (m.args.get(1) instanceof Name pn) { var po = doc.sub(doc.sub(res, "Properties"), pn.v()); if (po != null) quiet(po); }
                        }
                        break;
                    }
                    case "Do": {
                        if (deep >= 12 || nm == null || !(doc.get(doc.sub(res, "XObject"), nm) instanceof PdfStream x) || !doc.nm(x.d, "Subtype").equals("Form")) break;
                        var mine = doc.sub(x.d, "Resources"); var inner = st.copy(); var mx = doc.nums(x.d.get("Matrix"), 6); if (mx != null) inner.ctm = mul(mx, inner.ctm); var data = doc.data(x); var r = go(data == null ? new byte[0] : data, mine != null ? mine : res, inner, deep + 1); if (!r.changed) break;
                        var nd = new Dict(x.d); for (var q : new String[]{"Metadata", "PieceInfo", "LastModified", "StructParent", "StructParents"}) nd.remove(q); nd.put("Resources", r.res); var name = "VPx" + Core.uid(); var rf = doc.add(Doc.pack(nd, r.text)); // a copy, because the same object may be used elsewhere
                        if (own == res) own = new Dict(res); var xo = doc.sub(own, "XObject"); own.put("XObject", (xo == null ? new Dict() : new Dict(xo)).with(name, rf)); swaps.put(from, new Swap(lx.i, Bytes.latin("/" + name + " Do"))); break;
                    }
                    default:
                }
                args.clear();
            }
            if (swaps.isEmpty()) return new Run(s, false, own, stack.size(), under);
            var o = new Bytes.Out(s.length + 256); int at = 0; for (var e : swaps.entrySet()) { if (e.getKey() < at) continue; o.write(s, at, e.getKey() - at); o.write(32); o.put(e.getValue().t); o.write(32); at = e.getValue().z; } o.write(s, at, s.length - at); return new Run(o.toByteArray(), true, own, stack.size(), under);
        }
    }
    private static boolean told(Dict d) { return d.has("ActualText") || d.has("Alt") || d.has("E"); }
    private static void quiet(Dict d) { d.remove("ActualText"); d.remove("Alt"); d.remove("E"); }
    private static Dict resources(Doc doc, Dict page) { var r = doc.sub(page, "Resources"); return r == null ? new Dict() : r; }
    private static Arr parts(List<Object> args, String op) {
        if (op.equals("TJ")) { for (var x : args) if (x instanceof Arr a) return a; return new Arr(); } for (int i = args.size() - 1; i >= 0; i--) if (args.get(i) instanceof Str s) return Arr.of(s); return new Arr();
    }

    private static double[] letters(List<Glyph> o, State st, double[] tm, List<Object> args, String op, int k, PdfFont f) {
        if (f == null) return tm; if (f.op < 0) f.op = k;
        double[] m = mul(tm, st.ctm), trm = mul(new double[]{st.fs * st.th, 0, 0, st.fs, 0, st.rise}, m); double size = Math.sqrt(trm[2] * trm[2] + trm[3] * trm[3]), unit = Math.sqrt(trm[0] * trm[0] + trm[1] * trm[1]), along = Math.sqrt(m[0] * m[0] + m[1] * m[1]), x = 0, z = size == 0 ? 1 : size; if (unit == 0) unit = 1; int n = 0, first = o.size();
        var y = new Style(); y.f = f; y.op = k; y.size = size; y.mat = new double[]{trm[0] / z, trm[1] / z, trm[2] / z, trm[3] / z}; y.hs = unit / z; y.color = st.color; y.al = st.al; y.tr = st.tr == 2 ? 2 : 0; y.lw = st.lw * Math.sqrt(st.ctm[2] * st.ctm[2] + st.ctm[3] * st.ctm[3]); y.tc = st.tc * st.th * along; y.tw = st.tw * st.th * along; double sign = st.fs * st.th < 0 ? -1 : 1;
        for (var e : parts(args, op)) {
            if (e instanceof Number q) { x -= q.doubleValue() / 1000 * st.fs * st.th; continue; } if (!(e instanceof Str s)) continue; var codes = f.codes(s.b);
            for (int c = 0; c < codes.length; c += 2) {
                int code = codes[c], len = codes[c + 1]; double w = f.width(code), gap = st.tc + (len == 1 && code == 32 ? st.tw : 0), adv = (w / 1000 * st.fs + gap) * st.th; var g = new Glyph(); g.u = f.letter(code); if (!g.u.isEmpty() && !f.seen.containsKey(g.u)) f.seen.put(g.u, new PdfFont.Seen(code, w));
                g.k = k; g.i = n++; g.code = code; g.len = len; g.w = w; g.skip = w + (st.fs != 0 ? gap / st.fs * 1000 : 0); g.x = m[0] * x + m[2] * st.rise + m[4]; g.y = m[1] * x + m[3] * st.rise + m[5]; g.adv = adv * along * sign; g.body = w / 1000 * unit; g.st = y; g.dead = st.tr == 3 || st.tr == 7 || f.type3 || f.vertical || size == 0; o.add(g); x += adv;
            }
        }
        for (int i = first; i < o.size(); i++) o.get(i).count = n; return mul(new double[]{1, 0, 0, 1, x, 0}, tm);
    }
    public static Letters read(Doc doc, Dict page) { var l = new ArrayList<Glyph>(); var w = new Walk(doc, null, l); w.go(doc.content(page), resources(doc, page), new State(), 0); return new Letters(l, w.count); }

    /** The letters go away, the space they took stays: what follows on the same line does not move. */
    private static String without(Show o, List<Cut> cuts, PdfFont f, Doc doc) {
        var body = new ArrayList<String>(); int n = 0;
        for (var x : parts(o.args, o.op)) {
            if (x instanceof Number q) { body.add(Put.num(q.doubleValue())); continue; } if (!(x instanceof Str s)) continue; var keep = new Bytes.Out(32); int at = 0; var codes = f.codes(s.b);
            for (int i = 1; i < codes.length; i += 2) {
                int len = codes[i]; Cut c = null; for (var q : cuts) if (n >= q.from && n < q.to) { c = q; break; }
                if (c == null) keep.write(s.b, at, len); else { if (keep.size() > 0) { body.add("<" + Bytes.hex(keep.toByteArray()) + ">"); keep.reset(); } if (n == c.from) body.add(Put.num(c.skip)); } n++; at += len;
            }
            if (keep.size() > 0) body.add("<" + Bytes.hex(keep.toByteArray()) + ">");
        }
        if (n != cuts.get(0).count) throw new PdfFail("edit");
        return (o.op.equals("'") ? "T* " : o.op.equals("\"") ? Put.num(doc.val(o.args.get(0))) + " Tw " + Put.num(doc.val(o.args.get(1))) + " Tc T* " : "") + "[" + String.join(" ", body) + "] TJ";
    }
    public static Dict stdFont(String name) { var d = new Dict().with("Type", new Name("Font")).with("Subtype", new Name("Type1")).with("BaseFont", new Name(name)); return name.equals("Symbol") || name.equals("ZapfDingbats") ? d : d.with("Encoding", new Name("WinAnsiEncoding")); }

    private static String in(Map<Object, String> names, Dict d, Object key, Object v, String pre) { var n = names.get(key); if (n == null) { names.put(key, n = pre + Core.uid()); d.put(n, v); } return n; }
    public static void apply(Doc doc, Dict page, List<TextEdit> edits) {
        if (edits.isEmpty()) return; var std = new HashMap<String, Ref>();
        for (var e : edits) {
            var cuts = new HashMap<Integer, List<Cut>>(); for (var c : e.cuts) cuts.computeIfAbsent(c.k, q -> new ArrayList<>()).add(c); var need = new HashSet<Object>(); for (var p : e.puts) if (p.font instanceof Integer) need.add(p.font); var fonts = new HashMap<Object, Object>(); var read = new HashMap<Object, PdfFont>();
            var walk = new Walk(doc, o -> {
                if (need.contains(o.k) && o.font != null) fonts.put(o.k, o.font); var c = cuts.get(o.k); if (c == null) return null; var fd = doc.d(o.font); if (fd == null) throw new PdfFail("edit"); var f = read.get(o.font); if (f == null) read.put(o.font, f = PdfFont.read(doc, fd, "")); return without(o, c, f, doc);
            }, null);
            var r = walk.go(doc.content(page), resources(doc, page), new State(), 0); if (walk.count != e.total) throw new PdfFail("edit");
            var res = new Dict(r.res); Dict fo0 = doc.sub(res, "Font"), gs0 = doc.sub(res, "ExtGState"), fo = fo0 == null ? new Dict() : new Dict(fo0), gs = gs0 == null ? new Dict() : new Dict(gs0); var names = new HashMap<Object, String>(); var tail = new StringBuilder();
            for (var p : e.puts) {
                Object f; boolean ours = p.font instanceof String; if (!ours) { f = fonts.get(p.font); if (f == null) throw new PdfFail("edit"); } else { var n = (String) p.font; if (!std.containsKey(n)) std.put(n, doc.add(stdFont(n))); f = std.get(n); }
                var rgb = Engine.rgb(p.color); tail.append("q "); if (p.op < 1) tail.append('/').append(in(names, gs, "op" + Put.num(p.op), new Dict().with("Type", new Name("ExtGState")).with("ca", p.op).with("CA", p.op), "VPg")).append(" gs ");
                tail.append("BT ").append(rgb).append(" rg "); if (p.tr == 2) tail.append(rgb).append(" RG ").append(Put.num(p.lw > 0 ? p.lw : 0.3)).append(" w 2 Tr "); else tail.append("0 Tr "); tail.append('/').append(in(names, fo, f, f, "VPf")).append(' ').append(Put.num(p.size)).append(" Tf "); for (double m : p.m) tail.append(Put.num(m)).append(' '); tail.append("Tm [");
                for (var x : p.items) tail.append(x instanceof String s ? "<" + (ours ? Bytes.hex(PdfFont.winAnsi(s)) : s) + ">" : Put.num((Double) x)).append(' '); tail.append("] TJ ET Q\n");
            }
            res.put("Font", fo); res.put("ExtGState", gs); page.put("Resources", res);
            page.put("Contents", doc.add(Doc.pack(new Dict(), Bytes.join(Bytes.latin(Bytes.times("q ", r.under + 1) + "\n"), r.text, Bytes.latin("\n" + Bytes.times("Q ", r.open + 1) + "\n" + tail)))));
        }
        doc.every((d, own) -> { if (d.get("Type") instanceof Name t && t.v().equals("StructElem")) quiet(d); });
    }
}
