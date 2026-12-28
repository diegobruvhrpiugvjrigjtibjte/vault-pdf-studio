package com.vaultsemplice.pdfstudio.core;

import com.vaultsemplice.pdfstudio.core.PageText.TextEdit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** The whole work: pages, drawings, removal of hidden data, compression, password. */
public final class Engine {
    private Engine() { }
    public static Sys sys;

    /** A page of the new document. s: which file it comes from, -1 for a blank page or a picture; n: its number there. img: the page is only this picture. */
    public static final class PageJob { public int s, n, rot; public List<Item> items = new ArrayList<>(); public List<TextEdit> edits = new ArrayList<>(); public byte[] img; public double w, h; public PageJob(int s, int n, int rot, double w, double h) { this.s = s; this.n = n; this.rot = rot; this.w = w; this.h = h; } }
    public static final class Clean { public boolean info = true, js = true, files = true, exif = true, comments, links; public static Clean none() { var c = new Clean(); c.info = c.js = c.files = c.exif = false; return c; } public Clean copy() { var c = new Clean(); c.info = info; c.js = js; c.files = files; c.exif = exif; c.comments = comments; c.links = links; return c; } }
    public record Lock(String open, String owner, boolean print, boolean copy, boolean edit) { }
    public record Layout(int up, String paper, double margin) { }
    public record Shrink(int dpi, double q) { }
    public record Group(String name, List<Integer> list) { }
    public static final class Opts { public Clean clean = new Clean(); public boolean flatten, pack; public Marks marks; public Shrink shrink; public Lock lock; public Layout layout; }
    public interface Tell { void at(String what, int done, int of); }
    public static final class Job {
        public List<Doc> sources = new ArrayList<>(); public List<PageJob> pages = new ArrayList<>(); public Map<String, byte[]> assets = new HashMap<>(); public Opts opts = new Opts(); public List<Group> groups; public long maxBytes; public Map<String, String> vars = new HashMap<>();
        public Tell tell; public volatile boolean stop; void go(String what, int a, int b) { if (stop) throw new PdfFail("stopped"); if (tell != null) tell.at(what, a, b); } void check() { if (stop) throw new PdfFail("stopped"); }
    }
    public record OutFile(String name, List<Integer> pages, byte[] bytes) { }
    public record Pair(String k, String v) { }
    public static final class Report {
        public Map<String, String> info = new LinkedHashMap<>(); public List<Pair> xmp = new ArrayList<>(); public List<String> authors = new ArrayList<>(), links = new ArrayList<>(), files = new ArrayList<>(), cameras = new ArrayList<>(); public boolean hasXmp, id, bookmarks;
        public int scripts, actions, photos, exif, gps, comments, fields, filled, layers, hiddenLayers, signatures, pages;
    }

    public static String rgb(String h) { int n = h != null && h.matches("#[0-9a-fA-F]{6}") ? Integer.parseInt(h.substring(1), 16) : 0; return part(n >> 16) + " " + part(n >> 8 & 255) + " " + part(n & 255); }
    private static String part(int v) { return Put.num(Math.round(v / 255.0 * 10000) / 10000.0); }
    private static Name n(String s) { return new Name(s); }
    private static double sin(double d) { return Math.sin(Math.toRadians(d)); } private static double cos(double d) { return Math.cos(Math.toRadians(d)); }
    private static Dict copyOf(Dict d) { return d == null ? new Dict() : new Dict(d); }
    private static Arr arrOf(Arr a) { return a == null ? new Arr() : a; }
    private static String nums(double... l) { var s = new StringBuilder(); for (double v : l) s.append(Put.num(v)).append(' '); return s.toString(); }

