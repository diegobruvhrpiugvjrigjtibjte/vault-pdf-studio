package com.vaultsemplice.pdfstudio.core;

import static com.vaultsemplice.pdfstudio.core.Lexer.is;
import static com.vaultsemplice.pdfstudio.core.Lexer.white;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/** A PDF in memory. Reading repairs what can be repaired; writing keeps only what the pages really use. */
public final class Doc {
    public final Map<Integer, Object> objs = new LinkedHashMap<>();
    public Dict trailer = new Dict();
    /** The file asked for a password. */
    public boolean locked;
    /** Earlier versions of the document still inside the file. */
    public int old;
    private int next = 1;

    // ---------------------------------------------------------------- values
    public Object of(Object v) { for (int i = 0; v instanceof Ref r && i < 40; i++) v = objs.get(r.n()); return v instanceof Ref ? null : v; }
    public Object get(Dict d, String k) { return d == null ? null : of(d.get(k)); }
    public Dict d(Object v) { v = of(v); return v instanceof Dict d ? d : v instanceof PdfStream s ? s.d : null; }
    public Dict sub(Dict d, String k) { return d == null ? null : d(d.get(k)); }
    public Arr arr(Dict d, String k) { return get(d, k) instanceof Arr a ? a : null; }
    public String nm(Dict d, String k) { return get(d, k) instanceof Name n ? n.v() : ""; }
    public String text(Dict d, String k) { return say(get(d, k)); }
    public static String say(Object v) { return v instanceof Str s ? s.text() : v instanceof Name n ? n.v() : ""; }
    public long num(Dict d, String k, long def) { return get(d, k) instanceof Number n ? n.longValue() : def; }
    public double val(Object v, double def) { return of(v) instanceof Number n ? n.doubleValue() : def; }
    public double val(Object v) { return val(v, 0); }
    public double[] nums(Object v, int n) { if (!(of(v) instanceof Arr a) || a.size() < n) return null; var o = new double[n]; for (int i = 0; i < n; i++) o[i] = val(a.get(i)); return o; }
    public Ref add(Object v) { while (objs.containsKey(next)) next++; objs.put(next, v); return new Ref(next++, 0); }
    public Dict root() { var d = d(trailer.get("Root")); if (d == null) throw new PdfFail("damaged"); return d; }

    /** Every dictionary of the file, also those written inside another one. The second value is the object, when it is not inside another. */
    public void every(BiConsumer<Dict, Object> f) { for (var o : objs.values().toArray()) walk(f, o, o, 0); }
    private static void walk(BiConsumer<Dict, Object> f, Object o, Object own, int deep) {
        if (deep > 40) return; var d = o instanceof Dict x ? x : o instanceof PdfStream s ? s.d : null; Object[] in;
        if (d != null) { f.accept(d, own); in = d.values().toArray(); } else if (o instanceof Arr a) in = a.toArray(); else return;
        for (var v : in) if (v instanceof Dict || v instanceof Arr) walk(f, v, null, deep + 1);
    }

    // ---------------------------------------------------------------- streams
    /** The content without its compression, or null when it is a picture format (JPEG, fax…). */
    public byte[] data(PdfStream s) {
        var f = get(s.d, "Filter"); if (f == null) f = get(s.d, "F"); var p = get(s.d, "DecodeParms"); if (p == null) p = get(s.d, "DP"); var fl = new ArrayList<String>();
        if (f instanceof Arr a) for (var x : a) fl.add(of(x) instanceof Name n ? n.v() : ""); else if (f instanceof Name n) fl.add(n.v());
        if (fl.isEmpty()) return s.raw(); byte[] b = null;
        for (int i = 0; i < fl.size(); i++) {
            var d = p instanceof Arr q ? (i < q.size() ? d(q.get(i)) : null) : i == 0 ? d(p) : null; var k = fl.get(i); boolean table = false; if (k.equals("Crypt")) continue;
            switch (k) {
                case "FlateDecode": case "Fl": b = b == null ? Filters.inflate(s.b, s.at, s.len) : Filters.inflate(b); table = true; break;
                case "LZWDecode": case "LZW": b = Filters.lzw(b == null ? s.raw() : b, (int) num(d, "EarlyChange", 1)); table = true; break;
                case "ASCII85Decode": case "A85": b = Filters.a85(b == null ? s.raw() : b); break;
                case "ASCIIHexDecode": case "AHx": b = Filters.ahex(b == null ? s.raw() : b); break;
                case "RunLengthDecode": case "RL": b = Filters.runLength(b == null ? s.raw() : b); break;
                default: return null;
            }
            if (table) b = Filters.unpredict(b, (int) num(d, "Predictor", 1), (int) num(d, "Colors", 1), (int) num(d, "BitsPerComponent", 8), (int) num(d, "Columns", 1));
        }
        return b == null ? s.raw() : b;
    }
    public static PdfStream pack(Dict d, byte[] data) { d.remove("DecodeParms"); d.put("Filter", new Name("FlateDecode")); return new PdfStream(d, Filters.deflate(data)); }
    public static PdfStream pack(Dict d, String text) { return pack(d, Bytes.latin(text)); }

