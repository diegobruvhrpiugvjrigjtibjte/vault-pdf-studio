package com.vaultsemplice.pdfstudio;

import static com.vaultsemplice.kit.Kit.T;

import android.graphics.Bitmap;
import com.vaultsemplice.kit.Lane;
import com.vaultsemplice.kit.Shell;
import com.vaultsemplice.pdfstudio.core.Blocks;
import com.vaultsemplice.pdfstudio.core.Core;
import com.vaultsemplice.pdfstudio.core.Doc;
import com.vaultsemplice.pdfstudio.core.Engine;
import com.vaultsemplice.pdfstudio.core.Item;
import com.vaultsemplice.pdfstudio.core.Marks;
import com.vaultsemplice.pdfstudio.core.PageText;
import com.vaultsemplice.pdfstudio.core.PdfFail;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Everything that is open. Nothing is written anywhere until one saves. */
final class Session {
    /** A page of the work: from which file, how it is turned, what was added to it. */
    static final class Pg {
        String id = Core.uid(); int s, n, r0, rot; double w, h; List<Item> items = new ArrayList<>(); List<String> edits = new ArrayList<>(); boolean flat;
        int total() { return Core.turn(r0 + rot); } double[] dims() { return Core.flat(total()) ? new double[]{h, w} : new double[]{w, h}; } boolean hides() { for (var x : items) if (x.t.equals("hide")) return true; return false; } String ver() { return s + ":" + n + (edits.isEmpty() ? "" : ":" + String.join(".", edits)); }
        Pg copy(boolean fresh) { var p = new Pg(); if (!fresh) p.id = id; p.s = s; p.n = n; p.r0 = r0; p.rot = rot; p.w = w; p.h = h; p.flat = flat; p.edits.addAll(edits); for (var x : items) p.items.add(x.copy(false)); return p; }
    }
    static final class LockSet { boolean on, print = true, copy = true, edit = true; String open = ""; LockSet copy() { var l = new LockSet(); l.on = on; l.print = print; l.copy = copy; l.edit = edit; l.open = open; return l; } }
    static final class Opts {
        Marks marks = new Marks(); Engine.Clean clean = new Engine.Clean(); boolean flatten, flat, small, gray; String pack = "none", paper = ""; LockSet lock = new LockSet(); int up = 1; double margin;
        Opts copy() { var o = new Opts(); o.marks = marks.copy(); o.clean = clean.copy(); o.flatten = flatten; o.flat = flat; o.small = small; o.gray = gray; o.pack = pack; o.paper = paper; o.lock = lock.copy(); o.up = up; o.margin = margin; return o; }
    }
    static final class State {
        String name = ""; List<Pg> pages = new ArrayList<>(); Opts opts = new Opts();
        State copy() { var s = new State(); s.name = name; for (var p : pages) s.pages.add(p.copy(false)); s.opts = opts.copy(); return s; }
        /** All of it in words, to see whether something changed. */
        String key() {
            var b = new StringBuilder(name).append('\n'); for (var p : pages) { b.append(p.id).append(',').append(p.ver()).append(',').append(p.rot).append(p.flat); for (var i : p.items) { for (var v : new Object[]{i.id, i.t, i.text, i.color, i.font, i.align, i.img, i.url, i.x, i.y, i.w, i.h, i.a, i.size, i.op, i.line, i.bold}) b.append('|').append(v); if (i.pts != null) for (var q : i.pts) b.append(q[0]).append(q[1]); } b.append('\n'); }
            var o = opts; var m = o.marks; var c = o.clean; var l = o.lock; for (var v : new Object[]{m.num, m.head, m.water, m.tile, m.numStyle, m.numPos, m.numColor, m.headText, m.headPos, m.headColor, m.waterText, m.waterColor, m.numSize, m.headSize, m.waterOp, m.from, m.start, c.info, c.js, c.files, c.exif, c.comments, c.links, o.flatten, o.flat, o.small, o.gray, o.pack, o.paper, l.on, l.print, l.copy, l.edit, l.open, o.up, o.margin}) b.append('|').append(v); return b.toString();
        }
    }
    static final class Source { String name = "", tag = "", had = ""; Doc doc; Paper paper; long size; int count, old; boolean locked, picture, failed; Engine.Report report; }
    /** A piece of text with its place, from the top left corner of the page before it is turned. letters: which one, from, to. */
    record Bit(int at, String s, double x, double y, double h, double ang, List<double[]> letters) { double end(int k) { return k + 1 < letters.size() ? letters.get(k + 1)[0] : s.length(); } }
    record Words(String text, List<Bit> bits) { }
    record Copy(Doc doc, Paper paper) { }
    private record Past(String key, State state) { }

