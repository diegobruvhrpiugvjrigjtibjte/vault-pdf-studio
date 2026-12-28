import com.vaultsemplice.pdfstudio.core.*;
import com.vaultsemplice.pdfstudio.core.Engine.*;

import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;

/** The engine on a computer, without Android: the same checks of the web edition, with the documents in ../samples. With arguments: rebuilds real documents. */
public final class CoreTest {
    static int bad, good;
    static void ok(boolean x, String what) { if (x) good++; else { bad++; System.out.println("  NO  " + what); } }
    interface Act { void run() throws Exception; }
    static void test(String name, Act f) { int b = bad; try { f.run(); } catch (Throwable e) { bad++; System.out.println("  ERR " + e); for (int i = 0; i < Math.min(6, e.getStackTrace().length); i++) System.out.println("      " + e.getStackTrace()[i]); } System.out.println((bad == b ? "ok   " : "FAIL ") + name); }
    static Path dir; static byte[] file(String n) throws Exception { return Files.readAllBytes(dir.resolve(n)); } static Doc doc(String n) throws Exception { return Doc.load(file(n)); }

    static final class Desk implements Sys {
        public Pixels decode(byte[] b, boolean turn) { try { var i = ImageIO.read(new ByteArrayInputStream(b)); return i == null ? null : read(i); } catch (Exception e) { return null; } }
        static Pixels read(BufferedImage i) { int w = i.getWidth(), h = i.getHeight(); var a = i.getRGB(0, 0, w, h, null, 0, w); var o = new byte[w * h * 4]; for (int k = 0; k < a.length; k++) { o[k * 4] = (byte) (a[k] >> 16); o[k * 4 + 1] = (byte) (a[k] >> 8); o[k * 4 + 2] = (byte) a[k]; o[k * 4 + 3] = (byte) (a[k] >> 24); } return new Pixels(w, h, o); }
        public byte[] jpeg(Pixels p, double q) { try { var i = new BufferedImage(p.w(), p.h(), BufferedImage.TYPE_INT_RGB); for (int k = 0; k < p.w() * p.h(); k++) i.setRGB(k % p.w(), k / p.w(), (p.rgba()[k * 4] & 255) << 16 | (p.rgba()[k * 4 + 1] & 255) << 8 | p.rgba()[k * 4 + 2] & 255); var o = new ByteArrayOutputStream(); var w = ImageIO.getImageWritersByFormatName("jpeg").next(); var s = w.getDefaultWriteParam(); s.setCompressionMode(ImageWriteParam.MODE_EXPLICIT); s.setCompressionQuality((float) q); try (var x = ImageIO.createImageOutputStream(o)) { w.setOutput(x); w.write(null, new IIOImage(i, null, null), s); } return o.toByteArray(); } catch (Exception e) { throw new RuntimeException(e); } }
        public Pixels text(Item it, double k) { var i = new BufferedImage((int) Math.ceil(it.w * k), (int) Math.ceil(it.h * k), BufferedImage.TYPE_INT_ARGB); var g = i.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.scale(k, k); g.setColor(java.awt.Color.decode(it.color)); g.setFont(new Font("SansSerif", 0, 1).deriveFont((float) it.size)); g.drawString(it.text, 0, (float) (it.size * .95)); return read(i); }
    }