    // ================================================================ pages from one or more documents
    private static final Set<String> NOT_COPIED = Set.of("Type", "Pages", "AcroForm", "OCProperties"), TELLING = Set.of("StructTreeRoot", "MarkInfo", "Outlines", "Dests", "PageLabels", "Threads", "OpenAction");
    private record From(Doc d, int n, Function<Doc, Dict> make) { }
    /** A new document with these pages. Nothing of the pages left out comes with them. No document: a page of its own, made by make. */
    private static Doc take(List<From> list, boolean whole) {
        var o = Doc.blank(); var pages = new IdentityHashMap<Doc, List<Doc.Page>>(); var src = new ArrayList<Doc>(); var imp = new IdentityHashMap<Doc, Doc.Importer>(); for (var x : list) if (x.d != null && !pages.containsKey(x.d)) { src.add(x.d); pages.put(x.d, x.d.pages()); }
        for (var d : src) { var in = new HashSet<Integer>(); for (var x : list) if (x.d == d) in.add(pages.get(d).get(x.n).r().n()); imp.put(d, new Doc.Importer(d, o, in)); } var refs = new ArrayList<Ref>(); var used = new HashSet<String>();
        for (var x : list) {
            if (x.d == null) { refs.add(o.add(x.make.apply(o))); continue; } var r = (Ref) imp.get(x.d).copy(pages.get(x.d).get(x.n).r()); if (used.add(src.indexOf(x.d) + "/" + x.n)) { refs.add(r); continue; }
            var p = new Dict((Dict) o.of(r)); var me = o.add(p); refs.add(me); var an = o.arr(p, "Annots"); if (an == null) continue; var l = new Arr();
            for (var a : an) { var ad = o.d(a); if (ad == null || o.nm(ad, "Subtype").equals("Popup")) continue; var c = new Dict(ad); c.remove("Popup"); c.remove("NM"); if (c.has("P")) c.put("P", me); var cr = o.add(c); var up = o.sub(c, "Parent"); var kd = o.arr(up, "Kids"); if (kd != null) { var k = new Arr(kd); k.add(cr); up.put("Kids", k); } l.add(cr); } p.put("Annots", l);
        }
        o.setPages(refs); var one = src.size() == 1 ? src.get(0) : null; boolean lost = one == null || used.size() < pages.get(one).size(); var cat = o.root();
        if (one != null && whole) {
            boolean same = list.size() == pages.get(one).size(); for (int i = 0; i < list.size(); i++) same &= list.get(i).d == one && list.get(i).n == i;
            for (var e : one.root().entrySet()) { var k = e.getKey(); if (NOT_COPIED.contains(k) || lost && TELLING.contains(k) || k.equals("PageLabels") && !same) continue; var c = imp.get(one).copy(e.getValue()); if (c != null) cat.put(k, c); }
            var nm = lost ? o.sub(cat, "Names") : null; if (nm != null) { nm = new Dict(nm); nm.remove("Dests"); cat.put("Names", nm); } var info = imp.get(one).copy(one.trailer.get("Info")); if (info != null) o.trailer.put("Info", info);
        }
        if (lost || !whole) for (var p : o.pages()) { p.p().remove("StructParents"); p.p().remove("B"); }
        layers(o, src, imp); form(o, src, imp, one != null && whole); return o;
    }
    /** What was hidden in a document must stay hidden in the new one. */
    private static void layers(Doc o, List<Doc> src, Map<Doc, Doc.Importer> imp) {
        var all = new ArrayList<Dict>(); for (var d : src) { var x = o.d(imp.get(d).copy(d.root().get("OCProperties"))); if (x != null) all.add(x); } if (all.isEmpty()) return; if (all.size() == 1) { o.root().put("OCProperties", all.get(0)); return; }
        var def = new Dict().with("Name", Str.of("")); Arr ocgs = new Arr(), order = new Arr(); var parts = new LinkedHashMap<String, Arr>(); for (var k : new String[]{"OFF", "ON", "AS", "RBGroups", "Locked"}) parts.put(k, new Arr());
        for (var p : all) { var l = arrOf(o.arr(p, "OCGs")); ocgs.addAll(l); var d = copyOf(o.sub(p, "D")); order.addAll(o.arr(d, "Order") != null ? o.arr(d, "Order") : l); for (var e : parts.entrySet()) e.getValue().addAll(arrOf(o.arr(d, e.getKey()))); if (o.nm(d, "BaseState").equals("OFF")) { var on = arrOf(o.arr(d, "ON")); for (var x : l) if (!on.contains(x)) parts.get("OFF").add(x); } }
        for (var e : parts.entrySet()) if (!e.getValue().isEmpty()) def.put(e.getKey(), e.getValue()); def.put("Order", order); o.root().put("OCProperties", new Dict().with("OCGs", ocgs).with("D", def));
    }
    private static Ref own(Doc o, Object v) { for (int i = 0; v instanceof Ref r && i < 20; i++) { if (o.objs.get(r.n()) instanceof Ref q) v = q; else return r; } return null; }
    /** The form is built again from the boxes that are really on the pages. */
    private static void form(Doc o, List<Doc> src, Map<Doc, Doc.Importer> imp, boolean single) {
        var kidsOf = new LinkedHashMap<Integer, Set<Integer>>(); var roots = new LinkedHashSet<Integer>();
        for (var p : o.pages()) {
            var an = o.arr(p.p(), "Annots"); if (an == null) continue;
            for (int i = 0; i < an.size(); i++) { var d = o.d(an.get(i)); if (d == null || !o.nm(d, "Subtype").equals("Widget")) continue; var r = own(o, an.get(i)); if (r == null) an.set(i, r = o.add(d)); int at = r.n(); for (int k = 0; k < 40; k++) { var f = o.d(new Ref(at, 0)); var up = f == null ? null : own(o, f.get("Parent")); if (up == null || o.d(up) == null) break; kidsOf.computeIfAbsent(up.n(), q -> new LinkedHashSet<>()).add(at); at = up.n(); } roots.add(at); }
        }
        for (var e : kidsOf.entrySet()) { var f = o.d(new Ref(e.getKey(), 0)); if (f == null) continue; var l = new Arr(); for (var x : arrOf(o.arr(f, "Kids"))) { var r = own(o, x); if (r != null && e.getValue().remove(r.n())) l.add(x); } for (int x : e.getValue()) l.add(new Ref(x, 0)); f.put("Kids", l); }
        if (roots.isEmpty()) return; Dict af = new Dict(), dr = new Dict(); var names = new HashSet<String>(); boolean need = false; Object da = null; long sig = 0;
        for (var d : src) {
            var f = d.sub(d.root(), "AcroForm"); if (f == null) continue; need |= d.get(f, "NeedAppearances") == Boolean.TRUE; if (da == null) da = f.get("DA"); sig |= d.num(f, "SigFlags", 0); var r = o.d(imp.get(d).copy(f.get("DR")));
            if (r != null) for (var e : r.entrySet()) { var vd = o.d(e.getValue()); if (vd == null) { dr.putIfAbsent(e.getKey(), e.getValue()); continue; } var have = o.d(dr.get(e.getKey())); if (have == null) dr.put(e.getKey(), have = new Dict()); for (var x : vd.entrySet()) have.putIfAbsent(x.getKey(), x.getValue()); }
            if (single) for (var k : new String[]{"XFA", "CO", "Q"}) { var v = imp.get(d).copy(f.get(k)); if (v != null) af.put(k, v); }
        }
        var fields = new Arr(); for (int x : roots) { fields.add(new Ref(x, 0)); var f = o.d(new Ref(x, 0)); var t = o.text(f, "T"); if (t.isEmpty()) continue; var u = t; for (int k = 2; !names.add(u); k++) u = t + "+" + k; if (!u.equals(t)) f.put("T", Str.of(u)); }
        af.put("Fields", fields); if (!dr.isEmpty()) af.put("DR", dr); if (da instanceof Str ds) af.put("DA", new Str(ds.b)); if (need) af.put("NeedAppearances", true); if (sig != 0) af.put("SigFlags", sig); o.root().put("AcroForm", o.add(af));
    }