    private static final String[] TAGS = {"#1f5eff", "#0f7b4f", "#b45309", "#a21caf", "#0e7490", "#be123c", "#4d7c0f", "#6d28d9"};
    State s = new State(); final List<Source> src = new ArrayList<>(); final Map<String, Asset> assets = new HashMap<>(); Set<String> sel = new LinkedHashSet<>(); int cur; boolean dirty; Runnable changed = () -> { };
    private final ArrayList<Past> past = new ArrayList<>(), future = new ArrayList<>(); private String builtKey; byte[] built; private final Map<String, PageText.TextEdit> edits = new HashMap<>();
    /** One thread owns the documents, another draws the pages. */
    final Lane heavy = new Lane("documents", false), light = new Lane("pages", true);

    // ---------------------------------------------------------------- undo
    boolean canUndo() { return past.size() > 1; } boolean canRedo() { return !future.isEmpty(); }
    void commit() { var k = s.key(); if (!past.isEmpty() && k.equals(past.get(past.size() - 1).key)) return; past.add(new Past(k, s.copy())); if (past.size() > 80) past.remove(0); future.clear(); dirty = true; built = null; changed.run(); }
    private void restore(Past p) { s = p.state.copy(); var ids = new HashSet<String>(); for (var q : s.pages) ids.add(q.id); sel.retainAll(ids); cur = Math.min(Math.max(0, cur), Math.max(0, s.pages.size() - 1)); built = null; dirty = true; }
    boolean undo() { if (!canUndo()) return false; future.add(past.remove(past.size() - 1)); restore(past.get(past.size() - 1)); return true; }
    boolean redo() { if (!canRedo()) return false; past.add(future.remove(future.size() - 1)); restore(past.get(past.size() - 1)); return true; }
    Pg page() { return cur < s.pages.size() ? s.pages.get(cur) : null; }
    List<Pg> chosen() { var l = new ArrayList<Pg>(); for (var p : s.pages) if (sel.contains(p.id)) l.add(p); return l; }
    List<Integer> files() { var l = new LinkedHashSet<Integer>(); for (var p : s.pages) if (p.s >= 0) l.add(p.s); return new ArrayList<>(l); }
    int indexOf(String id) { for (int i = 0; i < s.pages.size(); i++) if (s.pages.get(i).id.equals(id)) return i; return -1; }
    Map<String, String> vars() { var m = new HashMap<String, String>(); m.put("date", new SimpleDateFormat("dd/MM/yyyy", Locale.ROOT).format(new Date())); m.put("file", s.name); return m; }
    List<Item> marksOf(Pg p, int i) { return Core.marksOf(s.opts.marks, i, s.pages.size(), p.w, p.h, p.total(), vars()); }