    static String plain(byte[] b, String pw) { // everything that is written in the file, without compression
        var d = Doc.load(b, pw); var o = new Bytes.Out(); for (var v : d.objs.values()) { if (v instanceof PdfStream s) { Put.value(o, s.d); var x = d.data(s); if (x != null) o.put(x); } else if (v != null) Put.value(o, v); o.write(10); } Put.value(o, d.trailer); var t = new StringBuilder(Bytes.latin(o.toByteArray()));
        d.every((x, own) -> { for (var q : x.values()) if (d.of(q) instanceof Str s) t.append('\n').append(s.text()); }); for (var p : d.pages()) for (var r : Blocks.words(PageText.read(d, p.p()).glyphs())) t.append('\n').append(r.text); return t.toString();
    }
    static String plain(byte[] b) { return plain(b, ""); }
    static boolean has(String t, String s) { return t.contains(s) || t.toLowerCase().contains(Bytes.hex(Bytes.latin(s))); }
    static void yes(String t, String... l) { for (var s : l) ok(has(t, s), "missing " + s); } static void not(String t, String... l) { for (var s : l) ok(!has(t, s), "still there: " + s); }
    static PageJob pg(int s, int n, int rot, double w, double h) { return new PageJob(s, n, rot, w, h); } static PageJob pg(int s, int n) { return pg(s, n, 0, 300, 400); }
    static List<OutFile> run(List<Doc> src, List<PageJob> p, Consumer<Job> more) { var j = new Job(); j.sources = src; j.pages = p; if (more != null) more.accept(j); return Engine.build(j); }
    static byte[] one(List<Doc> src, List<PageJob> p, Consumer<Job> more) { return run(src, p, more).get(0).bytes(); }
    static byte[] one(List<Doc> src, List<PageJob> p) { return one(src, p, null); }
    static List<PageJob> all(int n) { var o = new ArrayList<PageJob>(); for (int i = 0; i < n; i++) o.add(pg(0, i)); return o; }
    static Blocks.PageBlocks look(Doc d) { return Blocks.find(d, d.pages().get(0).p()); }
    static void code(String code, String what, Act f) throws Exception { try { f.run(); ok(false, what); } catch (PdfFail e) { ok(e.code.equals(code), what + " " + e.code); } }
    static void found(String s, String k, String... w) { var r = new ArrayList<String>(); for (var x : Core.find(s, List.of(k), null)) r.add(s.substring(x[0], x[1])); ok(r.equals(List.of(w)), k + ": " + r); }