    // ================================================================ what is hidden
    private static final Set<String> RISKY = Set.of("JavaScript", "Launch", "SubmitForm", "ImportData", "GoToR", "GoToE", "Rendition", "RichMediaExecute");
    private static boolean isJpeg(Doc o, Dict d) { var f = o.get(d, "Filter"); if (f instanceof Arr a && a.size() == 1) f = o.of(a.get(0)); return f instanceof Name x && x.v().equals("DCTDecode"); }
    private static Object deep(Doc o, Dict d, String k) { for (int i = 0; d != null && i < 40; i++) { var v = o.get(d, k); if (v != null) return v; d = o.sub(d, "Parent"); } return null; } // values that a form field takes from its parent
    private static String cut(String s, int n) { return s.length() > n ? s.substring(0, n) : s; }
    private static String utf8(byte[] b) { return b == null ? "" : new String(b, java.nio.charset.StandardCharsets.UTF_8); }
    private static final Pattern XMP = Pattern.compile("<x:xmpmeta|<rdf:RDF"), XMP_VALUE = Pattern.compile("<(xmp:CreatorTool|pdf:Producer|xmpMM:DocumentID|xmpMM:InstanceID|photoshop:[A-Za-z0-9_]+|stEvt:softwareAgent|xmp:MetadataDate)>([^<]{1,160})<");
    private static void add(List<String> l, String s) { if (!s.isEmpty() && l.size() < 200 && !l.contains(s)) l.add(s); }

    public static Report inspect(Doc o) {
        var r = new Report(); r.id = o.trailer.has("ID"); r.bookmarks = o.root().has("Outlines"); var info = o.sub(o.trailer, "Info"); if (info != null) for (var e : info.entrySet()) { var s = Doc.say(o.of(e.getValue())); if (!Core.blank(s)) r.info.put(e.getKey(), cut(s, 200)); } var seen = new HashSet<String>();
        o.every((d, own) -> {
            String type = o.nm(d, "Type"), s = o.nm(d, "S");
            if (type.equals("Metadata") && own instanceof PdfStream m) { var x = utf8(o.data(m)); if (XMP.matcher(x).find()) r.hasXmp = true; var q = XMP_VALUE.matcher(x); while (q.find()) if (r.xmp.size() < 30 && seen.add(q.group())) r.xmp.add(new Pair(q.group(1), q.group(2))); }
            if (type.equals("Filespec") || d.has("EF") && type.isEmpty()) { var f = o.text(d, "UF"); if (f.isEmpty()) f = o.text(d, "F"); add(r.files, f.isEmpty() ? "?" : f); }
            if (s.equals("JavaScript")) r.scripts++; else if (RISKY.contains(s)) r.actions++; if (s.equals("URI")) add(r.links, cut(o.text(d, "URI"), 300)); if (type.equals("OCG")) r.layers++; if (d.has("ByteRange")) r.signatures++;
            if (o.nm(d, "Subtype").equals("Image") && own instanceof PdfStream p) { r.photos++; if (isJpeg(o, d)) { var e = Core.exif(p.raw()); if (e.any) r.exif++; if (e.gps) r.gps++; add(r.cameras, e.camera()); } }
        });
        var pages = o.pages(); r.pages = pages.size();
        for (var p : pages) for (var x : arrOf(o.arr(p.p(), "Annots"))) { var d = o.d(x); if (d == null) continue; var sub = o.nm(d, "Subtype"); if (sub.equals("Link")) add(r.links, cut(o.text(o.sub(d, "A"), "URI"), 300)); else if (sub.equals("Widget")) { r.fields++; var v = Doc.say(deep(o, d, "V")); if (!v.isEmpty() && !v.equals("Off")) r.filled++; } else if (!sub.equals("Popup")) { r.comments++; add(r.authors, o.text(d, "T")); } }
        r.hiddenLayers = arrOf(o.arr(o.sub(o.sub(o.root(), "OCProperties"), "D"), "OFF")).size(); return r;
    }

    private static boolean bad(Doc o, Object a) { var d = o.d(a); if (d == null) return false; if (RISKY.contains(o.nm(d, "S"))) return true; d.remove("Next"); return false; }
    private static void clean(Doc o, Clean c) {
        var cat = o.root(); var names = o.sub(cat, "Names");
        if (c.info) { o.trailer.remove("Info"); o.trailer.remove("ID"); cat.remove("SpiderInfo"); for (var e : o.objs.entrySet()) { var d = e.getValue() instanceof Dict x ? x : e.getValue() instanceof PdfStream s ? s.d : null; if (o.nm(d, "Type").equals("Metadata")) e.setValue(null); } o.every((d, own) -> { d.remove("Metadata"); if (d.has("PieceInfo")) { d.remove("PieceInfo"); d.remove("LastModified"); } }); }
        if (c.js) { if (names != null) names.remove("JavaScript"); if (bad(o, cat.get("OpenAction"))) cat.remove("OpenAction"); var af = o.sub(cat, "AcroForm"); if (af != null) { af.remove("XFA"); af.remove("CO"); } o.every((d, own) -> { d.remove("AA"); if (d.has("A") && bad(o, d.get("A"))) d.remove("A"); }); }
        if (c.files) { if (names != null) names.remove("EmbeddedFiles"); cat.remove("Collection"); o.every((d, own) -> d.remove("AF")); }
        if (c.exif) for (var x : o.objs.values()) if (x instanceof PdfStream s && isJpeg(o, s.d)) s.set(Core.cleanJpeg(s.raw()));
        for (var q : o.pages()) {
            var p = q.p(); if (c.info) p.remove("Thumb"); var an = o.arr(p, "Annots"); if (an == null) continue; var keep = new Arr();
            for (var x : an) {
                var d = o.d(x); if (d == null) continue; var sub = o.nm(d, "Subtype"); boolean web = sub.equals("Link") && o.nm(o.sub(d, "A"), "S").equals("URI"); d.remove("Popup"); if (sub.equals("Popup")) continue; // these windows point to the original comment, with its author; readers make their own
                if (c.files && sub.equals("FileAttachment") || c.links && web || c.comments && !sub.equals("Link") && !sub.equals("Widget")) continue; if (c.info) { if (!sub.equals("Widget")) d.remove("T"); d.remove("M"); d.remove("CreationDate"); d.remove("NM"); } keep.add(x);
            }
            if (!keep.isEmpty()) p.put("Annots", keep); else p.remove("Annots");
        }
    }