    // ---------------------------------------------------------------- reading
    private record Where(int kind, long at, int gen) { }
    private record Packed(byte[] data, Map<Integer, Integer> at) { }
    private byte[] b = {};
    private final Map<Integer, Where> where = new LinkedHashMap<>();
    private final Map<Integer, Packed> packs = new HashMap<>();
    private final Set<Long> seenX = new HashSet<>();
    private final Set<Integer> open = new HashSet<>();
    private Crypt crypt;
    private int lockObj;
    private List<Integer> pending;

    public static Doc load(byte[] bytes) { return load(bytes, ""); }
    public static Doc load(byte[] bytes, String password) {
        int start = find(bytes, "%PDF-", 0, Math.min(bytes.length, 4096)); if (start < 0) throw new PdfFail("damaged");
        if (start > 0) bytes = java.util.Arrays.copyOfRange(bytes, start, bytes.length); // something was written before the document
        int marks = 0; for (int i = 0; (i = find(bytes, "startxref", i, bytes.length)) >= 0; i += 9) marks++;
        boolean lin = find(bytes, "/Linearized", 0, Math.min(2048, bytes.length)) >= 0; var d = new Doc();
        try { d.readAll(bytes, password, false); if (d.pages().isEmpty()) throw new PdfFail("damaged"); }
        catch (RuntimeException e) { if (e instanceof PdfFail p && (p.code.equals("password") || p.code.equals("memory"))) throw e; d = new Doc(); try { d.readAll(bytes, password, true); } catch (PdfFail p) { throw p; } catch (RuntimeException p) { throw new PdfFail("damaged"); } if (d.pages().isEmpty()) throw new PdfFail("damaged"); }
        d.old = Math.max(0, marks - 1 - (lin ? 1 : 0)); d.b = new byte[0]; d.packs.clear(); return d;
    }
    static int find(byte[] b, String w, int from, int to) {
        int n = w.length(), z = Math.min(b.length, to) - n; byte f = (byte) w.charAt(0);
        for (int i = Math.max(0, from); i <= z; i++) { if (b[i] != f) continue; int k = 1; while (k < n && b[i + k] == w.charAt(k)) k++; if (k == n) return i; } return -1;
    }

    private void readAll(byte[] bytes, String password, boolean repair) {
        b = bytes; if (repair) scan(); else { int s = -1; for (int i = b.length - 9; i >= 0 && s < 0; i--) if (b[i] == 's' && find(b, "startxref", i, i + 9) == i) s = i; if (s < 0 || !(new Lexer(b, s + 9).read() instanceof Long at)) throw new PdfFail("damaged"); table(at); }
        if (!(trailer.get("Root") instanceof Ref)) throw new PdfFail("damaged");
        var enc = trailer.get("Encrypt");
        if (enc != null) {
            if (enc instanceof Ref r) { lockObj = r.n(); fetch(r.n()); } var e = d(enc);
            if (e != null) { locked = true; for (var x : e.values().toArray()) if (x instanceof Ref r) fetch(r.n()); var id = arr(trailer, "ID"); crypt = Crypt.open(this, e, id != null && !id.isEmpty() && of(id.get(0)) instanceof Str i0 ? i0.b : new byte[0], password); }
        }
        for (var n : where.keySet().toArray(new Integer[0])) if (where.get(n).kind == 1) fetch(n);
        for (var n : where.keySet().toArray(new Integer[0])) if (where.get(n).kind == 2) fetch(n);
        trailer.remove("Encrypt"); if (lockObj > 0) objs.remove(lockObj);
        for (var k : new String[]{"Prev", "XRefStm", "W", "Index", "Filter", "DecodeParms", "Length", "Type", "Size"}) trailer.remove(k);
        objs.values().removeIf(o -> o instanceof PdfStream s && s.d.get("Type") instanceof Name t && (t.v().equals("ObjStm") || t.v().equals("XRef")));
        next = 1; for (int n : objs.keySet()) next = Math.max(next, n + 1);
    }