    public static void main(String[] args) throws Exception {
        Engine.sys = new Desk(); if (args.length > 1) { for (int i = 1; i < args.length; i++) real(Path.of(args[i]), Path.of(args[0])); return; } dir = Path.of(args.length == 1 ? args[0] : "../samples");
        test("page ranges", () -> { ok(Core.ranges("1-3, 5; 8-", 9).toString().equals("[[0, 1, 2], [4], [7, 8]]"), "list"); ok(Core.ranges("3-1", 3).toString().equals("[[2, 1, 0]]"), "reverse"); for (var s : new String[]{"", "0", "10", "1-10", "a", "1--2", "-"}) ok(Core.ranges(s, 9) == null, "refused " + s); ok(Core.spell(List.of(4, 0, 1, 2, 7)).equals("1-3, 5, 8"), "spell"); });
        test("points go to the rotated page and back", () -> { for (int r = 0; r < 360; r += 90) { var v = Core.toView(10, 20, r, 300, 400); ok(Arrays.equals(Core.fromView(v[0], v[1], r, 300, 400), new double[]{10, 20}), "turn " + r); } });
        test("merge, order, rotation, blank page, same page twice", () -> {
            var b = one(List.of(doc("three.pdf"), doc("two.pdf")), List.of(pg(1, 1), pg(0, 2, 90, 300, 400), pg(-1, 0, 0, 200, 100), pg(0, 0), pg(0, 0))); var d = Doc.load(b); var s = new StringBuilder(); for (var p : d.pages()) s.append(Math.round(d.area(p.p()).w())).append('x').append(Math.round(d.area(p.p()).h())).append('/').append(d.turn(p.p())).append(' '); ok(s.toString().equals("300x400/0 300x400/90 200x100/0 300x400/0 300x400/0 "), "sizes " + s); var t = plain(b); yes(t, "BBB2", "PAGE3", "PAGE1"); not(t, "PAGE2", "BBB1");
        });
        test("removed pages leave nothing behind: text, fields, bookmarks", () -> { var s = List.of(doc("form.pdf")); var t = plain(one(s, List.of(pg(0, 0), pg(0, 2)))); yes(t, "PAGE1", "PAGE3", "VALUE1", "VALUE3"); not(t, "PAGE2", "VALUE2", "field2", "BOOKMARK2"); t = plain(one(s, all(3))); yes(t, "BOOKMARK2", "VALUE2", "field2"); });
        test("two documents with the same form: every field keeps its own value", () -> { var d = Doc.load(one(List.of(doc("form.pdf"), doc("form.pdf")), List.of(pg(0, 0), pg(1, 0), pg(1, 0)))); var l = new ArrayList<String>(); for (var x : d.arr(d.sub(d.root(), "AcroForm"), "Fields")) l.add(d.text(d.d(x), "T")); ok(l.equals(List.of("field1", "field1+2")), "names " + l); });
        test("metadata, scripts, attachments, comments and links", () -> {
            var s = doc("hidden.pdf"); var r = Engine.inspect(s); ok("Mario Rossi".equals(r.info.get("Author")) && r.authors.equals(List.of("Luigi Autore")) && r.files.equals(List.of("nota-riservata.txt")) && r.scripts >= 2 && r.links.equals(List.of("https://tracker.example/x")) && r.xmp.toString().contains("TOOLXMP") && r.comments == 1, "seen"); var a = one(List.of(s), all(2)); var t = plain(a);
            not(t, "Mario Rossi", "Titolo segreto", "Programma X", "TOOLXMP", "SCRIPT", "ATTACHED", "nota-riservata", "ID-NOTA", "Luigi", "D:20260101", "pdf-lib"); yes(t, "COMMENTO", "tracker.example", "PAGE2"); var z = Engine.inspect(Doc.load(a)); ok(z.info.size() + z.xmp.size() + z.files.size() + z.scripts + z.actions == 0, "clean");
            not(plain(one(List.of(s), all(2), j -> { j.opts.clean.comments = j.opts.clean.links = true; })), "COMMENTO", "Luigi", "tracker.example"); yes(plain(one(List.of(s), all(2), j -> j.opts.clean = Clean.none())), "Mario Rossi", "nota-riservata", "ATTACHED"); not(plain(one(List.of(s, doc("two.pdf")), List.of(pg(0, 0), pg(1, 0)))), "Luigi", "Mario Rossi");
        });
        test("password: AES-256, refused without it, restrictions", () -> {
            var pw = "pàss wörd è lunga"; for (var k : new Lock[]{new Lock(pw, "", false, false, false), new Lock(pw, "", true, true, true)}) { var b = one(List.of(doc("three.pdf")), all(3), j -> j.opts.lock = k); var raw = Bytes.latin(b); ok(raw.contains("/AESV3") && !has(raw, "PAGE"), "encrypted"); for (var w : new String[]{"", "no"}) code("password", "opened with " + w, () -> Doc.load(b, w)); ok(Doc.load(b, pw).locked, "locked"); yes(plain(b, pw), "PAGE2"); Files.write(Path.of(System.getProperty("java.io.tmpdir"), "vps-java-lock" + k.print() + ".pdf"), b); }
            code("damaged", "junk", () -> Doc.load(Bytes.latin("not a pdf")));
        });
        test("texts, marks and pages turned", () -> {
            var l = all(3); for (int n = 0; n < 3; n++) { l.get(n).rot = n * 90; var a = new Item("text").at(150, 200, 200, 48); a.text = "Città è\nROW"; a.a = -n * 90; a.size = 20; a.color = "#112233"; a.align = "center"; var c = new Item("rect").at(50, 50, 40, 10); c.color = "#ff0000"; l.get(n).items = List.of(a, new Item("mark").at(50, 50, 40, 10), c); }
            var t = plain(one(List.of(doc("three.pdf")), l, j -> { var m = j.opts.marks = new Marks(); m.num = m.head = m.water = true; m.numStyle = "of"; m.from = 2; m.headText = "Atto {n}/{N} {file}"; m.headPos = "tr"; m.waterText = "Copia per Rossi"; j.vars.put("file", "contratto"); })); yes(t, "ROW", "1 / 2", "2 / 2", "Atto 3/3 contratto", "Copia per Rossi", "Città è"); not(t, "3 / 3");
        });
        test("split: groups, size limit, layout", () -> {
            var s = List.of(doc("five.pdf")); var r = run(s, all(5), j -> j.groups = List.of(new Group("a", List.of(0, 1)), new Group("b", List.of(4)))); ok(r.size() == 2 && r.get(0).name().equals("a"), "names"); not(plain(r.get(0).bytes()), "PAGE5"); yes(plain(r.get(1).bytes()), "PAGE5"); double size = r.get(1).bytes().length; var m = run(s, all(5), j -> j.maxBytes = (long) (size * 2.4)); var pages = new ArrayList<Integer>(); boolean fits = true; for (var f : m) { pages.addAll(f.pages()); fits &= f.bytes().length <= size * 2.4; } ok(m.size() >= 2 && m.size() < 5 && fits && pages.equals(List.of(0, 1, 2, 3, 4)), "size limit " + m.size());
            var u = one(s, all(5), j -> j.opts.layout = new Layout(4, "a4", 0)); ok(Doc.load(u).pages().size() == 2, "4 up"); yes(plain(u), "PAGE1", "PAGE5"); var d = Doc.load(one(s, all(5), j -> j.opts.layout = new Layout(2, "a4", 0))); var a = d.area(d.pages().get(0).p()); ok(d.pages().size() == 3 && a.w() > a.h(), "2 up");
        });
        test("forms become plain page content", () -> { var t = plain(one(List.of(doc("form.pdf")), all(1), j -> j.opts.flatten = true)); yes(t, "VALUE1"); not(t, "/Widget", "/AcroForm"); });
        test("older versions and damaged files", () -> { var d = doc("updated.pdf"); ok(d.old == 1, "old " + d.old); ok(Doc.load(one(List.of(d), all(1))).old == 0, "gone"); ok(doc("broken.pdf").pages().size() == 3, "repaired"); });
        test("pictures: made lighter, one page each, not readable letters", () -> {
            var s = List.of(doc("photo.pdf")); var l = List.of(pg(0, 0, 0, 595, 842)); long a = one(s, l).length, b = one(s, l, j -> j.opts.shrink = new Shrink(96, .55)).length; ok(b < a / 4, a + " -> " + b); var p = Engine.pictures(List.of(file("photo.png"))); var r = p.area(p.pages().get(0).p()); ok(r.w() == 480 && r.h() == 360, "" + r);
            for (var x : Map.of("Città “prova” € è", false, "Letto ✓", true, "Привет", true, "日本", true).entrySet()) { var q = pg(0, 0); var i = new Item().at(100, 100, 90, 14); i.text = x.getKey(); q.items = List.of(i); ok(has(plain(one(List.of(doc("three.pdf")), List.of(q))), "/SMask") == x.getValue(), x.getKey()); }
        });
        test("personal data in a text", () -> {
            found("scrivi a anna.rossi@posta.it, grazie", "email", "anna.rossi@posta.it"); found("IBAN IT60 X054 2811 1010 0000 0123 456 intestato", "iban", "IT60 X054 2811 1010 0000 0123 456"); found("IBAN IT61 X054 2811 1010 0000 0123 456", "iban"); found("CF RSSMRA85T10A562S.", "cf", "RSSMRA85T10A562S"); found("carta 4111 1111 1111 1111 ok", "card", "4111 1111 1111 1111"); found("tel. +39 333 123 4567 o 06 1234567", "phone", "+39 333 123 4567", "06 1234567"); found("nato il 10/12/1985", "date", "10/12/1985"); var w = Core.find("Mario e mario", List.of(), "MARIO"); ok(w.size() == 2 && w.get(1)[0] == 8, "word");
        });
        test("text: paragraphs are found, changed with the same font and really taken out", () -> {
            var s = doc("letter.pdf"); var a = look(Engine.single(s, 0, List.of())); ok(a.list.size() == 2, "blocks " + a.list.size()); var b = a.list.get(1); ok(b.lines.size() == 3 && b.styles.get(0).f.fam.equals("serif"), "lines"); var w = Blocks.swap(b, "mario finto", "Luisa Nuova Dal Nome Lungo", true, false); ok(w.n() == 2, "found"); var c = Blocks.rewrite(b, w.runs(), null); boolean own = true; for (var x : c.puts) own &= x.font instanceof Integer; ok(c.other.size() + c.none.size() == 0 && own, "same font"); var e = Blocks.edit(a, List.of(c)); var z = look(Engine.single(s, 0, List.of(e))); ok(z.list.get(1).text.contains("Luisa Nuova Dal Nome Lungo asked"), z.list.get(1).text); ok(z.list.get(1).right <= b.limit + 3 && z.list.get(0).text.equals("Heading"), "margins");
            var q = pg(0, 0, 0, 500, 400); q.edits = List.of(e); var f = one(List.of(s), List.of(q)); not(plain(f), "Mario", "Finto"); ok(look(Doc.load(f)).list.get(1).text.contains("Luisa"), "after saving");
        });
        test("text: a second change, moving and deleting", () -> {
            var s = doc("letter.pdf"); var a = look(Engine.single(s, 0, List.of())); var e1 = Blocks.edit(a, List.of(Blocks.shift(a.list.get(0), 30, -200))); var b = look(Engine.single(s, 0, List.of(e1))); var h = b.list.get(0).text.equals("Heading") ? b.list.get(0) : b.list.get(1); var x = b.list.get(0) == h ? b.list.get(1) : b.list.get(0); ok(Math.abs(h.lines.get(0).s0 - a.list.get(0).lines.get(0).s0 - 30) < 0.1 && Math.abs(h.lines.get(0).t - 140) < 0.1, "moved"); var e2 = Blocks.edit(b, List.of(Blocks.gone(x))); var z = look(Engine.single(s, 0, List.of(e1, e2))).list; ok(z.size() == 1 && z.get(0).text.equals("Heading"), "deleted"); ok(Blocks.rewrite(h, h.runs(), null) == null, "nothing written, nothing changed"); e1.total = 99; code("edit", "wrong page", () -> Engine.single(s, 0, List.of(e1)));
        });
        test("text: letters that no font has are reported", () -> { var a = look(doc("letter.pdf")); ok(Blocks.rewrite(a.list.get(0), List.of(new Blocks.Run(0, "Heading 漢 ok")), null).none.equals(Set.of("漢")), "none"); });
        test("drawings and links; dangerous addresses are refused", () -> {
            ok(Core.link("vaultsemplice.com/qr").equals("https://vaultsemplice.com/qr") && Core.link("a@b.it").equals("mailto:a@b.it") && Core.link("+39 000 111 222").equals("tel:+39000111222"), "good"); for (var s : new String[]{"javascript:alert(1)", "file:///c:/x", "data:text/html,x", "", "abc"}) ok(Core.link(s).isEmpty(), s);
            var l = new ArrayList<Item>(); for (var t : new String[]{"line", "arrow", "oval", "rect", "pen", "link", "link"}) { var i = new Item(t).at(100, 100, 80, 40); i.color = "#d11a2a"; l.add(i); } l.get(4).pts = List.of(new double[]{-.5, -.5}, new double[]{0, .5}, new double[]{.5, 0}); l.get(5).url = "example.com/a(b)"; l.get(6).url = "javascript:alert(1)"; var p = pg(0, 0); p.items = l; var t = plain(one(List.of(doc("three.pdf")), List.of(p))); yes(t, "https://example.com/a%28b%29"); not(t, "javascript");
        });
        System.out.println("\n" + good + " checks ok, " + bad + " not"); System.exit(bad == 0 ? 0 : 1);
    }