    // ================================================================ drawing
    private static String face(Item it) { return switch (it.font) { case "serif" -> it.bold ? "Times-Bold" : "Times-Roman"; case "mono" -> it.bold ? "Courier-Bold" : "Courier"; default -> it.bold ? "Helvetica-Bold" : "Helvetica"; }; }
    private static double sharp(Item it) { return Math.min(6, Math.max(2, 1800 / Math.max(it.w, it.h))); }
    public record Pic(PdfStream s, int w, int h) { }
    private static final class Painter {
        final Doc o; final Map<String, byte[]> assets; private final Map<String, Ref> made = new HashMap<>(); Painter(Doc o, Map<String, byte[]> assets) { this.o = o; this.assets = assets; }
        Ref once(String k, Supplier<Object> f) { var r = made.get(k); if (r == null) made.put(k, r = o.add(f.get())); return r; }
        static Dict head(int w, int h, String cs) { return new Dict().with("Type", n("XObject")).with("Subtype", n("Image")).with("Width", w).with("Height", h).with("ColorSpace", n(cs)).with("BitsPerComponent", 8); }
        Pic fromFile(byte[] b) {
            if (b.length > 3 && b[0] == (byte) 0xFF && b[1] == (byte) 0xD8 && Core.exif(b).orientation == 1) {
                var s = Core.cleanJpeg(b); int i = 2;
                while (i + 9 < s.length && s[i] == (byte) 0xFF) { int m = s[i + 1] & 255, n = (s[i + 2] & 255) << 8 | s[i + 3] & 255; if (m == 0xFF) { i++; continue; } if (m >= 0xC0 && m <= 0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) { int h = (s[i + 5] & 255) << 8 | s[i + 6] & 255, w = (s[i + 7] & 255) << 8 | s[i + 8] & 255, k = s[i + 9]; if (s[i + 4] != 8 || w == 0 || h == 0 || k != 1 && k != 3 && k != 4) break; var d = head(w, h, k == 1 ? "DeviceGray" : k == 3 ? "DeviceRGB" : "DeviceCMYK"); d.put("Filter", n("DCTDecode")); if (k == 4) d.put("Decode", Arr.nums(1, 0, 1, 0, 1, 0, 1, 0)); return new Pic(new PdfStream(d, s), w, h); } i += 2 + n; }
            }
            var p = sys.decode(b, true); if (p == null) throw new PdfFail("picture"); return fromPixels(p);
        }
        Pic fromPixels(Pixels p) {
            int n = p.w() * p.h(); var c = new byte[n * 3]; var a = new byte[n]; boolean clear = false; var q = p.rgba(); for (int i = 0; i < n; i++) { c[i * 3] = q[i * 4]; c[i * 3 + 1] = q[i * 4 + 1]; c[i * 3 + 2] = q[i * 4 + 2]; if ((a[i] = q[i * 4 + 3]) != -1) clear = true; }
            var d = head(p.w(), p.h(), "DeviceRGB"); if (clear) d.put("SMask", o.add(Doc.pack(head(p.w(), p.h(), "DeviceGray"), a))); return new Pic(Doc.pack(d, c), p.w(), p.h());
        }

        /** Where a drawing goes: its centre and how much it is turned. */
        private record Spot(double cs, double sn, double cx, double cy) {
            double[] at(double lx, double ly) { return new double[]{cx + lx * cs + ly * sn, cy + lx * sn - ly * cs}; } String p(double lx, double ly) { return nums(at(lx, ly)); } String mat(double lx, double ly, double w, double h) { return nums(cs * w, sn * w, -sn * h, cs * h) + p(lx, ly); }
        }
        private final Map<Integer, String> names = new HashMap<>(); private final Map<String, Dict> kinds = new HashMap<>(); private Dict res;
        private String use(String kind, Ref r) { var x = names.get(r.n()); if (x != null) return "/" + x; var d = kinds.get(kind); if (d == null) kinds.put(kind, d = copyOf(o.sub(res, kind))); x = "VPs" + Core.uid(); names.put(r.n(), x); d.put(x, r); return "/" + x; }
        private String gs(double op, String bm) { return op >= 1 && bm.isEmpty() ? "" : use("ExtGState", once("gs" + op + bm, () -> { var g = new Dict().with("Type", n("ExtGState")).with("ca", op).with("CA", op); if (!bm.isEmpty()) g.put("BM", n(bm)); return g; })) + " gs "; }

