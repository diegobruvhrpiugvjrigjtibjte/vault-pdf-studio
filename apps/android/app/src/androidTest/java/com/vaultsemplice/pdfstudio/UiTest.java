package com.vaultsemplice.pdfstudio;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import com.vaultsemplice.kit.Files;
import com.vaultsemplice.kit.Shell;
import com.vaultsemplice.pdfstudio.core.Blocks;
import com.vaultsemplice.pdfstudio.core.Core;
import com.vaultsemplice.pdfstudio.core.Doc;
import com.vaultsemplice.pdfstudio.core.Engine;
import com.vaultsemplice.pdfstudio.core.Item;
import com.vaultsemplice.pdfstudio.core.PdfFail;
import com.vaultsemplice.pdfstudio.core.Pixels;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayDeque;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** The app is used as a person would, with real touches, and what does not work is written down. adb shell am instrument -w com.vaultsemplice.pdfstudio.test/com.vaultsemplice.pdfstudio.UiTest */
public final class UiTest extends Instrumentation {
    private static final Uri DIR = Uri.parse("content://test.pdfstudio.folder"); private MainActivity a; private final StringBuilder log = new StringBuilder(); private int bad; private File shots; private String only = "", mark = "";
    @Override public void onCreate(Bundle b) { super.onCreate(b); if (b != null) { only = b.getString("only", ""); mark = b.getString("mark", ""); } start(); }
    private void note(String s) { log.append(s).append('\n'); var b = new Bundle(); b.putString("stream", s + "\n"); sendStatus(0, b); } private void ok(boolean x, String s) { if (!x) { bad++; snap("bad-" + bad); } note((x ? "ok    " : "NO    ") + s); }
    @Override public void onStart() {
        super.onStart(); shots = new File(getTargetContext().getExternalFilesDir(null), "shots"); shots.mkdirs(); try { if (only.isEmpty()) all(); else if (only.equals("real")) real(); else look(); } catch (Throwable e) { bad++; snap("crash"); note("CRASH " + android.util.Log.getStackTraceString(e)); } var r = new Bundle(); r.putString("stream", bad == 0 ? "PASS\n" : "FAIL " + bad + "\n"); finish(Activity.RESULT_OK, r);
    }