    private void table(long at) {
        if (at < 0 || at >= b.length || !seenX.add(at)) { if (trailer.isEmpty()) throw new PdfFail("damaged"); return; }
        var l = new Lexer(b, (int) at); Dict t;
        if (is(l.read(), "xref")) {
            for (;;) {
                var v = l.read(); if (is(v, "trailer")) break;
                if (!(v instanceof Long first) || !(l.read() instanceof Long n) || n < 0 || n > 10_000_000) throw new PdfFail("damaged");
                for (long i = 0; i < n; i++) {
                    if (!(l.read() instanceof Long off) || !(l.read() instanceof Long g) || !(l.read() instanceof Lexer.Word w)) throw new PdfFail("damaged");
                    where.putIfAbsent((int) (first + i), w.v().equals("n") ? new Where(1, off, (int) (long) g) : new Where(0, 0, 0));
                }
            }
            if (!(l.read() instanceof Dict td)) throw new PdfFail("damaged"); t = td; for (var e : t.entrySet()) trailer.putIfAbsent(e.getKey(), e.getValue());
            if (t.get("XRefStm") instanceof Long xs) table(xs);
        } else {
            if (!(objAt((int) at, -1, null) instanceof PdfStream s)) throw new PdfFail("damaged"); t = s.d;
            var w = nums(t.get("W"), 3); if (w == null) throw new PdfFail("damaged"); int a = (int) w[0], bb = (int) w[1], c = (int) w[2], row = a + bb + c; if (row <= 0 || a < 0 || bb < 0 || c < 0) throw new PdfFail("damaged");
            var data = data(s); if (data == null) throw new PdfFail("damaged"); var ix = arr(t, "Index"); if (ix == null) ix = Arr.of(0L, num(t, "Size", 0)); int q = 0;
            for (var e : t.entrySet()) trailer.putIfAbsent(e.getKey(), e.getValue());
            for (int j = 0; j + 1 < ix.size(); j += 2)
                for (long i = 0, first = (long) val(ix.get(j)), n = (long) val(ix.get(j + 1)); i < n && q + row <= data.length; i++, q += row) {
                    long kind = a == 0 ? 1 : field(data, q, a), x = field(data, q + a, bb), y = field(data, q + a + bb, c); where.putIfAbsent((int) (first + i), kind == 1 || kind == 2 ? new Where((int) kind, x, (int) y) : new Where(0, 0, 0));
                }
        }
        if (t.get("Prev") != null) { double prev = val(t.get("Prev"), -1); if (prev >= 0) table((long) prev); }
    }
    private static long field(byte[] d, int from, int len) { long v = 0; for (int k = 0; k < len; k++) v = (v << 8) | (d[from + k] & 255); return v; }