        /** Adds drawings over a page without touching what is already there. */
        void page(Dict page, List<Item> items) {
            var a = o.area(page); res = copyOf(o.sub(page, "Resources")); names.clear(); kinds.clear(); var b = new StringBuilder(); var links = new Arr();
            for (var it : items) {
                var q = new Spot(cos(-it.a), sin(-it.a), a.x() + it.x, a.y() + a.h() - it.y); Ref pic = null;
                switch (it.t) {
                    case "text": {
                        var rows = it.text.replace("\r", "").split("\n", -1); boolean plain = true; for (var x : rows) plain &= PdfFont.latin(x); if (!plain) { pic = once("t" + it.text + "|" + it.size + "|" + it.font + "|" + it.bold + "|" + it.color + "|" + it.align + "|" + it.w, () -> fromPixels(sys.text(it, sharp(it))).s); break; } // letters outside the standard fonts: a sharp picture
                        var face = face(it); b.append("q ").append(gs(it.op, "")).append(rgb(it.color)).append(" rg BT ").append(use("Font", once("f" + face, () -> PageText.stdFont(face)))).append(' ').append(Put.num(it.size)).append(" Tf ");
                        for (int k = 0; k < rows.length; k++) { if (rows[k].isEmpty()) continue; double w = PdfFont.textWidth(rows[k], it.font, it.bold, it.size), x = it.align.equals("right") ? it.w / 2 - w : it.align.equals("center") ? -w / 2 : -it.w / 2; b.append(q.mat(x, -it.h / 2 + k * it.size * 1.2 + it.size * 0.95, 1, 1)).append("Tm <").append(Bytes.hex(PdfFont.winAnsi(rows[k]))).append("> Tj "); } b.append("ET Q\n"); break;
                    }
                    case "image": { var file = assets.get(it.img); if (file != null) pic = once("i" + it.img, () -> fromFile(file).s); break; }
                    case "mark": b.append("q ").append(gs(1, "Multiply")).append(rgb(it.color.isEmpty() ? "#ffe04d" : it.color)).append(" rg ").append(q.p(-it.w / 2, -it.h / 2)).append("m ").append(q.p(it.w / 2, -it.h / 2)).append("l ").append(q.p(it.w / 2, it.h / 2)).append("l ").append(q.p(-it.w / 2, it.h / 2)).append("l h f Q\n"); break;
                    case "link": { var url = Core.link(it.url); if (url.isEmpty()) break; double x0 = 1e9, y0 = 1e9, x1 = -1e9, y1 = -1e9; for (int k = 0; k < 4; k++) { var c = q.at(k % 2 == 0 ? -it.w / 2 : it.w / 2, k < 2 ? -it.h / 2 : it.h / 2); x0 = Math.min(x0, c[0]); x1 = Math.max(x1, c[0]); y0 = Math.min(y0, c[1]); y1 = Math.max(y1, c[1]); } links.add(o.add(new Dict().with("Type", n("Annot")).with("Subtype", n("Link")).with("Rect", Arr.nums(x0, y0, x1, y1)).with("Border", Arr.nums(0, 0, 0)).with("F", 4).with("A", new Dict().with("Type", n("Action")).with("S", n("URI")).with("URI", Str.of(url))))); break; }
                    case "rect": case "oval": case "line": case "arrow": case "pen": {
                        boolean box = it.t.equals("rect"); b.append("q ").append(rgb(it.color)).append(" RG ").append(Put.num(it.line > 0 ? it.line : 2)).append(" w ").append(box || it.t.equals("oval") ? 0 : 1).append(" J ").append(box ? 0 : 1).append(" j\n"); double ax = 0, ay = 0;
                        for (var s : Core.shape(it)) { var p = s.p(); switch (s.k()) { case 'M' -> b.append(q.p(p[0], p[1])).append("m "); case 'L' -> b.append(q.p(p[0], p[1])).append("l "); case 'C' -> b.append(q.p(p[0], p[1])).append(q.p(p[2], p[3])).append(q.p(p[4], p[5])).append("c "); case 'Q' -> b.append(q.p(ax + 2 * (p[0] - ax) / 3, ay + 2 * (p[1] - ay) / 3)).append(q.p(p[2] + 2 * (p[0] - p[2]) / 3, p[3] + 2 * (p[1] - p[3]) / 3)).append(q.p(p[2], p[3])).append("c "); default -> b.append("h "); } if (p.length > 1) { ax = p[p.length - 2]; ay = p[p.length - 1]; } }
                        b.append("\nS\nQ\n"); break;
                    }
                    default:
                }
                if (pic != null) b.append("q ").append(gs(it.op, "")).append(q.mat(-it.w / 2, it.h / 2, it.w, it.h)).append("cm ").append(use("XObject", pic)).append(" Do Q\n");
            }
            if (!links.isEmpty()) { var l = new Arr(arrOf(o.arr(page, "Annots"))); l.addAll(links); page.put("Annots", l); } if (b.length() == 0) return; res.putAll(kinds); page.put("Resources", res); over(o, page, b.toString());
        }
    }
    /** Instructions added after the ones of the page, with the graphics as they were at the start. */
    private static void over(Doc o, Dict page, String s) {
        var n = PageText.balance(o.content(page)); var l = Arr.of(o.add(Doc.pack(new Dict(), Bytes.times("q ", n[1] + 1) + "\n"))); var c = o.of(page.get("Contents")); if (c instanceof Arr a) l.addAll(a); else if (c != null) l.add(page.get("Contents"));
        l.add(o.add(Doc.pack(new Dict(), "\n" + Bytes.times("Q ", n[0] + 1) + "\n" + s))); page.put("Contents", l);
    }