    // ---------------------------------------------------------------- opening
    private static boolean isPdf(byte[] b) { for (int i = 0; i < Math.min(1024, b.length) - 4; i++) if (b[i] == '%' && b[i + 1] == 'P' && b[i + 2] == 'D' && b[i + 3] == 'F' && b[i + 4] == '-') return true; return false; }
    private static boolean isJpg(byte[] b) { return b.length > 2 && (b[0] & 255) == 0xFF && (b[1] & 255) == 0xD8; }
    /** JPEG stays as it is, without its hidden data; the others are drawn again. */
    private static byte[] picture(byte[] b) { boolean jpg = isJpg(b); if (jpg && Core.exif(b).orientation == 1 && b.length < 40_000_000) { var o = new android.graphics.BitmapFactory.Options(); o.inJustDecodeBounds = true; android.graphics.BitmapFactory.decodeByteArray(b, 0, b.length, o); if (o.outWidth > 0 && Droid.open(b, false, 2_000_000) != null) return Core.cleanJpeg(b); } var p = Droid.open(b, true, 40_000_000); if (p == null) throw new PdfFail("damaged"); p = Droid.fit(p, 6000); return Droid.pack(p, !jpg, .93); }
    /** Reads a file and puts its pages at the end. PdfFail "password" when it needs one. Not from the thread of the screen. */
    record Opened(Source src, List<Pg> pages) { }
    Opened read(String name, byte[] raw, String password) throws Exception {
        return Lane.get(heavy.run(() -> {
            var q = new Source(); q.name = name; q.size = raw.length; if (isPdf(raw)) { q.doc = Doc.load(raw, password); q.locked = q.doc.locked; q.old = q.doc.old; } else { q.picture = true; var x = isJpg(raw) ? Core.exif(raw) : new Core.Exif(); q.had = x.gps ? "gps" : x.any || !x.camera().isEmpty() ? "exif" : ""; q.doc = Doc.load(Engine.pictures(List.of(picture(raw))).save()); }
            var list = q.doc.pages(); if (list.isEmpty()) throw new PdfFail("damaged"); q.count = list.size(); q.paper = new Paper(Engine.view(q.doc)); var l = new ArrayList<Pg>(); for (int n = 0; n < list.size(); n++) { var a = q.doc.area(list.get(n).p()); var p = new Pg(); p.n = n; p.r0 = q.doc.turn(list.get(n).p()); p.w = a.w(); p.h = a.h(); l.add(p); } return new Opened(q, l);
        }));
    }
    void put(Opened o) { if (s.pages.size() + o.pages.size() > Core.MAX_PAGES) { heavyClose(o.src.paper); throw new PdfFail("memory"); } int id = src.size(); o.src.tag = TAGS[id % TAGS.length]; src.add(o.src); for (var p : o.pages) p.s = id; s.pages.addAll(o.pages); if (s.name.isEmpty()) s.name = Core.fileName(o.src.name); }
    private void heavyClose(Paper p) { light.run(() -> { p.close(); return null; }); }
    /** What the file says besides its pages. */
    CompletableFuture<Void> look(Source q) { if (q.picture) return CompletableFuture.completedFuture(null); return heavy.run(() -> Engine.inspect(q.doc)).handle((r, e) -> { q.report = r; q.failed = e != null; return null; }); }
    boolean risk() { for (int i : files()) { var r = src.get(i).report; if (r != null && (!r.info.isEmpty() || r.gps > 0 || !r.files.isEmpty() || r.scripts > 0)) return true; } return false; }
    void close() {
        for (var q : src) heavyClose(q.paper); synchronized (copies) { for (var f : copies.values()) f.thenAccept(c -> heavyClose(c.paper)); copies.clear(); } synchronized (blocks) { blocks.clear(); } blocksNow.clear(); src.clear(); assets.clear(); edits.clear(); synchronized (shots) { shots.clear(); room = 0; } s = new State(); sel.clear(); past.clear(); future.clear(); built = null; cur = 0; dirty = false; changed.run();
    }