    /** No usable table: the objects are looked for one by one. */
    private void scan() {
        Dict last = null;
        for (int i = 0; (i = find(b, "obj", i, b.length)) >= 0; i += 3) {
            if (i > 2 && b[i - 1] == 'd') continue; // endobj
            int p = i - 1; while (p >= 0 && white(b[p])) p--; int g1 = p; while (p >= 0 && Lexer.digit(b[p])) p--; if (p == g1 || p < 0 || !white(b[p])) continue;
            while (p >= 0 && white(b[p])) p--; int n1 = p; while (p >= 0 && Lexer.digit(b[p])) p--; if (p == n1 || n1 - p > 9) continue;
            where.put(Integer.parseInt(Bytes.latin(b, p + 1, n1 - p)), new Where(1, p + 1, 0));
        }
        for (int i = 0; (i = find(b, "trailer", i, b.length)) >= 0; i += 7) { try { if (new Lexer(b, i + 7).read() instanceof Dict t) { trailer.putAll(t); last = t; } } catch (PdfFail e) { /* the next one may be good */ } }
        var packed = new ArrayList<Integer>();
        for (var e : new ArrayList<>(where.entrySet())) {
            int n = e.getKey(); Object o; try { o = objAt((int) e.getValue().at, n, null); } catch (PdfFail x) { continue; }
            var d = o instanceof Dict x ? x : o instanceof PdfStream s ? s.d : null; if (d == null || !(d.get("Type") instanceof Name t)) continue;
            if (t.v().equals("XRef")) for (var k : new String[]{"Root", "Info", "ID", "Encrypt"}) if (d.has(k)) trailer.put(k, d.get(k));
            if (t.v().equals("Catalog") && (last == null || last.get("Root") == null) && !trailer.has("Root")) trailer.put("Root", new Ref(n, 0));
            if (t.v().equals("ObjStm")) packed.add(n);
        }
        if (trailer.get("Encrypt") != null) { pending = packed; return; }
        for (int n : packed) unpack(n);
        if (!trailer.has("Root")) for (var n : where.keySet().toArray(new Integer[0])) if (fetch(n) instanceof Dict d && d.get("Type") instanceof Name t && t.v().equals("Catalog")) trailer.put("Root", new Ref(n, 0));
    }
    private void unpack(int n) {
        if (!(fetch(n) instanceof PdfStream s)) return; var data = data(s); var l = new Lexer(data == null ? new byte[0] : data); long k = num(s.d, "N", 0);
        for (int i = 0; i < k; i++) { if (!(l.read() instanceof Long num) || !(l.read() instanceof Long)) break; var w = where.get((int) (long) num); if (w == null || w.kind != 1) where.put((int) (long) num, new Where(2, n, i)); }
    }

    private Object fetch(int n) {
        if (pending != null && crypt != null) { var l = pending; pending = null; for (int p : l) unpack(p); }
        if (objs.containsKey(n)) return objs.get(n);
        var w = where.get(n); if (w == null || w.kind == 0 || !open.add(n)) return null;
        Object v = null;
        try {
            if (w.kind == 1) { var num = new int[1]; v = objAt((int) Math.min(Math.max(w.at, 0), b.length - 1), n, num); if (num[0] != n) throw new PdfFail("damaged"); if (crypt != null && n != lockObj) v = unlock(v, n, w.gen); }
            else if (fetch((int) w.at) instanceof PdfStream s) {
                var pk = packs.get((int) w.at);
                if (pk == null) {
                    var data = data(s); if (data == null) data = new byte[0]; var l = new Lexer(data); long first = num(s.d, "First", 0); pk = new Packed(data, new HashMap<>());
                    for (long i = 0, k = num(s.d, "N", 0); i < k; i++) { if (!(l.read() instanceof Long num) || !(l.read() instanceof Long off)) break; pk.at.put((int) (long) num, (int) (first + off)); }
                    packs.put((int) w.at, pk);
                }
                var at = pk.at.get(n); if (at != null) { v = new Lexer(pk.data, at).read(); if (v instanceof Lexer.Word || v == Lexer.END) v = null; }
            }
        } finally { open.remove(n); }
        objs.put(n, v); return v;
    }