    /** Writes three files for every document: rebuilt; with every paragraph taken away and written again; the fonts made from it. */
    static void real(Path f, Path to) throws Exception {
        var name = f.getFileName().toString().replaceAll("\\.pdf$", ""); long w = System.nanoTime(); try {
            var d = Doc.load(Files.readAllBytes(f)); int n = d.pages().size(), blocks = 0, chars = 0, fonts = 0, made = 0; var j = new Job(); j.sources = List.of(d); for (int i = 0; i < n; i++) j.pages.add(pg(0, i)); j.opts.clean = Clean.none(); Files.write(to.resolve(name + ".1.pdf"), Engine.build(j).get(0).bytes()); long t1 = System.nanoTime();
            var seen = new HashSet<PdfFont>(); for (int i = 0; i < Math.min(n, 40); i++) { var l = Blocks.find(d, d.pages().get(i).p()); var c = new ArrayList<Blocks.Change>(); for (var b : l.list) { blocks++; chars += b.text.length(); if (!b.locked) c.add(Blocks.shift(b, 0, 0)); for (var s : b.styles) if (seen.add(s.f)) { fonts++; if (FontFile.make(s.f, "Test") != null) made++; } } j.pages.get(i).edits = List.of(Blocks.edit(l, c)); }
            Files.write(to.resolve(name + ".2.pdf"), Engine.build(j).get(0).bytes()); System.out.printf("%s: %d pages, %d blocks, %d letters, fonts %d/%d, %d + %d ms%n", name, n, blocks, chars, made, fonts, (t1 - w) / 1000000, (System.nanoTime() - t1) / 1000000);
        } catch (Throwable e) { System.out.println(name + ": " + e); e.printStackTrace(System.out); }
    }
}