    // ---------------------------------------------------------------- pages whose text was changed
    private final LinkedHashMap<String, CompletableFuture<Copy>> copies = new LinkedHashMap<>(); private final LinkedHashMap<String, CompletableFuture<Blocks.PageBlocks>> blocks = new LinkedHashMap<>(); final LinkedHashMap<String, Blocks.PageBlocks> blocksNow = new LinkedHashMap<>();
    private List<PageText.TextEdit> editsOf(Pg p) { var l = new ArrayList<PageText.TextEdit>(); for (var k : p.edits) { var e = edits.get(k); if (e != null) l.add(e); } return l; }
    private static <V> CompletableFuture<V> keep(LinkedHashMap<String, CompletableFuture<V>> map, String k, Supplier<CompletableFuture<V>> make) { synchronized (map) { var t = map.get(k); if (t != null && !t.isCompletedExceptionally()) return t; if (map.size() >= 40) map.remove(map.keySet().iterator().next()); t = make.get(); map.put(k, t); return t; } }
    private CompletableFuture<Copy> make(Pg p, List<PageText.TextEdit> l) { var d0 = src.get(p.s).doc; int n = p.n; return heavy.run(() -> { var d = Engine.single(d0, n, l); return new Copy(d, new Paper(Engine.view(d))); }); }
    private CompletableFuture<Copy> copy(Pg p) { var l = editsOf(p); return keep(copies, p.ver(), () -> make(p, l)); }
    /** The paragraphs of a page. */
    CompletableFuture<Blocks.PageBlocks> blocksOf(Pg p) {
        var ver = p.ver(); int n = p.n; return keep(blocks, ver, () -> { if (p.edits.isEmpty()) { var d = src.get(p.s).doc; return heavy.run(() -> Blocks.find(d, d.pages().get(n).p())); } return copy(p).thenCompose(c -> heavy.run(() -> Blocks.find(c.doc, c.doc.pages().get(0).p()))); });
    }
    void known(String ver, Blocks.PageBlocks b) { if (blocksNow.size() > 40) blocksNow.remove(blocksNow.keySet().iterator().next()); blocksNow.put(ver, b); }
    record Edited(PageText.TextEdit edit, Copy copy) { }
    /** Writes the changes on a new copy of the page. Not from the thread of the screen; then the thread of the screen puts it in place. */
    Edited prepare(Pg p, Blocks.PageBlocks data, List<Blocks.Change> list) throws Exception { var e = Blocks.edit(data, list); var l = editsOf(p); l.add(e); try { return new Edited(e, Lane.get(make(p, l))); } catch (Exception x) { throw new PdfFail("edit", String.valueOf(x)); } }
    void apply(Pg p, Edited x) { edits.put(x.edit.id, x.edit); p.edits.add(x.edit.id); synchronized (copies) { copies.put(p.ver(), CompletableFuture.completedFuture(x.copy)); } }

    // ---------------------------------------------------------------- pictures of the pages; the last ones are kept
    private final LinkedHashMap<String, CompletableFuture<Bitmap>> shots = new LinkedHashMap<>(16, .75f, true); private double room;
    CompletableFuture<Bitmap> shot(Pg p, int width) {
        var d = p.dims(); int r = p.total(), n = p.n, h = Math.max(1, (int) Math.round(d[1] / d[0] * width)), turn = Core.turn(r - p.r0) / 90; var paper = src.get(p.s).paper; var key = p.ver() + ":" + r + ":" + width; synchronized (shots) {
            var have = shots.get(key); if (have != null && !have.isCompletedExceptionally()) return have; var t = p.edits.isEmpty() ? light.run(() -> paper.draw(n, width, h, turn)) : copy(p).thenCompose(c -> light.run(() -> c.paper.draw(0, width, h, turn))); shots.put(key, t); room += (double) width * h; var it = shots.entrySet().iterator();
            while (room > 2.6e7 && shots.size() > 1) { var o = it.next(); if (o.getValue() == t) break; int a = Integer.parseInt(o.getKey().substring(o.getKey().lastIndexOf(':') + 1)); var b = o.getValue().getNow(null); room -= b != null ? (double) a * b.getHeight() : (double) a * a; it.remove(); } return t;
        }
    }