    private Object objAt(int at, int want, int[] num) {
        var l = new Lexer(b, at); if (num != null) num[0] = -1;
        if (!(l.read() instanceof Long n) || !(l.read() instanceof Long) || !is(l.read(), "obj")) throw new PdfFail("damaged", "object " + want + " not found");
        if (num != null) num[0] = (int) (long) n; var v = l.read(); if (v instanceof Lexer.Word || v == Lexer.END) return null; if (!(v instanceof Dict d)) return v;
        l.skip(); int i = l.i; if (find(b, "stream", i, i + 6) != i) return d;
        i += 6; if (i < b.length && b[i] == 13) i++; if (i < b.length && b[i] == 10) i++;
        long len = -1; if (d.get("Length") instanceof Long x) len = x; else if (d.get("Length") instanceof Ref r) len = length(r.n());
        if (len >= 0 && i + len <= b.length) { int e = i + (int) len; while (e < b.length && white(b[e])) e++; if (find(b, "endstream", e, e + 9) != e) len = -1; } else len = -1;
        if (len < 0) { int e = find(b, "endstream", i, b.length); if (e < 0) e = find(b, "endobj", i, b.length); if (e < 0) e = b.length; if (e > i && b[e - 1] == 10) e--; if (e > i && b[e - 1] == 13) e--; len = e - i; }
        d.remove("Length"); return new PdfStream(d, b, i, (int) len);
    }
    private long length(int n) {
        if (objs.containsKey(n)) return objs.get(n) instanceof Long x ? x : -1; var w = where.get(n);
        if (w != null && w.kind == 1) { var l = new Lexer(b, (int) Math.min(Math.max(w.at, 0), b.length - 1)); return l.read() instanceof Long q && q == n && l.read() instanceof Long && is(l.read(), "obj") && l.read() instanceof Long k ? k : -1; }
        return -1; // inside another stream: the end is looked for
    }
    private Object unlock(Object v, int n, int g) {
        if (v instanceof Str s) s.b = crypt.decrypt(s.b, n, g, true);
        else if (v instanceof Arr a) for (int i = 0; i < a.size(); i++) a.set(i, unlock(a.get(i), n, g));
        else if (v instanceof Dict d) for (var e : d.entrySet()) e.setValue(unlock(e.getValue(), n, g));
        else if (v instanceof PdfStream s) {
            var type = s.d.get("Type") instanceof Name t ? t.v() : ""; if (type.equals("XRef")) return s; unlock(s.d, n, g);
            if (type.equals("Metadata") && crypt.plainMeta) return s;
            var f = s.d.get("Filter"); if (f instanceof Arr a && !a.isEmpty()) f = a.get(0); if (f instanceof Name x && x.v().equals("Crypt")) return s;
            s.set(crypt.decrypt(s.raw(), n, g, false));
        }
        return v;
    }

    // ---------------------------------------------------------------- pages
    public record Page(Ref r, Dict p) { }
    public record Box(double x, double y, double w, double h) { }
    private static final String[] INHERITED = {"Resources", "MediaBox", "CropBox", "Rotate"};
    /** The pages in order, each with the values it takes from its parents. */
    public List<Page> pages() { var o = new ArrayList<Page>(); branch(root().get("Pages"), new Dict(), 0, o, new HashSet<>()); return o; }
    private void branch(Object v, Dict up, int deep, List<Page> o, Set<Integer> seen) {
        if (!(v instanceof Ref r) || deep > 60 || !seen.add(r.n()) || !(of(r) instanceof Dict d)) return;
        var mine = new Dict(up); for (var k : INHERITED) if (d.get(k) != null) mine.put(k, d.get(k));
        if (get(d, "Kids") instanceof Arr kids) { for (var k : kids.toArray()) branch(k, mine, deep + 1, o, seen); return; }
        for (var e : mine.entrySet()) d.putIfAbsent(e.getKey(), e.getValue()); o.add(new Page(r, d));
    }
    private static double[] fix(double[] b) { return b == null ? null : new double[]{Math.min(b[0], b[2]), Math.min(b[1], b[3]), Math.max(b[0], b[2]), Math.max(b[1], b[3])}; }
    /** The visible part of a page. */
    public Box area(Dict p) {
        var m = fix(nums(p.get("MediaBox"), 4)); if (m == null || m[2] - m[0] <= 0 || m[3] - m[1] <= 0) m = new double[]{0, 0, 612, 792};
        var c = fix(nums(p.get("CropBox"), 4)); if (c == null) c = m; double x = Math.max(m[0], c[0]), y = Math.max(m[1], c[1]), w = Math.min(m[2], c[2]) - x, h = Math.min(m[3], c[3]) - y;
        return w > 0 && h > 0 ? new Box(x, y, w, h) : new Box(m[0], m[1], m[2] - m[0], m[3] - m[1]);
    }
    public int turn(Dict p) { return Core.turn((int) Math.round(val(p.get("Rotate")) / 90) * 90); }
    public byte[] content(Dict p) {
        var o = new Bytes.Out(); var c = of(p.get("Contents")); for (var x : c instanceof Arr a ? a.toArray() : new Object[]{c}) if (of(x) instanceof PdfStream s) { var d = data(s); if (d != null) o.put(d); o.write(10); }
        return o.toByteArray();
    }