    // ================================================================ forms and comments become plain page
    private static void flatten(Doc o) {
        var form = o.sub(o.root(), "AcroForm"); boolean need = o.get(form, "NeedAppearances") == Boolean.TRUE; var paint = new Painter(o, Map.of());
        for (var pg : o.pages()) {
            var p = pg.p(); var an = o.arr(p, "Annots"); if (an == null) continue; var keep = new Arr(); var b = new StringBuilder(); var res = copyOf(o.sub(p, "Resources")); var xo = copyOf(o.sub(res, "XObject"));
            for (var x : an) {
                var d = o.d(x); if (d == null) continue; var sub = o.nm(d, "Subtype"); if (sub.equals("Popup")) continue; if (sub.equals("Link")) { keep.add(x); continue; } boolean w = sub.equals("Widget"); if ((o.num(d, "F", 0) & (2 | 32)) != 0) { if (!w) keep.add(x); continue; }
                var ad = o.sub(d, "AP"); var raw = ad == null ? null : ad.get("N"); var ap = o.of(raw); if (ap instanceof Dict states) { var k = o.nm(d, "AS"); if (k.isEmpty()) k = Doc.say(deep(o, d, "V")); raw = states.get(k); ap = o.of(raw); }
                var ft = w ? Doc.say(deep(o, d, "FT")) : ""; if ((ft.equals("Tx") || ft.equals("Ch")) && (need || !(ap instanceof PdfStream))) { var made = field(o, form, d, paint); if (made != null) { raw = made; ap = o.of(made); } } if (!(ap instanceof PdfStream s)) { if (!w) keep.add(x); continue; }
                double[] r = o.nums(d.get("Rect"), 4), bb = o.nums(s.d.get("BBox"), 4), m = o.nums(s.d.get("Matrix"), 6); if (r == null || bb == null) continue; if (m == null) m = new double[]{1, 0, 0, 1, 0, 0}; if (!(raw instanceof Ref)) raw = o.add(s);
                double x0 = Double.MAX_VALUE, y0 = x0, x1 = -x0, y1 = -x0; for (int k = 0; k < 4; k++) { double u = bb[k % 2 * 2], v = bb[k / 2 * 2 + 1], px = u * m[0] + v * m[2] + m[4], py = u * m[1] + v * m[3] + m[5]; x0 = Math.min(x0, px); x1 = Math.max(x1, px); y0 = Math.min(y0, py); y1 = Math.max(y1, py); } if (x1 - x0 <= 0 || y1 - y0 <= 0) continue;
                double rx = Math.min(r[0], r[2]), ry = Math.min(r[1], r[3]), sx = Math.abs(r[2] - r[0]) / (x1 - x0), sy = Math.abs(r[3] - r[1]) / (y1 - y0); s.d.put("Type", n("XObject")); s.d.put("Subtype", n("Form")); s.d.putIfAbsent("Resources", copyOf(o.sub(form, "DR"))); var nm = "VPa" + Core.uid(); xo.put(nm, raw); b.append("q ").append(nums(sx, 0, 0, sy, rx - x0 * sx, ry - y0 * sy)).append("cm /").append(nm).append(" Do Q\n");
            }
            if (!keep.isEmpty()) p.put("Annots", keep); else p.remove("Annots"); if (b.length() > 0) { res.put("XObject", xo); p.put("Resources", res); over(o, p, b.toString()); }
        }
        o.root().remove("AcroForm");
    }
    private static final Pattern DA_SIZE = Pattern.compile("/([^\\s/]+)\\s+(-?[\\d.]+)\\s+Tf"), DA_COLOR = Pattern.compile("(?:[\\d.]+\\s+){1,4}(?:g|rg|k)\\b");
    /** The look of a text box whose program left it to the reader. */
    private static Ref field(Doc o, Dict form, Dict d, Painter paint) {
        var v = deep(o, d, "V"); var text = Doc.say(v); if (v instanceof Arr l) { var s = new ArrayList<String>(); for (var x : l) s.add(Doc.say(o.of(x))); text = String.join("\n", s); } else if (v instanceof PdfStream vs) text = utf8(o.data(vs)); var r = o.nums(d.get("Rect"), 4); if (text.isEmpty() || r == null) return null; long ff = deep(o, d, "Ff") instanceof Long q ? q : 0; if ((ff & 8192) != 0) text = Bytes.times("*", text.length()); boolean many = (ff & 4096) != 0 && Doc.say(deep(o, d, "FT")).equals("Tx");
        double w = Math.abs(r[2] - r[0]), h = Math.abs(r[3] - r[1]), size = 0; var da = Doc.say(deep(o, d, "DA")); if (da.isEmpty()) da = o.text(form, "DA"); var col = "0 g"; var m = DA_SIZE.matcher(da); if (m.find()) try { size = Double.parseDouble(m.group(2)); } catch (NumberFormatException e) { /* automatic */ } m = DA_COLOR.matcher(da); if (m.find()) col = m.group();
        text = text.replace("\r\n", "\n").replace('\r', '\n'); if (!many) text = text.replace('\n', ' '); if (size <= 0) { size = many ? Math.min(12, h * 0.7) : Math.min(12, Math.max(4, h * 0.68)); if (!many) while (size > 4 && PdfFont.textWidth(text, "sans", false, size) > w - 4) size -= 0.5; } var res = new Dict(); var b = new StringBuilder("/Tx BMC q "); var rows = new ArrayList<String>();
        for (var para : text.split("\n", -1)) { if (!many) { rows.add(para); continue; } var cur = ""; for (var word : para.split(" ", -1)) { var t = cur.isEmpty() ? word : cur + " " + word; if (!cur.isEmpty() && PdfFont.textWidth(t, "sans", false, size) > w - 4) { rows.add(cur); cur = word; } else cur = t; } rows.add(cur); }
        b.append("1 1 ").append(nums(Math.max(0, w - 2), Math.max(0, h - 2))).append("re W n "); long al = deep(o, d, "Q") instanceof Long qa ? qa : o.num(form, "Q", 0); boolean plain = true; for (var x : rows) plain &= PdfFont.latin(x);
        if (plain) {
            res.put("Font", new Dict().with("VPt", PageText.stdFont("Helvetica"))); b.append("BT ").append(col).append(" /VPt ").append(Put.num(size)).append(" Tf "); double y = many ? h - 2 - size * 0.95 : (h - size) / 2 + size * 0.22, px = 0, py = 0;
            for (var row : rows) { double tw = PdfFont.textWidth(row, "sans", false, size), x = al == 1 ? (w - tw) / 2 : al == 2 ? w - 2 - tw : 2; b.append(nums(x - px, y - py)).append("Td <").append(Bytes.hex(PdfFont.winAnsi(row))).append("> Tj "); px = x; py = y; y -= size * 1.2; } b.append("ET ");
        } else { var it = new Item(); it.text = String.join("\n", rows); it.size = size; it.w = w - 4; it.h = Math.max(1, h - 2); it.align = al == 1 ? "center" : al == 2 ? "right" : "left"; res.put("XObject", new Dict().with("VPi", o.add(paint.fromPixels(sys.text(it, sharp(it))).s))); b.append(nums(it.w, 0, 0, it.h, 2, many ? 1 : 1 - Math.max(0, (h - size * 1.2) / 2))).append("cm /VPi Do "); }
        return o.add(Doc.pack(new Dict().with("Type", n("XObject")).with("Subtype", n("Form")).with("BBox", Arr.nums(0, 0, w, h)).with("Resources", res), b + "Q EMC"));
    }