    // ---------------------------------------------------------------- words
    Words words(Pg p) throws Exception { if (p.s < 0) return new Words("", List.of()); Doc d; int n; if (!p.edits.isEmpty()) { d = Lane.get(copy(p)).doc; n = 0; } else { d = src.get(p.s).doc; n = p.n; } return Lane.get(heavy.run(() -> words(d, n))); }
    private static double wide(PageText.Glyph g) { return g.body > 0 ? g.body : Math.max(0, g.adv); }
    private static Words words(Doc d, int n) {
        var pg = d.pages().get(n).p(); var a = d.area(pg); var text = new StringBuilder(); var bits = new ArrayList<Bit>(); for (var row : Blocks.words(PageText.read(d, pg).glyphs())) {
            if (!row.g.isEmpty()) { var g0 = row.g.get(0); double c = Math.cos(row.th), q = Math.sin(row.th), s0 = 1e9, h = 0; for (var g : row.g) { s0 = Math.min(s0, g.s); h = Math.max(h, g.st.size); } double px = s0 * c - g0.t * q, py = s0 * q + g0.t * c; var l = new ArrayList<double[]>(); for (int i = 0; i < row.g.size(); i++) { var g = row.g.get(i); l.add(new double[]{row.at.get(i), g.s - s0, g.s + wide(g) - s0}); } bits.add(new Bit(text.length(), row.text, px - a.x(), a.y() + a.h() - py, h, -row.th, l)); } text.append(row.text).append('\n');
        } return new Words(text.toString(), bits);
    }
    record Hunted(int n, TreeSet<Integer> pages, int withText, Map<Pg, List<Item>> boxes) { }
    /** Black boxes over what was looked for: how many and on which pages. */
    Hunted hunt(Collection<String> kinds, String word, Shell.Step step, String saying) throws Exception {
        int n = 0, on = 0; var pages = new TreeSet<Integer>(); var boxes = new LinkedHashMap<Pg, List<Item>>(); for (int i = 0; i < s.pages.size(); i++) {
            step.say(saying, (double) i / s.pages.size()); var p = s.pages.get(i); var w = words(p); if (!Core.blank(w.text)) on++; var mine = new ArrayList<Item>(); boxes.put(p, mine);
            for (var f : Core.find(w.text, kinds, word)) { boolean some = false; for (var b : w.bits) { int from = Math.max(f[0], b.at), to = Math.min(f[1], b.at + b.s.length()); if (from >= to || p.items.size() + mine.size() >= Core.MAX_ITEMS) continue; double x1 = 1e9, x2 = -1e9; for (int k = 0; k < b.letters.size(); k++) { var x = b.letters.get(k); if (x[0] + b.at < to && b.end(k) + b.at > from) { x1 = Math.min(x1, x[1]); x2 = Math.max(x2, x[2]); } } if (x2 < x1) continue; double pad = b.h * .22, mx = (x1 + x2) / 2, my = -b.h * .32, c = Math.cos(b.ang), q = Math.sin(b.ang); var it = new Item("hide").at(b.x + mx * c - my * q, b.y + mx * q + my * c, x2 - x1 + 2 * pad, b.h * 1.36); it.a = Math.toDegrees(b.ang); mine.add(it); some = true; } if (some) { n++; pages.add(i); } }
        } return new Hunted(n, pages, on, boxes);
    }
    private static final Pattern PIECE = Pattern.compile("\\S+");
    record Covered(String id, String text) { }
    /** Words that are in the file but cannot be seen: covered by a box, white on white. */
    List<Covered> covered(Shell.Step step, String saying) throws Exception {
        var res = new ArrayList<Covered>(); for (int i = 0; i < s.pages.size(); i++) {
            step.say(saying, (double) i / s.pages.size()); var p = s.pages.get(i); if (p.s < 0 || p.flat || p.hides()) continue; var bits = words(p).bits; if (bits.isEmpty()) continue; var paper = p.edits.isEmpty() ? src.get(p.s).paper : Lane.get(copy(p)).paper; int at = p.edits.isEmpty() ? p.n : 0, turn = Core.turn(-p.r0) / 90; double k = Math.min(1.6, 2200 / Math.max(p.w, p.h)); int w = (int) Math.ceil(p.w * k), h = (int) Math.ceil(p.h * k);
            var found = Lane.get(light.run(() -> { var bmp = paper.draw(at, w, h, turn); var d = new int[w * h]; bmp.getPixels(d, 0, w, 0, 0, w, h); bmp.recycle(); var hid = new ArrayList<String>(); for (var b : bits) { double c = Math.cos(b.ang), q = Math.sin(b.ang); var m = PIECE.matcher(b.s); while (m.find()) { double x0 = 1e9, x1 = -1e9; for (int j = 0; j < b.letters.size(); j++) { var x = b.letters.get(j); if (x[0] < m.end() && b.end(j) > m.start()) { x0 = Math.min(x0, x[1]); x1 = Math.max(x1, x[2]); } } if (x1 - x0 < 4 || b.h < 4) continue; double lo = 255, hi = 0; int seen = 0;
                for (int u = 0; u <= 60; u++) for (int v = 1; v <= 7; v++) { double lx = x0 + (x1 - x0) * u / 60, ly = -b.h * v / 9.5; int X = (int) Math.round((b.x + lx * c - ly * q) * k), Y = (int) Math.round((b.y + lx * q + ly * c) * k); if (X < 0 || Y < 0 || X >= w || Y >= h) continue; int o = d[Y * w + X]; double l = .3 * (o >> 16 & 255) + .59 * (o >> 8 & 255) + .11 * (o & 255); seen++; lo = Math.min(lo, l); hi = Math.max(hi, l); } if (seen == 0 || hi - lo < 10) hid.add(m.group()); } } return hid; }));
            if (!found.isEmpty()) { var t = String.join(" ", found); res.add(new Covered(p.id, t.length() > 160 ? t.substring(0, 160) : t)); }
        } return res;
    }