    // ---------------------------------------------------------------- hands and eyes
    private void on(Runnable r) { var e = new Throwable[1]; runOnMainSync(() -> { try { r.run(); } catch (Throwable x) { e[0] = x; } }); if (e[0] != null) throw new IllegalStateException(e[0]); } private <T> T of(Supplier<T> f) { var o = new Object[1]; on(() -> o[0] = f.get()); @SuppressWarnings("unchecked") var t = (T) o[0]; return t; }
    private void idle(int ms) { SystemClock.sleep(ms); waitForIdleSync(); } private void until(BooleanSupplier f, String what, int s) { long t = SystemClock.uptimeMillis(); while (!of(f::getAsBoolean)) { if (SystemClock.uptimeMillis() - t > s * 1000L) throw new IllegalStateException("waited too long: " + what); SystemClock.sleep(50); } }
    private void quiet() { idle(80); until(() -> !a.busyLoading() && !a.opening() && !a.settling() && (!a.single() || a.sheet.ready()), "loading", 30); idle(80); }
    private void snap(String n) { try { idle(120); var b = getUiAutomation().takeScreenshot(); if (b == null) return; try (var o = new FileOutputStream(new File(shots, mark + n + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 90, o); } } catch (Exception e) { note("no picture: " + e); } }
    private static View seek(View v, String id) { if (v.getVisibility() != View.VISIBLE) return null; if (v instanceof ViewGroup g) for (int i = g.getChildCount() - 1; i >= 0; i--) { var r = seek(g.getChildAt(i), id); if (r != null) return r; } return id.equals(v.getTag()) ? v : null; }
    private View find(String id) { return of(() -> seek(a.getWindow().getDecorView(), id)); }
    private void event(long t0, int what, float x, float y) { var e = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), what, x, y, 0); e.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN); sendPointerSync(e); e.recycle(); } private void tap(float x, float y) { long t = SystemClock.uptimeMillis(); event(t, MotionEvent.ACTION_DOWN, x, y); SystemClock.sleep(35); event(t, MotionEvent.ACTION_UP, x, y); idle(120); }
    private void pull(int hold, float... p) { long t = SystemClock.uptimeMillis(); event(t, MotionEvent.ACTION_DOWN, p[0], p[1]); SystemClock.sleep(hold); for (int i = 2; i < p.length; i += 2) for (int k = 1; k <= 8; k++) { event(t, MotionEvent.ACTION_MOVE, p[i - 2] + (p[i] - p[i - 2]) * k / 8, p[i - 1] + (p[i + 1] - p[i - 1]) * k / 8); SystemClock.sleep(12); } event(t, MotionEvent.ACTION_UP, p[p.length - 2], p[p.length - 1]); idle(200); }
    private void hit(String id) {
        if (of(() -> a.keyboard)) { on(a::hideKeys); until(() -> !a.keyboard, "keyboard down", 8); idle(250); } var v = find(id); if (v == null) { ok(false, "no button " + id); return; } if (of(() -> !v.isEnabled())) { ok(false, id + " is off"); return; } on(() -> v.requestRectangleOnScreen(new Rect(0, 0, v.getWidth(), v.getHeight()), true)); idle(100); var r = new Rect(); if (!of(() -> v.getGlobalVisibleRect(r)) || of(() -> r.height() < Math.min(v.getHeight(), 30))) { ok(false, id + " cannot be reached " + r); return; } tap(r.exactCenterX(), r.exactCenterY()); idle(130);
    }
    private void type(String id, String s) { if (find(id) instanceof EditText t) { on(() -> t.setText(s)); idle(80); } else ok(false, "no field " + id); } private boolean asking() { return of(a::asking); } private void free(String what) { idle(150); until(() -> !a.asking(), what, 60); quiet(); }
    private float[] cell(int i) { return of(() -> { var q = a.grid.spot(i); var o = new int[2]; a.grid.getLocationOnScreen(o); return new float[]{q[0] + o[0], q[1] + o[1]}; }); }
    /** From the units of the page to the screen. */
    private float[] at(double x, double y) { return of(() -> { var q = a.sheet.spot(x, y); var o = new int[2]; a.sheet.getLocationOnScreen(o); return new float[]{q[0] + o[0], q[1] + o[1]}; }); } private void draw(double... p) { var o = new float[p.length]; for (int i = 0; i < p.length; i += 2) { var q = at(p[i], p[i + 1]); o[i] = q[0]; o[i + 1] = q[1]; } pull(20, o); }
    private void tool(String k) { if (of(() -> a.tool.equals(k))) { if (!of(() -> a.panelOpen() || a.big())) hit("tool-" + k); } else hit("tool-" + k); quiet(); idle(150); } private void down() { on(() -> a.openPanel(false)); idle(200); quiet(); }

    // ---------------------------------------------------------------- files
    private static Uri tree(String d) { return DocumentsContract.buildDocumentUriUsingTree(DocumentsContract.buildTreeDocumentUri("test.pdfstudio.folder", d), d); } private static Uri uri(String d, String n) { return DocumentsContract.buildDocumentUriUsingTree(tree(d), d + "/" + n); }
    private void put(String n, byte[] b) throws Exception { try (var o = getTargetContext().getContentResolver().openOutputStream(uri("in", n), "wt")) { o.write(b); } } private byte[] get(Uri u) throws Exception { return Files.read(getTargetContext(), u, 1L << 28); } private String[] list(String d) { return getTargetContext().getContentResolver().call(DIR, "list", d, null).getStringArray("l"); }
    private void answer(Uri... l) { on(() -> Shell.answers.add(List.of(l))); }
    private static String textOf(byte[] b, String pw) { var d = Doc.load(b, pw); var o = new StringBuilder(); for (var p : d.pages()) for (var x : Blocks.find(d, p.p()).list) { for (var r : x.runs()) o.append(r.text()); o.append('\n'); } return o.toString(); }
    private static String words(Blocks.Block b) { var o = new StringBuilder(); for (var r : b.runs()) o.append(r.text()); return o.toString(); }
    private void begin() throws Exception {
        Shell.answers = new ArrayDeque<>(); getTargetContext().getContentResolver().call(DIR, "wipe", null, null); Engine.sys = new Droid(); a = (MainActivity) startActivitySync(new Intent(getTargetContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); idle(500);
        var j = new Engine.Job(); for (int i = 0; i < 4; i++) { var p = new Engine.PageJob(-1, 0, 0, 595.28, 841.89); p.items.add(text("PAGE " + (i + 1), 30, 200, 760, 160, 36)); p.items.add(text("The customer Mario Finto wrote to mario.finto@example.com", 13, 297, 600, 380, 18)); var r = new Item("rect").at(300, 300, 300, 160); r.color = "#1f5eff"; r.line = 3; p.items.add(r); j.pages.add(p); } var made = Engine.build(j).get(0).bytes(); put("contract.pdf", made); put("second.pdf", made);
        var px = new byte[300 * 200 * 4]; for (int i = 0; i < 300 * 200; i++) { px[i * 4] = (byte) (i % 300 * 255 / 300); px[i * 4 + 1] = (byte) (i / 300); px[i * 4 + 2] = (byte) 150; px[i * 4 + 3] = -1; } var o = new ByteArrayOutputStream(); Droid.show(new Pixels(300, 200, px)).compress(Bitmap.CompressFormat.PNG, 100, o); put("photo.png", o.toByteArray()); put("bad.pdf", "nothing here".getBytes());
    }
    private static Item text(String s, double size, double x, double y, double w, double h) { var i = new Item("text").at(x, y, w, h); i.text = s; i.size = size; return i; }
    private int pages() { return of(() -> a.S.s.pages.size()); } private Session.Pg page(int i) { return a.S.s.pages.get(i); }

    // ---------------------------------------------------------------- every tool
    private void all() throws Exception {
        begin(); if (find("lang-en") != null) hit("lang-en"); snap("00-start"); answer(uri("in", "contract.pdf"), uri("in", "second.pdf")); hit("open"); quiet(); idle(700); ok(pages() == 8, "two files opened, " + pages() + " pages"); ok(!of(() -> a.S.dirty), "just opened: nothing to save"); snap("01-pages");
        var c = cell(1); tap(c[0], c[1]); idle(300); ok(of(() -> a.S.sel.size()) == 1 && of(() -> a.S.sel.contains(page(1).id)), "a tap chooses a page"); snap("01-chosen"); if (find("pill-cw") != null) hit("pill-cw"); else hit("do-cw"); ok(of(() -> page(1).rot) == 90, "rotate"); tool("pages"); snap("01-panel"); hit("do-dup"); ok(pages() == 9, "duplicate"); hit("do-del"); ok(pages() == 8, "delete"); hit("undo"); ok(pages() == 9, "undo"); hit("redo"); ok(pages() == 8, "redo"); for (int i = 0; i < 3; i++) hit("undo"); ok(pages() == 8 && of(() -> page(1).rot) == 0, "undone"); hit("do-weave"); ok(of(() -> page(0).s != page(1).s), "alternate"); hit("undo");
        type("range", "2-3"); hit("range-go"); ok(of(() -> a.S.sel.size()) == 2, "range"); hit("do-reverse"); ok(of(() -> page(1).n) == 2, "reverse the chosen ones"); hit("undo"); type("range", "1-99"); hit("range-go"); ok(of(() -> a.lastToast).contains("8"), "wrong range explained"); hit("do-blank"); ok(pages() == 9, "blank page"); hit("undo"); answer(uri("in", "bad.pdf")); hit("add"); quiet(); ok(of(() -> a.lastToast).startsWith("bad.pdf"), "damaged file: " + a.lastToast); answer(uri("in", "photo.png")); hit("add"); quiet(); ok(pages() == 9, "picture as a page"); hit("undo");
        down(); on(() -> { a.act("none"); a.grid.show(0); }); idle(700); var id = of(() -> page(0).id); var p0 = cell(0); var p1 = cell(1); float dx = p1[0] - p0[0]; pull(700, p0[0], p0[1], p0[0] + dx * .5f, p0[1] + 8, p1[0] + dx * .35f, p1[1]); idle(500); ok(of(() -> page(1).id.equals(id)), "a page dragged after the next one: now " + of(() -> a.S.indexOf(id))); hit("undo"); pull(800, p0[0], p0[1]); idle(300); ok(asking(), "a long press opens the menu"); snap("01-menu"); if (asking()) { sendKeyDownUpSync(KeyEvent.KEYCODE_BACK); idle(200); } on(() -> a.act("none"));

        tool("split"); for (var how : new String[]{"every", "each"}) { int files = how.equals("each") ? 8 : 4; hit("split-" + how); snap("02-split-" + how); answer(tree(how)); hit("split-go"); free(how); until(() -> list(how).length >= files, "split files", 20); int right = 0; for (var n : list(how)) if (Doc.load(get(uri(how, n)), "").pages().size() == 8 / files) right++; ok(right == files && list(how).length == files, "split " + how + ": " + String.join(", ", list(how))); }

        on(() -> { a.S.sel.clear(); a.S.cur = 0; }); tool("edit"); until(() -> a.sheet.words() != null, "blocks", 20); idle(400); snap("03-edit"); down(); int i = of(() -> { var l = a.sheet.words().list; for (int k = 0; k < l.size(); k++) if (words(l.get(k)).contains("customer")) return k; return -1; }); ok(i >= 0, "paragraph found among " + of(() -> { var o = new StringBuilder(); for (var b : a.sheet.words().list) o.append(words(b)).append(" | "); return o.toString(); })); var bx = of(() -> a.sheet.words().list.get(i).box); var q = at(bx.x(), bx.y()); tap(q[0], q[1]); idle(900); ok(of(() -> a.sheet.ed != null), "a tap opens the text"); if (of(() -> a.sheet.ed == null)) { on(() -> a.sheet.editText(i, Double.NaN, 0)); idle(500); } snap("04-writing");
        on(() -> { var t = a.sheet.ed.t.getText(); int k = t.toString().indexOf("Mario Finto"); t.replace(k, k + 11, "Anna Prova"); }); idle(300); on(() -> a.sheet.finish(true, false)); quiet(); idle(400); ok(of(() -> page(0).edits.size()) == 1, "text changed"); on(a::hideKeys); idle(400); snap("05-changed");
        tool("edit"); hit("mode-rect"); down(); snap("05-mode"); draw(100, 300, 140, 340, 230, 390); ok(of(() -> page(0).items.stream().anyMatch(x -> x.t.equals("rect"))), "a frame drawn with a finger"); tool("edit"); snap("05-frame"); hit("mode-pen"); down(); draw(80, 420, 120, 400, 160, 440, 200, 410); ok(of(() -> page(0).items.stream().anyMatch(x -> x.t.equals("pen"))), "pen"); on(() -> { a.sheet.mode = "select"; a.sheet.itemId = null; a.sheet.refresh(); a.panel(); });
        tool("edit"); hit("do-today"); ok(of(() -> a.sheet.it() != null && a.sheet.it().t.equals("text")), "today's date"); tool("edit"); type("i-text", "Milan, today\nsecond line"); ok(of(() -> a.sheet.it().text.contains("\n")), "text of two lines"); snap("06-item"); hit("do-idup"); hit("do-idel"); on(() -> { a.sheet.itemId = null; a.sheet.refresh(); a.panel(); }); tool("edit"); answer(uri("in", "photo.png")); hit("do-addpic"); quiet(); ok(of(() -> a.sheet.it() != null && a.sheet.it().t.equals("image")), "picture added"); down(); var it = of(() -> a.sheet.it()); double ix = it.x, iy = it.y; draw(ix, iy, ix + 60, iy + 80); ok(of(() -> Math.abs(it.x - ix - 60) < 3 && Math.abs(it.y - iy - 80) < 3), "picture moved: " + (it.x - ix) + " " + (it.y - iy));
        on(() -> a.act("sign")); idle(300); ok(asking(), "signature window"); var pad = find("sg-pad"); if (pad != null) { var r = new Rect(); on(() -> pad.getGlobalVisibleRect(r)); float w = r.width(), h = r.height(); pull(20, r.left + w * .15f, r.top + h * .6f, r.left + w * .3f, r.top + h * .25f, r.left + w * .45f, r.top + h * .75f, r.left + w * .65f, r.top + h * .4f, r.left + w * .85f, r.top + h * .6f); snap("08-signed"); int n = of(() -> page(0).items.size()); hit("main"); idle(300); ok(of(() -> page(0).items.size()) == n + 1 && !asking(), "signature on the page"); } snap("09-with-signature"); on(() -> { a.sheet.itemId = null; a.sheet.refresh(); a.panel(); });
        tool("edit"); type("swp-find", "customer"); type("swp-by", "client"); hit("swp-go"); idle(300); free("replace"); ok(of(() -> a.S.s.pages.stream().allMatch(p -> !p.edits.isEmpty())), "replaced on every page: " + a.lastToast);

        tool("marks"); hit("sw-water"); type("w-text", "Copy for BANK only, {date}"); hit("sw-num"); hit("sw-head"); type("h-text", "{file}"); idle(600); snap("10-marks"); ok(of(() -> a.S.s.opts.marks.water && a.S.s.opts.marks.num && a.S.s.opts.marks.head), "marks"); hit("n-pos-br"); ok(of(() -> a.S.s.opts.marks.numPos.equals("br")), "place of the number"); down(); snap("10-page");
        tool("hide"); type("hunt-word", "Anna"); hit("hunt-go"); idle(200); free("hunt"); int hid = of(() -> a.S.s.pages.stream().mapToInt(p -> (int) p.items.stream().filter(x -> x.t.equals("hide")).count()).sum()); ok(hid == 9, "found to black out: " + hid); snap("11-hide"); down(); snap("11-page"); tool("clean"); idle(300); snap("12-clean"); hit("do-covered"); idle(200); free("covered"); snap("12-covered"); tool("lock"); hit("sw-lock"); hit("do-newpw"); var pw = of(() -> a.S.s.opts.lock.open); ok(pw.length() == 23 && Panels.strength(pw) == 4, "password made"); snap("13-lock"); hit("sw-lock"); ok(!of(() -> a.S.s.opts.lock.on), "lock off");
        tool("pack"); hit("do-weigh"); idle(200); free("weight"); ok(find("weight") != null, "weight shown"); snap("14-pack"); tool("turn"); snap("15-turn"); on(() -> { a.S.sel.add(page(0).id); a.S.sel.add(page(1).id); a.panel(); }); answer(tree("im")); hit("do-convert"); idle(300); free("pictures"); ok(list("im").length == 2, "two pictures: " + String.join(", ", list("im"))); answer(uri("im", "words.txt")); hit("do-text"); idle(200); free("text"); until(() -> list("im").length == 3, "text file", 20); idle(300); var tx = new String(get(uri("im", "words.txt"))); ok(tx.contains("Milan") && !tx.contains("mario.finto") && !tx.contains("Anna"), "text without what is blacked out"); tool("sheet"); snap("16-sheet");

        tool("lock"); hit("sw-lock"); hit("save"); idle(400); ok(asking(), "save window"); snap("17-save"); type("d-name", "final"); answer(uri("out", "final.pdf")); hit("main"); idle(300); until(() -> list("out").length == 1 && !a.S.dirty, "final file", 60); idle(400); snap("18-saved"); var b = get(uri("out", "final.pdf")); boolean shut = false; try { Doc.load(b, ""); } catch (PdfFail e) { shut = e.code.equals("password"); } ok(shut, "locked without the password"); var t = textOf(b, pw); ok(Doc.load(b, pw).pages().size() == 8, "eight pages"); ok(!t.contains("mario.finto@") && !t.contains("Anna"), "blacked out words are gone"); hit("tell-2"); idle(400); ok(pages() == 0, "closed");
        on(() -> Shell.answers.clear()); answer(uri("out", "final.pdf")); hit("open"); idle(300); until(a::asking, "password question", 20); idle(300); snap("19-password"); type("d-pw", "wrong password"); hit("main"); idle(400); until(a::asking, "password again", 20); idle(300); ok(asking(), "wrong password: asks again"); type("d-pw", pw); hit("main"); quiet(); idle(600); ok(pages() == 8, "opened with the password"); snap("20-again"); on(a::closeNow); idle(400); ok(pages() == 0, "closed again");
    }
    /** Only pictures of every screen, in the language and in the colours of now. */
    private void look() throws Exception { begin(); if (only.contains("it")) hit("lang-it"); else hit("lang-en"); for (int i = 0; i < 3 && com.vaultsemplice.kit.Kit.look.equals(only.contains("dark") ? "dark" : "light") == false; i++) hit("look"); idle(300); snap("start"); answer(uri("in", "contract.pdf")); hit("open"); quiet(); idle(600); for (var t : MainActivity.TOOLS) { tool(t.k()); idle(250); snap(t.k()); } hit("save"); idle(300); snap("save"); on(() -> { a.onBackPressed(); }); on(a::closeNow); idle(300); }
    /** Real documents pushed in the folder "real" of the app: they open, the pages are drawn, the longest paragraph does not move while it is written. */
    private void real() throws Exception {
        begin(); var l = new File(getTargetContext().getExternalFilesDir(null), "real").listFiles(); int k = 0; java.util.Arrays.sort(l); for (var f : l) {
            put(f.getName(), java.nio.file.Files.readAllBytes(f.toPath())); long t = SystemClock.uptimeMillis(); answer(uri("in", f.getName())); on(a::choose); idle(100); quiet(); if (pages() == 0) { note("not opened: " + f.getName() + " " + a.lastToast); continue; } long open = SystemClock.uptimeMillis() - t; on(() -> { a.S.cur = 0; a.go("edit"); a.openPanel(false); }); quiet(); until(() -> a.sheet.words() != null, "words of " + f.getName(), 30); idle(300); int n = k++; snap("r" + n + "-a");
            int at = of(() -> { var w = a.sheet.words().list; int b = -1, m = 0; for (int i = 0; i < w.size(); i++) { int c = words(w.get(i)).length(); if (!w.get(i).locked && c > m) { m = c; b = i; } } return b; }); if (at >= 0) { on(() -> a.sheet.editText(at, Double.NaN, 0)); idle(700); on(a::hideKeys); idle(500); snap("r" + n + "-b"); on(() -> a.sheet.finish(false, false)); idle(100); } note("ok    " + n + " " + f.getName() + ": " + pages() + " pages, " + open + " ms"); on(a::closeNow); idle(300);
        }
    }
}