    // ---------------------------------------------------------------- writing
    public byte[] save() { return save(false, null); }
    public byte[] save(boolean best, Crypt.Made key) { return new Writer(best, key).run(); }
    private final class Writer {
        final boolean best; final Crypt.Made key; final Map<Integer, Integer> num = new HashMap<>(); final List<Object> order = new ArrayList<>(); final Set<Integer> good = new HashSet<>(); final Bytes.Out file = new Bytes.Out(1 << 16); final List<long[]> at = new ArrayList<>();
        Writer(boolean best, Crypt.Made key) { this.best = best; this.key = key; for (var p : pages()) good.add(p.r.n()); }
        Object map(Object v) { // only what can be reached from the pages gets a number
            if (v instanceof Ref r) {
                var o = objs.get(r.n()); if (o == null) return null; if (o instanceof Ref) return map(o);
                var k = num.get(r.n()); if (k != null) return new Ref(k, 0);
                if (o instanceof Dict pd && pd.get("Type") instanceof Name t && t.v().equals("Page") && !good.contains(r.n())) return null; // a page that was taken out
                order.add(o); num.put(r.n(), order.size()); return new Ref(order.size(), 0);
            }
            if (v instanceof Arr a) { var n = new Arr(); for (var x : a) n.add(map(x)); return n; }
            if (v instanceof Dict d) { var n = new Dict(); for (var e : d.entrySet()) { var y = map(e.getValue()); if (y != null) n.put(e.getKey(), y); } return n; }
            return v;
        }
        void place(int n, long kind, long a, long g) { while (at.size() <= n) at.add(new long[3]); at.set(n, new long[]{kind, a, g}); }
        void obj(int n, Dict d, byte[] b, int from, int len, boolean plain) {
            place(n, 1, file.size(), 0); if (key != null && !plain) { b = key.c().encrypt(from == 0 && len == b.length ? b : java.util.Arrays.copyOfRange(b, from, from + len)); from = 0; len = b.length; } d.put("Length", (long) len);
            file.put(n + " 0 obj\n"); Put.value(file, d, key == null || plain ? null : key.c()::encrypt); file.put("\nstream\n"); file.write(b, from, len); file.put("\nendstream\nendobj\n");
        }
        byte[] run() {
            var top = new Dict().with("Root", map(trailer.get("Root"))); var mi = map(trailer.get("Info")); if (mi != null) top.put("Info", mi);
            for (int i = 0; i < order.size(); i++) { var o = order.get(i); order.set(i, o instanceof PdfStream s ? new PdfStream((Dict) map(s.d), s.b, s.at, s.len) : map(o)); }
            file.put("%PDF-1.7\n%").put(new byte[]{(byte) 0xBF, (byte) 0xF7, (byte) 0xA2, (byte) 0xFE, 10}); int total = order.size(), count = total + 1; var small = new ArrayList<Integer>();
            if (key != null && order.get(((Ref) top.get("Root")).n() - 1) instanceof Dict cat) cat.put("Extensions", new Dict().with("ADBE", new Dict().with("BaseVersion", new Name("1.7")).with("ExtensionLevel", 8)));
            for (int i = 0; i < total; i++) {
                if (!(order.get(i) instanceof PdfStream s)) { small.add(i + 1); continue; }
                order.set(i, null); var f = s.d.get("Filter"); var one = f instanceof Arr a && a.size() == 1 ? a.get(0) : f; boolean none = f == null || f instanceof Arr a && a.isEmpty(); var kind = one instanceof Name n ? n.v() : "";
                if (none) { var z = Filters.deflate(s.b, s.at, s.len, best); if (z.length < s.len) { s.set(z); s.d.put("Filter", new Name("FlateDecode")); s.d.remove("DecodeParms"); } else s.d.remove("Filter"); }
                else if (kind.equals("FlateDecode")) { if (best) { var plain = Filters.inflate(s.b, s.at, s.len); var z = Filters.deflate(plain, true); if (plain.length > 0 && z.length < s.len) s.set(z); } }
                else if (f instanceof Arr || kind.equals("LZWDecode") || kind.equals("ASCII85Decode") || kind.equals("ASCIIHexDecode") || kind.equals("RunLengthDecode")) { var plain = data(s); if (plain != null) { s.set(Filters.deflate(plain, best)); s.d.put("Filter", new Name("FlateDecode")); s.d.remove("DecodeParms"); } }
                obj(i + 1, s.d, s.b, s.at, s.len, false);
            }
            for (int p = 0; p < small.size(); p += 100) {
                var body = new Bytes.Out(); var head = new Bytes.Out(); int n = count++, k = 0;
                for (int x : small.subList(p, Math.min(small.size(), p + 100))) { head.put(x + " " + body.size() + " "); Put.value(body, order.get(x - 1)); body.write(10); place(x, 2, n, k++); }
                var z = Filters.deflate(Bytes.join(head.toByteArray(), body.toByteArray()), best); obj(n, new Dict().with("Type", new Name("ObjStm")).with("N", k).with("First", head.size()).with("Filter", new Name("FlateDecode")), z, 0, z.length, false);
            }
            if (key != null) { int n = count++; place(n, 1, file.size(), 0); file.put(n + " 0 obj\n"); Put.value(file, key.d()); file.put("\nendobj\n"); top.put("Encrypt", new Ref(n, 0)); }
            int xn = count++; long xref = file.size(); place(xn, 1, xref, 0); place(0, 0, 0, 65535); var tab = new Bytes.Out(count * 7); for (var a : at) { tab.write((int) a[0]); tab.u4(a[1]); tab.u2((int) a[2]); }
            var id = Bytes.random(16); top.with("Type", new Name("XRef")).with("Size", count).with("W", Arr.of(1, 4, 2)).with("ID", Arr.of(new Str(id), new Str(id))).with("Filter", new Name("FlateDecode"));
            var z = Filters.deflate(tab.toByteArray(), best); obj(xn, top, z, 0, z.length, true); file.put("startxref\n" + xref + "\n%%EOF\n"); return file.toByteArray();
        }
    }