    // ---------------------------------------------------------------- making the files. Not from the thread of the screen
    /** The page becomes a picture: what is below the black boxes is not there any more. */
    private byte[] flat(Pg p, int i, boolean bake, double dpi, double q, boolean gray) throws Exception {
        double k = Math.min(dpi / 72, 6000 / Math.max(p.w, p.h)); int w = Math.max(1, (int) Math.round(p.w * k)), h = Math.max(1, (int) Math.round(p.h * k)), turn = Core.turn(-p.r0) / 90, at = p.edits.isEmpty() ? p.n : 0; var paper = p.s < 0 ? null : p.edits.isEmpty() ? src.get(p.s).paper : Lane.get(copy(p)).paper; var l = new ArrayList<Item>(); for (var t : p.items) if (t.t.equals("hide")) l.add(t.copy(false)); if (bake) { for (var t : p.items) if (!t.t.equals("hide") && !t.t.equals("link")) l.add(t.copy(false)); l.addAll(marksOf(p, i)); }
        return Lane.get(light.run(() -> { var back = paper == null ? null : paper.draw(at, w, h, turn); var o = Draw.flat(back, l, assets, p.w, p.h, w, h, gray, q); if (back != null) back.recycle(); return o; }));
    }
    List<Engine.OutFile> make(List<Engine.Group> groups, long max, boolean plain, boolean paper, Shell.Step step) throws Exception {
        var o = s.opts; var job = new Engine.Job(); double dpi = o.flat && o.small ? 130 : 200, q = o.flat && o.small ? .7 : .88; step.onStop = () -> job.stop = true; for (int i = 0; i < s.pages.size(); i++) {
            var p = s.pages.get(i); boolean f = o.flat || p.flat || p.hides(); var j = new Engine.PageJob(p.s, p.n, p.rot, p.w, p.h); for (var x : p.items) j.items.add(x.copy(false)); j.edits = editsOf(p); if (f) { step.say(T("Turning pages into pictures…", "Trasformo le pagine in immagini…"), (double) i / s.pages.size()); j.img = flat(p, i, o.flat, dpi, q, o.flat && o.gray); j.rot = p.total(); if (o.flat) j.items.removeIf(x -> !x.t.equals("link")); } job.pages.add(j);
        }
        var writing = T("Writing the file…", "Scrivo il file…"); step.say(writing, null); var L = o.lock; boolean lay = paper && (!o.paper.isEmpty() || o.up > 1); for (var x : src) job.sources.add(x.doc); for (var a : assets.entrySet()) job.assets.put(a.getKey(), a.getValue().bytes()); job.groups = groups; job.maxBytes = max; job.vars = vars(); var e = job.opts; e.clean = o.clean.copy(); e.flatten = o.flatten; e.marks = o.flat ? null : o.marks.copy(); e.pack = !o.pack.equals("none"); e.shrink = o.pack.equals("medium") ? new Engine.Shrink(150, .72) : o.pack.equals("strong") ? new Engine.Shrink(96, .55) : null; e.layout = lay ? new Engine.Layout(o.up, o.paper.isEmpty() ? "a4" : o.paper, o.margin) : null; e.lock = L.on && !plain ? new Engine.Lock(L.open, "", L.print, L.copy, L.edit) : null;
        job.tell = (what, a, b) -> { if (what.equals("pictures")) step.say(T("Making the pictures lighter…", "Alleggerisco le immagini…"), b > 0 ? (double) a / b : null); else if (what.equals("save") && b > 1) step.say(T("Writing the files…", "Scrivo i file…"), (double) a / b); else step.say(writing, null); }; return Lane.get(heavy.run(() -> Engine.build(job)));
    }
    boolean fresh() { return built != null && Objects.equals(builtKey, s.key()); }
    byte[] whole(Shell.Step step) throws Exception { var k = s.key(); if (built != null && k.equals(builtKey)) return built; var r = make(null, 0, false, true, step).get(0).bytes(); built = r; builtKey = k; return r; }
    long before() { long n = 0; for (int i : files()) n += src.get(i).size; return n; }
    record Out(String name, byte[] data) { }
    interface Sink { void put(Out o) throws Exception; }
    /** Pictures or text of the pages, with what was added and without what was blacked out; one at a time, so that a long document does not fill the memory. */
    int convert(String kind, double dpi, List<Integer> list, String name, Shell.Step step, Sink sink) throws Exception {
        var r = make(null, 0, true, false, step).get(0).bytes(); var doc = Lane.get(heavy.run(() -> Doc.load(r))); int pad = String.valueOf(s.pages.size()).length();
        if (kind.equals("txt")) { var b = new StringBuilder(); for (int i : list) { step.check(); if (b.length() > 0) b.append("\n\n"); b.append(Lane.get(heavy.run(() -> { var x = new StringBuilder(); for (var row : Blocks.words(PageText.read(doc, doc.pages().get(i).p()).glyphs())) x.append(row.text).append('\n'); return x.toString().stripTrailing(); }))); } var t = b.toString().trim(); if (t.isEmpty()) return 0; sink.put(new Out(name + ".txt", t.getBytes(StandardCharsets.UTF_8))); return 1; }
        var paper = Lane.get(heavy.run(() -> new Paper(Engine.view(doc)))); try { for (int k = 0; k < list.size(); k++) { int i = list.get(k); step.say(T("Converting…", "Converto…"), (double) k / list.size()); var d = s.pages.get(i).dims(); double z = Math.min(dpi / 72, 8000 / Math.max(d[0], d[1])); int w = Math.max(1, (int) Math.round(d[0] * z)), h = Math.max(1, (int) Math.round(d[1] * z)); var b = Lane.get(light.run(() -> { var x = paper.draw(i, w, h, 0); var y = Droid.pack(x, kind.equals("png"), .92); x.recycle(); return y; })); sink.put(new Out(name + "-" + String.format(Locale.ROOT, "%0" + pad + "d", i + 1) + "." + kind, b)); } } finally { heavyClose(paper); } return list.size();
    }
}