    // ================================================================ lighter pictures; one is replaced only when the new one is really lighter
    private static int channels(Doc o, Dict d) { var cs = o.get(d, "ColorSpace"); if (cs instanceof Name x) return x.v().equals("DeviceRGB") ? 3 : x.v().equals("DeviceGray") ? 1 : 0; if (!(cs instanceof Arr a) || a.size() < 2 || !(o.of(a.get(0)) instanceof Name k)) return 0; return switch (k.v()) { case "ICCBased" -> (int) o.num(o.d(a.get(1)), "N", 0); case "CalRGB" -> 3; case "CalGray" -> 1; default -> 0; }; }
    private static void shrink(Doc o, int dpi, double q, Job job) {
        double most = 0; for (var p : o.pages()) { var a = o.area(p.p()); most = Math.max(most, Math.max(a.w(), a.h()) / 72); } int cap = (int) Math.max(200, Math.round(Math.min(most, 40) * dpi)), done = 0; var list = new ArrayList<PdfStream>(); var masks = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>()); for (var x : o.objs.values()) if (x instanceof PdfStream s && o.nm(s.d, "Subtype").equals("Image")) { list.add(s); if (o.get(s.d, "SMask") != null) masks.add(o.get(s.d, "SMask")); }
        for (var s : list) {
            job.go("pictures", done++, list.size()); var d = s.d; if (masks.contains(s) || s.len < 8000 || d.has("Mask") || d.has("Decode") || o.get(d, "ImageMask") == Boolean.TRUE) continue; int n = channels(o, d); if (n != 1 && n != 3) continue; Pixels p;
            try {
                if (isJpeg(o, d)) p = sys.decode(Core.cleanJpeg(s.raw()), false);
                else {
                    int w = (int) o.num(d, "Width", 0), h = (int) o.num(d, "Height", 0); if (o.num(d, "BitsPerComponent", 0) != 8 || w <= 0 || h <= 0 || (long) w * h > 60_000_000) continue; var b = o.data(s); if (b == null || b.length < (long) w * h * n) continue;
                    var px = new byte[w * h * 4]; for (int i = 0; i < w * h; i++) { px[i * 4] = b[i * n]; px[i * 4 + 1] = b[i * n + (n == 3 ? 1 : 0)]; px[i * 4 + 2] = b[i * n + (n == 3 ? 2 : 0)]; px[i * 4 + 3] = -1; } p = new Pixels(w, h, px);
                }
            } catch (RuntimeException e) { continue; }
            if (p == null) continue; double k = Math.min(1, (double) cap / Math.max(p.w(), p.h())); p = p.scale((int) Math.round(p.w() * k), (int) Math.round(p.h() * k)); var j = sys.jpeg(p, q); if (j.length > s.len * 0.92) continue;
            d.remove("DecodeParms"); d.remove("Metadata"); d.with("Filter", n("DCTDecode")).with("Width", p.w()).with("Height", p.h()).with("BitsPerComponent", 8); if (n != 3) d.put("ColorSpace", n("DeviceRGB")); s.set(j);
        }
    }

    // ================================================================ same paper for all the pages, or several pages on one sheet
    public static double[] paper(String k) { return switch (k) { case "a5" -> new double[]{419.53, 595.28}; case "a3" -> new double[]{841.89, 1190.55}; case "letter" -> new double[]{612, 792}; case "legal" -> new double[]{612, 1008}; default -> new double[]{595.28, 841.89}; }; }
    private static Doc sheets(Doc src, Layout o) {
        var out = Doc.blank(); var imp = new Doc.Importer(src, out, Set.of()); var pages = src.pages(); int n = Math.max(1, o.up); double pw = paper(o.paper)[0], ph = paper(o.paper)[1]; int cols = n == 2 ? 2 : (int) Math.round(Math.sqrt(n)), rows = n / cols; var refs = new ArrayList<Ref>();
        for (int g0 = 0; g0 < pages.size(); g0 += n) {
            var set = pages.subList(g0, Math.min(pages.size(), g0 + n)); var a0 = src.area(set.get(0).p()); boolean f0 = Core.flat(src.turn(set.get(0).p())); double w0 = f0 ? a0.h() : a0.w(), h0 = f0 ? a0.w() : a0.h(); boolean wide = n == 2 ? w0 <= h0 : w0 > h0; double W = wide ? ph : pw, H = wide ? pw : ph; int c = n == 2 && !wide ? 1 : cols, l = n == 2 && !wide ? 2 : rows; double gap = n > 1 ? 10 : o.margin, cw = (W - gap * (c + 1)) / c, ch = (H - gap * (l + 1)) / l; var xo = new Dict(); var b = new StringBuilder();
            for (int k = 0; k < set.size(); k++) {
                var p = set.get(k).p(); var a = src.area(p); int r = src.turn(p); double w = Core.flat(r) ? a.h() : a.w(), h = Core.flat(r) ? a.w() : a.h(); var body = src.content(p); if (body.length == 0) continue; double s = Math.min(cw / w, ch / h), x = gap + k % c * (cw + gap) + (cw - w * s) / 2, y = H - gap - k / c * (ch + gap) - (ch + h * s) / 2; if (r == 90 || r == 180) y += h * s; if (r == 180 || r == 270) x += w * s; var rs = imp.copy(p.get("Resources"));
                var d = new Dict().with("Type", n("XObject")).with("Subtype", n("Form")).with("BBox", Arr.nums(a.x(), a.y(), a.x() + a.w(), a.y() + a.h())).with("Matrix", Arr.nums(1, 0, 0, 1, -a.x(), -a.y())).with("Resources", rs == null ? new Dict() : rs); var gr = imp.copy(p.get("Group")); if (gr != null) d.put("Group", gr); xo.put("P" + k, out.add(Doc.pack(d, body))); b.append("q ").append(nums(cos(-r) * s, sin(-r) * s, -sin(-r) * s, cos(-r) * s, x, y)).append("cm /P").append(k).append(" Do Q\n");
            }
            refs.add(out.add(new Dict().with("Type", n("Page")).with("MediaBox", Arr.nums(0, 0, W, H)).with("Resources", new Dict().with("XObject", xo)).with("Contents", out.add(Doc.pack(new Dict(), b.toString())))));
        }
        out.setPages(refs); layers(out, List.of(src), Map.of(src, imp)); return out;
    }
    private static Dict picturePage(Doc d, Pic im, double w, double h) { return new Dict().with("Type", n("Page")).with("MediaBox", Arr.nums(0, 0, w, h)).with("Resources", new Dict().with("XObject", new Dict().with("Im", d.add(im.s)))).with("Contents", d.add(Doc.pack(new Dict(), "q " + nums(w, 0, 0, h, 0, 0) + "cm /Im Do Q"))); }

    // ================================================================ the whole job
    private static Doc part(Doc doc, List<Integer> l) { var o = new ArrayList<From>(); for (int i : l) o.add(new From(doc, i, null)); return take(o, false); }
    public static List<OutFile> build(Job job) {
        var o = job.opts; job.go("pages", 0, 0); var list = new ArrayList<From>();
        for (var p : job.pages) list.add(p.s >= 0 && p.img == null ? new From(job.sources.get(p.s), p.n, null) : new From(null, 0, d -> p.img != null ? picturePage(d, new Painter(d, Map.of()).fromFile(p.img), p.w, p.h) : new Dict().with("Type", n("Page")).with("MediaBox", Arr.nums(0, 0, p.w, p.h)).with("Resources", new Dict())));
        var doc = take(list, true); var all = doc.pages(); int total = all.size(); if (total != job.pages.size()) throw new PdfFail("damaged");
        for (int i = 0; i < total; i++) { job.check(); var p = job.pages.get(i); var d = all.get(i).p(); int r = Core.turn(doc.turn(d) + p.rot); if (r == 0) d.remove("Rotate"); else d.put("Rotate", (long) r); if (p.img == null) PageText.apply(doc, d, p.edits); }
        if (o.flatten) flatten(doc); job.go("write", 0, 0); clean(doc, o.clean); var paint = new Painter(doc, job.assets);
        for (int i = 0; i < total; i++) { job.check(); var d = all.get(i).p(); var a = doc.area(d); var items = new ArrayList<Item>(); for (var x : job.pages.get(i).items) if (!x.t.equals("hide")) items.add(x); if (o.marks != null) items.addAll(Core.marksOf(o.marks, i, total, a.w(), a.h(), doc.turn(d), job.vars)); if (!items.isEmpty()) paint.page(d, items); }
        if (o.shrink != null) shrink(doc, o.shrink.dpi, o.shrink.q, job);

        var sets = job.groups; var every = new ArrayList<Integer>(); for (int i = 0; i < total; i++) every.add(i); if (sets == null) sets = List.of(new Group("", every)); var files = new ArrayList<OutFile>();
        if (job.maxBytes > 0) { // sizes of the single pages, then groups that surely stay below
            sets = new ArrayList<>(); List<Integer> cur = null; double sum = 0; for (int i = 0; i < total; i++) { job.go("save", i, total); long s = part(doc, List.of(i)).save().length; if (cur == null || sum + s > job.maxBytes * 0.98) { sets.add(new Group("", cur = new ArrayList<>())); sum = 0; } cur.add(i); sum += s; }
        }
        for (int g = 0; g < sets.size(); g++) {
            job.go("save", g, sets.size()); var set = sets.get(g); var d = set.list.equals(every) ? doc : part(doc, set.list); if (o.layout != null) d = sheets(d, o.layout); byte[] b; var k = o.lock;
            if (k != null) {
                boolean limited = !k.print || !k.copy || !k.edit; var owner = !k.owner.isEmpty() ? k.owner : limited ? Core.uid() + Core.uid() : k.open; b = d.save(o.pack, Crypt.create(k.open, owner, k.print, k.copy, k.edit));
                if (Doc.load(b, k.open).pages().size() != d.pages().size()) throw new PdfFail("lock"); boolean refused = false; try { Doc.load(b); } catch (PdfFail e) { refused = e.code.equals("password"); } if (!refused) throw new PdfFail("lock"); // opened again with the password, refused without it
            } else b = d.save(o.pack, null);
            files.add(new OutFile(set.name, set.list, b));
        }
        return files;
    }

    /** One page on its own, with the changes made to its text. */
    public static Doc single(Doc src, int n, List<TextEdit> edits) { var d = take(List.of(new From(src, n, null)), true); PageText.apply(d, d.pages().get(0).p(), edits); return d; }
    /** A copy to be drawn on the screen: boxes of forms and comments are already part of the page. */
    public static byte[] view(Doc src) { var l = new ArrayList<From>(); for (int i = 0, n = src.pages().size(); i < n; i++) l.add(new From(src, i, null)); var d = take(l, true); flatten(d); return d.save(); }
    /** Pictures become one page each. */
    public static Doc pictures(List<byte[]> list) {
        var d = Doc.blank(); var own = new Painter(d, Map.of()); var refs = new ArrayList<Ref>();
        for (var b : list) { var p = own.fromFile(b); int most = Math.max(p.w, p.h); double k = Math.min(1, 1190.0 / most) * (most < 400 ? 1 : 0.75); refs.add(d.add(picturePage(d, p, Math.max(20, p.w * k), Math.max(20, p.h * k)))); }
        d.setPages(refs); return d;
    }
}