    /** An empty document with its list of pages. */
    public static Doc blank() { var d = new Doc(); d.trailer.put("Root", d.add(new Dict().with("Type", new Name("Catalog")))); d.setPages(new ArrayList<>()); return d; }
    /** Writes the list of the pages again, in branches so that long documents open quickly. */
    public void setPages(List<Ref> pages) {
        var tops = new Dict().with("Type", new Name("Pages")).with("Count", pages.size()); var top = add(tops); var kids = new Arr();
        if (pages.size() <= 64) for (var p : pages) { ((Dict) of(p)).put("Parent", top); kids.add(p); }
        else for (int i = 0; i < pages.size(); i += 64) { var g = pages.subList(i, Math.min(pages.size(), i + 64)); var br = add(new Dict().with("Type", new Name("Pages")).with("Parent", top).with("Count", g.size()).with("Kids", new Arr(g))); for (var p : g) ((Dict) of(p)).put("Parent", br); kids.add(br); }
        tops.put("Kids", kids); root().put("Pages", top);
    }

    /** Brings pages and what they need from a document into another. */
    public static final class Importer {
        private final Doc from, to; private final Set<Integer> pages, all = new HashSet<>(); public final Map<Integer, Ref> map = new HashMap<>();
        public Importer(Doc from, Doc to, Set<Integer> pages) { this.from = from; this.to = to; this.pages = pages; for (var p : from.pages()) all.add(p.r.n()); }
        public Object copy(Object v) {
            if (v instanceof Ref r) {
                var have = map.get(r.n()); if (have != null) return have; var o = from.of(r); if (o == null) return null;
                if (all.contains(r.n()) && !pages.contains(r.n())) return null; // a page that stays out must not come in through a link
                if (o instanceof Dict pd && pd.get("Type") instanceof Name t && t.v().equals("Pages")) return null;
                var n = to.add(null); map.put(r.n(), n); to.objs.put(n.n(), copy(o)); return n;
            }
            if (v instanceof Arr a) { var x = new Arr(); for (var q : a) x.add(copy(q)); return x; }
            if (v instanceof Dict d) { var x = new Dict(); boolean page = d.get("Type") instanceof Name t && t.v().equals("Page"); for (var e : d.entrySet()) { if (page && e.getKey().equals("Parent")) continue; var y = copy(e.getValue()); if (y != null) x.put(e.getKey(), y); } return x; }
            if (v instanceof PdfStream s) return new PdfStream((Dict) copy(s.d), s.b, s.at, s.len);
            if (v instanceof Str s) return new Str(s.b);
            return v;
        }
    }
}
