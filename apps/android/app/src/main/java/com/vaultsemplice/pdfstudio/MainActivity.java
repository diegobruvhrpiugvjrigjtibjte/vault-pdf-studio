package com.vaultsemplice.pdfstudio;

import static com.vaultsemplice.kit.Kit.N;
import static com.vaultsemplice.kit.Kit.T;
import static com.vaultsemplice.kit.Kit.c;
import static com.vaultsemplice.kit.Kit.dp;

import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.vaultsemplice.kit.Files;
import com.vaultsemplice.kit.Kit;
import com.vaultsemplice.kit.Lane;
import com.vaultsemplice.kit.Shell;
import com.vaultsemplice.kit.Ui;
import com.vaultsemplice.pdfstudio.Session.Pg;
import com.vaultsemplice.pdfstudio.core.Blocks;
import com.vaultsemplice.pdfstudio.core.Core;
import com.vaultsemplice.pdfstudio.core.Engine;
import com.vaultsemplice.pdfstudio.core.Item;
import com.vaultsemplice.pdfstudio.core.PdfFail;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.CancellationException;
import java.util.function.Predicate;

/** Vault PDF Studio: the same tools, with the same words, as on the site. */
public final class MainActivity extends Shell {
    record Tool(String k, String icon, String en, String it, String hen, String hit) { String name() { return T(en, it); } }
    static final List<Tool> TOOLS = List.of(
        new Tool("pages", "table-cells-large", "Pages", "Pagine", "Join, reorder, rotate, delete", "Unisci, riordina, ruota, elimina"), new Tool("split", "scissors", "Split", "Dividi", "One PDF becomes many", "Da un PDF ne fai tanti"),
        new Tool("edit", "pen-to-square", "Edit and sign", "Modifica e firma", "Change the text, sign, draw, add links", "Cambia il testo, firma, disegna, metti link"), new Tool("marks", "stamp", "Numbers, watermark", "Numeri, filigrana", "Page numbers, “copy for…”", "Numeri di pagina, “copia per…”"),
        new Tool("clean", "user-secret", "Hidden data", "Dati nascosti", "See and remove author, dates, places", "Vedi ed elimina autore, date, luoghi"), new Tool("hide", "eraser", "Black out", "Oscura", "Delete words for good, not just cover them", "Elimina davvero le parole, non le copre"),
        new Tool("lock", "lock", "Password", "Password", "Encrypt with AES-256 or unlock", "Cifra con AES-256 o sblocca"), new Tool("pack", "compress", "Compress", "Comprimi", "A lighter file to send", "Un file più leggero da inviare"),
        new Tool("turn", "right-left", "Convert", "Converti", "To pictures or text, and back", "In immagini o testo, e viceversa"), new Tool("sheet", "print", "Paper", "Foglio", "A4, two or four pages per sheet", "A4, due o quattro pagine per foglio"));
    private static final Map<String, String[]> ERR = Map.of(
        "password", new String[]{"The password is not right.", "La password non è giusta."}, "damaged", new String[]{"This file is damaged or is not a PDF.", "Questo file è danneggiato o non è un PDF."}, "memory", new String[]{"The file is too large for the memory of this device. Try with fewer pages.", "Il file è troppo grande per la memoria di questo dispositivo. Prova con meno pagine."}, "lock", new String[]{"The password could not be verified: no file was saved.", "Non è stato possibile verificare la password: nessun file salvato."}, "cancel", new String[]{"Stopped.", "Interrotto."}, "edit", new String[]{"This text cannot be changed.", "Questo testo non si può modificare."},
        "write", new String[]{"The file could not be written there. Choose another place.", "Non è stato possibile scrivere il file lì. Scegli un altro posto."}, "read", new String[]{"This file could not be read.", "Non è stato possibile leggere questo file."}, "failed", new String[]{"Something went wrong and nothing was saved. Try again.", "Qualcosa è andato storto e non è stato salvato niente. Riprova."});
    static String err(String k) { var m = ERR.getOrDefault(k, ERR.get("failed")); return T(m[0], m[1]); }
    /** What is open stays when the system rebuilds the screen, and goes when the app is closed. */
    private static Session live; Session S; private static String kept = "pages";

    String tool = "pages"; boolean keys; PagesView grid; SheetView sheet; private Panels panels; private Dialogs dialogs; private FrameLayout view, panelBox; private LinearLayout rail, pill; ScrollView panel; private EditText name; private TextView info; private ImageView undo, redo; private View railBox, handle; private boolean work, building; private double open;
    private final Runnable late = this::flush; private boolean waiting; private String railWas = "";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); Engine.sys = new Droid(); if (live == null) { live = new Session(); kept = "pages"; } S = live; tool = kept; S.changed = this::info; panels = new Panels(this); dialogs = new Dialogs(this); grid = new PagesView(this); sheet = new SheetView(this); view = new FrameLayout(this); view.addView(grid, new FrameLayout.LayoutParams(Ui.FULL, Ui.FULL)); view.addView(sheet, new FrameLayout.LayoutParams(Ui.FULL, Ui.FULL)); if (tool.equals("hide")) sheet.mode = "hide"; root.setOnDragListener((v, e) -> dropped(e)); rebuild(); if (b == null) incoming(getIntent());
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); incoming(i); }
    private void incoming(Intent i) { var l = Files.sent(this, i); if (!l.isEmpty()) openFiles(l); }
    private boolean dropped(DragEvent e) { if (e.getAction() == DragEvent.ACTION_DRAG_STARTED) { var d = e.getClipDescription(); return d != null && (d.hasMimeType("application/pdf") || d.hasMimeType("image/*") || d.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST)); } if (e.getAction() == DragEvent.ACTION_DROP) { requestDragAndDropPermissions(e); var l = new LinkedHashSet<Uri>(); Files.clip(e.getClipData(), l); var o = Files.own(this, l); if (!o.isEmpty()) openFiles(o); } return true; }
    @Override protected void onDestroy() { super.onDestroy(); main.removeCallbacks(late); if (isFinishing() && live == S) { S.close(); S.changed = () -> { }; live = null; } }
    @Override protected void onPause() { super.onPause(); flush(); }
    @Override public void onBackPressed() {
        if (shut()) return; if (sheet.ed != null) { sheet.finish(true, false); return; } if (S.s.pages.isEmpty()) { super.onBackPressed(); return; } if (panelOpen()) { openPanel(false); return; } if (single() && (sheet.itemId != null || !sheet.mode.equals(tool.equals("hide") ? "hide" : "select"))) { calm(); return; } if (!tool.equals("pages")) { go("pages"); return; } if (!S.sel.isEmpty()) { act("none"); return; } act("close");
    }
    static String few(Collection<String> l) { var b = new StringBuilder(); int n = 0; for (var s : l) { if (n++ == 12) break; if (b.length() > 0) b.append(' '); b.append(s); } return b.toString(); }
    boolean single() { return tool.equals("edit") || tool.equals("hide") || tool.equals("marks"); } private Pg p() { return S.page(); } boolean big() { return wide() >= 840; }
    void oops(Throwable e) {
        var x = e instanceof Lane.Failure && e.getCause() != null ? e.getCause() : e; var k = x instanceof PdfFail p ? (p.code.equals("stopped") ? "cancel" : p.code) : x instanceof CancellationException ? "cancel" : x instanceof OutOfMemoryError ? "memory" : x instanceof Files.TooLarge ? "memory" : x instanceof IOException || x instanceof SecurityException ? "write" : "failed"; if (!ERR.containsKey(k)) k = "failed"; if (k.equals("failed") || k.equals("edit")) android.util.Log.w("PdfStudio", x); toast(err(k), !k.equals("cancel"));
    }

    // ---------------------------------------------------------------- the whole screen
    @Override protected void rebuild() { if (grid == null) return; sheet.finish(true, false); grid.skin(); sheet.skin(); railWas = ""; work = !work; show(); }
    void show() {
        boolean on = !S.s.pages.isEmpty(); kept = tool; if (on != work || body.getChildCount() == 0) { work = on; Ui.drop(view); body.removeAllViews(); building = true; body.addView(on ? work() : start(), new FrameLayout.LayoutParams(Ui.FULL, Ui.FULL)); building = false; } if (!on) return; if (!name.getText().toString().equals(S.s.name) && !name.hasFocus()) { building = true; name.setText(S.s.name); building = false; } info(); rail(); grid.setVisibility(single() ? View.GONE : View.VISIBLE); sheet.setVisibility(single() ? View.VISIBLE : View.GONE); if (single()) sheet.refresh(); else main.post(grid::refresh); panel(); pill();
    }
    void after() { S.commit(); show(); }
    /** A change that goes on, such as writing: one step to undo when it stops. */
    void soon() { waiting = true; main.removeCallbacks(late); main.postDelayed(late, 400); }
    void flush() { main.removeCallbacks(late); if (waiting) { waiting = false; S.commit(); } }
    private View start() {
        int w = wide(); var u = ui; boolean narrow = w < 600; var logo = new ImageView(this); logo.setImageResource(R.drawable.logo); logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); var title = u.line(u.text("Vault PDF Studio", 17, true, "Text")); var lang = Ui.size(u.seg(Kit.lang, v -> main.post(() -> prefer(v, null)), "lang", Ui.o("en", "EN"), Ui.o("it", "IT")), 92, Ui.WRAP);
        var look = Ui.key(u.ib(Kit.look.equals("dark") ? "moon" : Kit.look.equals("light") ? "sun" : "circle-half-stroke", T("Colours: ", "Colori: ") + (Kit.look.equals("dark") ? T("dark", "scuro") : Kit.look.equals("light") ? T("light", "chiaro") : T("like the system", "come il sistema")), () -> prefer(null, Kit.look.equals("system") ? "light" : Kit.look.equals("light") ? "dark" : "system"), 17, 44), "look"); var head = u.line("a*aa", Ui.size(logo, 32, 32), Ui.at(title, 11, 0, 8, 0), look, Ui.at(lang, 4, 0, 0, 0));
        var ic = u.icon("file-arrow-up", 25, "OnAccent"); ic.setBackground(Ui.shape(c("Accent"), 16)); Ui.size(ic, 58, 58); var h = u.text(T("Open PDFs or pictures", "Apri PDF o immagini"), 23, true, "Text"); var sub = u.text(T("Tap here, or share a file to this app", "Tocca qui, o condividi un file con questa app"), 14.5, false, "Muted"); var ok = u.row(8, u.icon("mobile-screen", 15, "Ok"), u.text(T("They stay on your device", "Restano sul tuo dispositivo"), 14, true, "Ok")); ok.setGravity(Gravity.CENTER); for (var t : new TextView[]{h, sub}) t.setGravity(Gravity.CENTER); Ui.lp(ic).gravity = Gravity.CENTER_HORIZONTAL; Ui.at(ic, 0, 0, 0, 16);
        var drop = u.col(0, ic, h, Ui.at(sub, 0, 8, 0, 0), Ui.at(ok, 0, 16, 0, 0)); for (var v : new View[]{h, sub, ok}) Ui.lp(v).width = Ui.FULL; var face = Ui.shape(c("Alt"), 17); face.setStroke(dp(1.5), c("BorderStrong"), dp(7), dp(5)); drop.setBackground(Ui.press(face, 17)); Ui.pad(drop, 18, narrow ? 28 : 40, 18, narrow ? 28 : 40); Ui.role(Ui.named(Ui.key(drop, "open"), T("Open PDFs or pictures", "Apri PDF o immagini")), android.widget.Button.class, null); Ui.on(drop, this::choose);
        var cards = new ArrayList<View>(); for (var t : TOOLS) { var i = u.icon(t.icon, 19, "Accent"); Ui.lp(i).gravity = Gravity.START; var k = u.col(0, i, Ui.at(u.text(t.name(), 14.8, true, "Text"), 0, 11, 0, 0), Ui.at(u.text(T(t.hen, t.hit), 13, false, "Muted"), 0, 4, 0, 0)); for (int n = 1; n < 3; n++) Ui.lp(k.getChildAt(n)).width = Ui.FULL; k.setBackground(Ui.press(Ui.shape(c("Panel"), 13, c("Line"), 1), 13)); Ui.pad(k, 14); Ui.role(Ui.named(Ui.key(k, "start-" + t.k), t.name() + ". " + T(t.hen, t.hit)), android.widget.Button.class, null); cards.add(Ui.on(k, () -> { tool = t.k; sheet.mode = tool.equals("hide") ? "hide" : "select"; choose(); })); }
        var foot = u.flow(4, Ui.pad(u.link(T("Guide", "Guida"), () -> web("https://pdf-studio.vaultsemplice.com/guide/")), 0, 9, 14, 9), Ui.pad(u.link("Privacy", () -> web("https://pdf-studio.vaultsemplice.com/privacy/")), 0, 9, 14, 9), Ui.key(Ui.pad(u.link(T("Licences", "Licenze"), dialogs::licences), 0, 9, 14, 9), "licences")); var in = u.col(0, head, Ui.at(drop, 0, 18, 0, 0), Ui.at(u.text(T("Or start from what you need to do", "Oppure parti da quello che devi fare"), 17, true, "Text"), 0, 26, 0, 12), u.grid(w >= 1000 ? 5 : w >= 600 ? 3 : 2, 10, cards.toArray(new View[0])), Ui.at(u.hint(T("Nothing is kept here: when you close the app, what is open disappears.", "Qui non viene conservato niente: quando chiudi l’app, quello che è aperto sparisce.")), 0, 22, 0, 2), foot); for (int i = 0; i < in.getChildCount(); i++) Ui.lp(in.getChildAt(i)).width = Ui.FULL; Ui.pad(in, narrow ? 16 : 28, 12, narrow ? 16 : 28, 26);
        var s = new ScrollView(this); var hold = new FrameLayout(this); hold.addView(in, new FrameLayout.LayoutParams(Math.min(dp(1080), dp(w)), Ui.WRAP, Gravity.CENTER_HORIZONTAL)); s.addView(hold); return s;
    }
    private View work() {
        var u = ui; name = u.field(S.s.name, s -> { if (building || s.equals(S.s.name)) return; S.s.name = s; soon(); }, "name", 100, "", 1); name.setContentDescription(T("File name", "Nome del file")); name.setBackground(null); name.setTypeface(Ui.SEMI); Ui.pad(name, 6, 4, 4, 0); name.setMinimumHeight(0); info = u.line(u.text("", 12.4, false, "Muted")); Ui.pad(info, 6, 0, 0, 4); Ui.key(info, "info"); undo = Ui.key(u.ib("rotate-left", T("Undo", "Annulla"), () -> act("undo"), 16, 42), "undo"); redo = Ui.key(u.ib("rotate-right", T("Redo", "Ripeti"), () -> act("redo"), 16, 42), "redo"); boolean roomy = wide() >= 600;
        var add = roomy ? Ui.at(Ui.key(u.btn("plus", T("Add", "Aggiungi"), this::choose), "add"), 6, 0, 0, 0) : Ui.key(u.ib("plus", T("Add files", "Aggiungi file"), this::choose, 17, 42), "add"); var close = Ui.key(u.ib("xmark", T("Close everything", "Chiudi tutto"), () -> act("close"), 17, 42), "close"); View save; if (roomy) save = Ui.at(u.btn("download", T("Save", "Salva"), () -> act("save"), true), 4, 0, 4, 0); else { save = u.ib("download", T("Save", "Salva"), () -> act("save"), 17, 44, "OnAccent"); save.setBackground(Ui.press(Ui.shape(c("Accent"), 10), 10)); Ui.at(save, 3, 0, 3, 0); } Ui.key(save, "save");
        var top = u.line("*aaaaa", u.col(0, name, info), undo, redo, add, close, save); Ui.pad(top, 6, 0, 5, 0); var all = new LinearLayout(this); all.setOrientation(LinearLayout.VERTICAL); all.addView(top, new LinearLayout.LayoutParams(Ui.FULL, dp(56))); all.addView(u.rule());
        rail = new LinearLayout(this); panel = new ScrollView(this); panel.setFillViewport(false); panel.setBackgroundColor(c("Bg")); pill = null; Ui.drop(view); if (big()) {
            rail.setOrientation(LinearLayout.VERTICAL); Ui.pad(rail, 8); var s = new ScrollView(this); s.setVerticalScrollBarEnabled(false); s.addView(rail); railBox = s; var mid = new LinearLayout(this); mid.addView(s, new LinearLayout.LayoutParams(dp(112), Ui.FULL)); mid.addView(side()); mid.addView(view, new LinearLayout.LayoutParams(0, Ui.FULL, 1)); mid.addView(side()); mid.addView(panel, new LinearLayout.LayoutParams(dp(348), Ui.FULL)); all.addView(mid, new LinearLayout.LayoutParams(Ui.FULL, 0, 1)); panelBox = null; handle = null; return all;
        }
        all.addView(view, new LinearLayout.LayoutParams(Ui.FULL, 0, 1)); panelBox = new FrameLayout(this); var bg = Ui.shape(c("Bg"), 0); panelBox.setBackground(bg); handle = handle(); panelBox.addView(panel, margin(26)); panelBox.addView(handle, new FrameLayout.LayoutParams(Ui.FULL, dp(26))); var ln = u.rule(); panelBox.addView(ln, new FrameLayout.LayoutParams(Ui.FULL, Math.max(1, dp(1)))); all.addView(panelBox, new LinearLayout.LayoutParams(Ui.FULL, 0));
        rail.setOrientation(LinearLayout.HORIZONTAL); Ui.pad(rail, 4, 4, 4, 4); var s = new HorizontalScrollView(this); s.setHorizontalScrollBarEnabled(false); s.addView(rail); s.setHorizontalFadingEdgeEnabled(true); s.setFadingEdgeLength(dp(28)); var low = new LinearLayout(this); low.setOrientation(LinearLayout.VERTICAL); low.addView(u.rule()); low.addView(s); railBox = low; all.addView(low); pill = new LinearLayout(this); pill.setGravity(Gravity.CENTER); pill.setClickable(true); pill.setElevation(dp(6)); pill.setBackground(Ui.shape(c("Panel"), 14, c("BorderStrong"), 1)); Ui.pad(pill, 4); for (var o : new String[][]{{"ccw", "rotate-left", T("Rotate left", "Ruota a sinistra")}, {"cw", "rotate-right", T("Rotate right", "Ruota a destra")}, {"dup", "clone", T("Duplicate", "Duplica")}, {"del", "trash", T("Delete", "Elimina")}, {"menu", "ellipsis-vertical", T("Other actions", "Altre azioni")}, {"none", "xmark", T("Select none", "Deseleziona tutto")}}) pill.addView(Ui.key(u.ib(o[1], o[2], () -> { if (o[0].equals("menu")) pageMenu(true); else act(o[0]); }, 16, 46), "pill-" + o[0]));
        for (int i = view.getChildCount() - 1; i >= 0; i--) if (view.getChildAt(i) != grid && view.getChildAt(i) != sheet) view.removeViewAt(i); var pl = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL); pl.bottomMargin = dp(12); view.addView(pill, pl); size(false); return all;
    }
    private FrameLayout.LayoutParams margin(int top) { var q = new FrameLayout.LayoutParams(Ui.FULL, Ui.FULL); q.topMargin = dp(top); return q; }
    private View side() { var v = new View(this); v.setBackgroundColor(c("Line")); v.setLayoutParams(new LinearLayout.LayoutParams(Math.max(1, dp(1)), Ui.FULL)); return v; }
    void info() { if (info == null || S.s.pages.isEmpty() || !work) return; int n = S.s.pages.size(), k = S.sel.size(); Ui.off(undo, !S.canUndo()); Ui.off(redo, !S.canRedo()); info.setText(T(n + " " + N(n, "page", "pages") + (k > 0 ? ", " + k + " selected" : ""), n + " " + N(n, "pagina", "pagine") + (k > 0 ? ", " + k + " " + N(k, "selezionata", "selezionate") : ""))); }
    private void pill() { if (pill != null) pill.setVisibility(!single() && !S.sel.isEmpty() && !panelOpen() ? View.VISIBLE : View.GONE); }
    void selected() { info(); pill(); if (tool.equals("pages") || tool.equals("split") || tool.equals("turn")) panel(); }
    void openPage(int i) { S.cur = i; go("edit"); openPanel(false); }

    // ---------------------------------------------------------------- on a phone the tools come up from below
    boolean panelOpen() { return !big() && open > 0; }
    void openPanel(boolean on) { if (big()) return; open = on ? (single() ? .46 : .56) : 0; size(true); if (on) panel(); }
    private int room() { return Math.max(dp(200), body.getHeight() > 0 ? body.getHeight() : root.getHeight()) - dp(58) - (railBox != null && railBox.getVisibility() == View.VISIBLE ? dp(73) : 0); }
    private void size(boolean calm) { if (panelBox == null) return; railBox.setVisibility(keyboard ? View.GONE : View.VISIBLE); boolean mine = open > 0 && !(keyboard && !panel.hasFocus()); double part = keyboard ? .74 : open; var q = panelBox.getLayoutParams(); int h = mine ? (int) (room() * part) : 0; if (q.height != h) { q.height = h; panelBox.setLayoutParams(q); } panelBox.setVisibility(mine ? View.VISIBLE : View.GONE); if (calm) pill(); }
    @Override protected void keyboardMoved() { main.postDelayed(() -> { size(true); if (keyboard && panel != null && getCurrentFocus() instanceof EditText t && t != name && panel.hasFocus()) t.post(() -> t.requestRectangleOnScreen(new android.graphics.Rect(0, 0, t.getWidth(), t.getHeight() + dp(12)))); if (single()) sheet.refresh(); }, 30); }
    private View handle() {
        var v = new FrameLayout(this); var g = new View(this); g.setBackground(Ui.shape(c("BorderStrong"), 3)); v.addView(g, new FrameLayout.LayoutParams(dp(40), dp(5), Gravity.CENTER)); Ui.role(Ui.named(Ui.key(v, "handle"), T("Height of the options", "Altezza delle opzioni")), android.widget.Button.class, null); v.setOnClickListener(x -> { open = open > .7 ? (single() ? .46 : .56) : .92; size(true); });
        v.setOnTouchListener(new View.OnTouchListener() { float y; int h; boolean moved; @Override public boolean onTouch(View a, MotionEvent e) { switch (e.getActionMasked()) { case MotionEvent.ACTION_DOWN -> { y = e.getRawY(); h = panelBox.getHeight(); moved = false; } case MotionEvent.ACTION_MOVE -> { float d = y - e.getRawY(); if (!moved && Math.abs(d) < dp(6)) return true; moved = true; panelBox.getLayoutParams().height = (int) Math.min(room() * .92, Math.max(dp(26), h + d)); panelBox.requestLayout(); } case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (!moved) { a.performClick(); return true; } double k = (double) panelBox.getLayoutParams().height / room(); double mid = single() ? .46 : .56; open = k < .22 ? 0 : k > .74 ? .92 : mid; size(true); } default -> { } } return true; } }); return v;
    }
    void rail() {
        if (!work || rail == null) return; var o = S.s.opts; var m = o.marks; Predicate<String> on = k -> switch (k) { case "marks" -> m.num || m.head || m.water; case "lock" -> o.lock.on; case "pack" -> !o.pack.equals("none") || o.flat; case "hide" -> any(Pg::hides); case "edit" -> any(p -> { if (!p.edits.isEmpty()) return true; for (var x : p.items) if (!x.t.equals("hide")) return true; return false; }); case "sheet" -> !o.paper.isEmpty() || o.up > 1; case "clean" -> S.risk() && !o.clean.info; default -> false; };
        var now = new StringBuilder(Kit.lang + tool + big()); for (var t : TOOLS) now.append(on.test(t.k) ? '1' : '0'); if (now.toString().equals(railWas) && rail.getChildCount() > 0) return; railWas = now.toString(); rail.removeAllViews(); View cur = null; for (var t : TOOLS) {
            boolean me = t.k.equals(tool); var i = ui.icon(t.icon, 18, me ? "Accent" : "Text"); var x = ui.text(t.name(), 11.6, me, me ? "Accent" : "Text"); x.setGravity(Gravity.CENTER); x.setMaxLines(2); var g = new LinearLayout(this); g.setOrientation(LinearLayout.VERTICAL); g.setGravity(big() ? Gravity.CENTER : Gravity.CENTER_HORIZONTAL | Gravity.TOP); g.addView(i, new LinearLayout.LayoutParams(dp(26), dp(22))); var q = new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP); q.topMargin = dp(4); g.addView(x, q); var f = new FrameLayout(this); f.addView(g, new FrameLayout.LayoutParams(Ui.FULL, big() ? Ui.WRAP : Ui.FULL, Gravity.CENTER)); Ui.pad(f, 3, big() ? 10 : 7, 3, big() ? 10 : 2); if (on.test(t.k)) { var dot = new View(this); dot.setBackground(Ui.shape(c("Accent"), 5)); var dl = new FrameLayout.LayoutParams(dp(9), dp(9), Gravity.TOP | Gravity.CENTER_HORIZONTAL); dl.leftMargin = dp(16); f.addView(dot, dl); }
            f.setSelected(me); f.setBackground(Ui.press(Ui.shape(me ? c("AccentSoft") : 0, 10), 10)); Ui.role(Ui.named(Ui.key(f, "tool-" + t.k), t.name()), android.widget.RadioButton.class, true); Ui.on(f, () -> { if (!t.k.equals(tool)) { go(t.k); openPanel(true); } else openPanel(!panelOpen()); }); rail.addView(f, big() ? new LinearLayout.LayoutParams(Ui.FULL, Ui.WRAP) : new LinearLayout.LayoutParams(dp(84), dp(65))); if (me) cur = f;
        } var c = cur; if (c != null && railBox instanceof LinearLayout l && l.getChildAt(1) instanceof HorizontalScrollView s) s.post(() -> { int x = c.getLeft() - (s.getWidth() - c.getWidth()) / 2; if (s.isLaidOut()) s.smoothScrollTo(x, 0); });
    }
    private boolean any(Predicate<Pg> f) { for (var p : S.s.pages) if (f.test(p)) return true; return false; }
    void go(String t) { sheet.finish(true, false); tool = t; sheet.mode = t.equals("hide") ? "hide" : "select"; sheet.itemId = null; panels.found = null; if (single() && !S.sel.isEmpty() && (p() == null || !S.sel.contains(p().id))) S.cur = first(); show(); }
    private int first() { for (int i = 0; i < S.s.pages.size(); i++) if (S.sel.contains(S.s.pages.get(i).id)) return i; return 0; } private int last() { for (int i = S.s.pages.size() - 1; i >= 0; i--) if (S.sel.contains(S.s.pages.get(i).id)) return i; return -1; }
    private void calm() { sheet.itemId = null; sheet.mode = tool.equals("hide") ? "hide" : "select"; sheet.refresh(); panel(); }
    /** The options of the tool, written again; who was writing goes on from the same place. */
    void panel() {
        if (!work || S.s.pages.isEmpty() || panel == null) return; var f = getCurrentFocus(); boolean in = f != null && panel.hasFocus(); var id = in && f.getTag() instanceof String s ? s : ""; int at = in && f instanceof EditText t ? t.getSelectionStart() : 0, top = tool.equals(panels.shown) ? panel.getScrollY() : 0; panel.scrollTo(0, top); var v = panels.make(); panels.shown = tool; Ui.pad(v, 18, big() ? 18 : 6, 18, 26); panel.removeAllViews(); panel.addView(v, new FrameLayout.LayoutParams(Ui.FULL, Ui.WRAP)); panel.post(() -> panel.scrollTo(0, top)); if (!id.isEmpty() && byKey(v, id) instanceof EditText t) { t.requestFocus(); t.setSelection(Math.min(Math.max(0, at), t.length())); } else if (in && keyboard) hideKeys();
    }
    void edSay() { panels.edSay(); }
    /** An option was changed. again: the panel has other fields. */
    void set(Runnable f, boolean again) { f.run(); if (again) { S.commit(); panel(); } else soon(); rail(); if (tool.equals("marks")) sheet.invalidate(); }
    void focusField(String id, boolean all) { if (!big() && !panelOpen()) openPanel(true); main.postDelayed(() -> { if (byKey(panel, id) instanceof EditText t) { type(t, all); t.post(() -> t.requestRectangleOnScreen(new android.graphics.Rect(0, 0, t.getWidth(), t.getHeight()))); } }, 60); }

    // ---------------------------------------------------------------- opening files
    void choose() { open(true, this::openFiles, "application/pdf", "image/*"); }
    private final ArrayDeque<List<Uri>> queue = new ArrayDeque<>(); private boolean opening; boolean opening() { return opening; }
    void openFiles(List<Uri> l) { if (l.isEmpty()) return; queue.add(l); if (!opening) next(); }
    private void next() { var l = queue.poll(); if (l == null) { opening = false; return; } opening = true; openOne(l, 0, "", false, S.s.pages.size(), new ArrayList<>(), null); }
    private void openOne(List<Uri> l, int i, String pw, boolean again, int had, List<String> bad, Session.Source last) {
        if (i >= l.size()) { loading(null); if (S.s.pages.size() != had) { S.commit(); if (had == 0) S.dirty = false; if (had == 0) open = tool.equals("pages") ? 0 : single() ? .46 : .56; show(); if (last != null && last.locked) toast(T("Password removed from the copy you are working on. Do it only with documents that are yours or that you may change.", "Password tolta dalla copia su cui lavori. Fallo solo con documenti tuoi o che puoi modificare.")); } if (!bad.isEmpty()) toast(bad.get(0), true); next(); return; }
        var u = l.get(i); var nm = new String[]{""}; loading(T("Opening the file", "Apro il file") + (l.size() > 1 ? " " + (i + 1) + "/" + l.size() : "")); later(() -> { nm[0] = Files.name(this, u); return S.read(nm[0], Files.read(this, u, Core.MAX_BYTES), pw); }, o -> { try { S.put(o); } catch (PdfFail e) { bad.add(nm[0] + ": " + err(e.code)); } if (o.src().doc != null && S.src.contains(o.src())) S.look(o.src()).thenAccept(x -> main.post(() -> { if (tool.equals("clean")) panel(); rail(); })); openOne(l, i + 1, "", false, had, bad, o.src()); }, e -> {
            var x = e instanceof Lane.Failure && e.getCause() != null ? e.getCause() : e; if (x instanceof PdfFail f && f.code.equals("password")) { loading(null); askPassword(nm[0], again, r -> { if (r == null) openOne(l, i + 1, "", false, had, bad, last); else openOne(l, i, r, true, had, bad, last); }); return; } var k = x instanceof PdfFail f ? f.code : x instanceof OutOfMemoryError || x instanceof Files.TooLarge ? "memory" : x instanceof IOException ? "read" : "damaged"; android.util.Log.w("PdfStudio", x); bad.add((nm[0].isEmpty() ? "" : nm[0] + ": ") + (ERR.containsKey(k) ? err(k) : err("damaged"))); openOne(l, i + 1, "", false, had, bad, last);
        });
    }
    private void askPassword(String file, boolean again, java.util.function.Consumer<String> then) { var pw = new String[]{""}; var f = ui.secret("", x -> pw[0] = x, "d-pw", false); ask(T("This file is locked", "Questo file è protetto"), ui.col(14, ui.hint(T("Write the password of **" + file + "**. It is used only here, on your device.", "Scrivi la password di **" + file + "**. Serve solo qui, sul tuo dispositivo.")), ui.labelled("Password", f), again ? ui.text(err("password"), 13.5, true, "Bad") : null), T("Open", "Apri"), "unlock", () -> pw[0].isEmpty() ? null : pw[0], then, f.t); }

    // ---------------------------------------------------------------- what can be done
    private boolean need() { if (!S.sel.isEmpty()) return true; toast(T("Choose one or more pages first: tap on them.", "Prima scegli una o più pagine: toccale."), true); return false; }
    void moveTo(int to) { if (!need()) return; var l = S.s.pages; var o = new ArrayList<Pg>(); for (int i = 0; i < to; i++) if (!S.sel.contains(l.get(i).id)) o.add(l.get(i)); o.addAll(S.chosen()); for (int i = to; i < l.size(); i++) if (!S.sel.contains(l.get(i).id)) o.add(l.get(i)); S.s.pages = o; after(); }
    private static Pg twin(Pg p) { var n = p.copy(true); for (var x : n.items) x.id = Core.uid(); return n; }
    private void sel(Predicate<Integer> f) { var o = new LinkedHashSet<String>(); for (int i = 0; i < S.s.pages.size(); i++) if (f.test(i)) o.add(S.s.pages.get(i).id); S.sel = o; grid.marks(); selected(); }
    private void rot(int a) { if (!need()) return; for (var p : S.chosen()) p.rot = Core.turn(p.rot + a); after(); }
    List<Integer> picked() { var l = new ArrayList<Integer>(); for (int i = 0; i < S.s.pages.size(); i++) if (S.sel.contains(S.s.pages.get(i).id)) l.add(i); return l; }
    void act(String what) {
        if (!what.equals("undo") && !what.equals("redo")) flush(); var pages = S.s.pages; switch (what) {
            case "cw" -> rot(90); case "ccw" -> rot(-90); case "add" -> choose(); case "save" -> dialogs.save(); case "close" -> closeAll(); case "undo", "redo" -> undo(what.equals("undo"));
            case "del" -> { if (!need()) return; int n = S.sel.size(); if (n == pages.size()) { toast(T("A PDF needs at least one page.", "Un PDF deve avere almeno una pagina."), true); return; } var o = new ArrayList<Pg>(); for (var p : pages) if (!S.sel.contains(p.id)) o.add(p); S.s.pages = o; S.sel.clear(); S.cur = Math.min(S.cur, o.size() - 1); after(); toast(T(n + " " + N(n, "page", "pages") + " deleted: Undo brings back everything.", n + " " + N(n, "pagina eliminata", "pagine eliminate") + ": con Annulla torna tutto.")); }
            case "keep" -> { if (!need()) return; S.s.pages = S.chosen(); S.sel.clear(); S.cur = 0; after(); }
            case "dup" -> { if (!need()) return; if (pages.size() + S.sel.size() > Core.MAX_PAGES) { oops(new PdfFail("memory")); return; } var o = new ArrayList<Pg>(); for (var p : pages) { o.add(p); if (S.sel.contains(p.id)) o.add(twin(p)); } S.s.pages = o; after(); }
            case "blank" -> { int i = !S.sel.isEmpty() ? last() : single() ? S.cur : pages.size() - 1; var d = i >= 0 ? pages.get(i).dims() : new double[]{595.28, 841.89}; var q = new Pg(); q.s = -1; q.w = d[0]; q.h = d[1]; pages.add(i + 1, q); after(); if (!single()) main.postDelayed(() -> grid.show(i + 1), 60); }
            case "all" -> sel(i -> true); case "none" -> sel(i -> false); case "flip" -> sel(i -> !S.sel.contains(pages.get(i).id)); case "odd" -> sel(i -> i % 2 == 0); case "even" -> sel(i -> i % 2 == 1);
            case "reverse" -> { if (S.sel.size() > 1) { var l = S.chosen(); Collections.reverse(l); var q = new ArrayDeque<>(l); var o = new ArrayList<Pg>(); for (var p : pages) o.add(S.sel.contains(p.id) ? q.poll() : p); S.s.pages = o; } else Collections.reverse(pages); after(); }
            case "first" -> moveTo(0); case "last" -> moveTo(pages.size()); case "back" -> { if (need()) moveTo(Math.max(0, first() - 1)); } case "on" -> { if (need()) moveTo(Math.min(pages.size(), last() + 2)); }
            case "weave" -> { var a = new ArrayList<Pg>(); var b = new ArrayList<Pg>(); for (var p : pages) (p.s == pages.get(0).s ? a : b).add(p); if (b.isEmpty()) { toast(T("Add a second file first: useful for sheets scanned one side at a time.", "Prima aggiungi un secondo file: serve per i fogli scansionati un lato alla volta."), true); return; } var l = new ArrayList<Pg>(); for (int i = 0; i < Math.max(a.size(), b.size()); i++) { if (i < a.size()) l.add(a.get(i)); if (i < b.size()) l.add(b.get(i)); } S.s.pages = l; after(); }
            case "edit", "hide" -> { S.cur = first(); go(what); openPanel(false); } case "extract" -> { if (need()) { var l = picked(); dialogs.deliver(List.of(new Engine.Group(Panels.named(l), l)), 0); } } case "picture" -> { if (need()) dialogs.convert("png", 150); }
            case "idel" -> { p().items.removeIf(x -> x.id.equals(sheet.itemId)); sheet.itemId = null; after(); } case "idup" -> { var it = sheet.it(); if (it == null || p().items.size() >= Core.MAX_ITEMS) return; var n = it.copy(true); n.x += 12; n.y += 12; p().items.add(n); sheet.itemId = n.id; after(); } case "ifront" -> { var it = sheet.it(); if (it == null) return; p().items.remove(it); p().items.add(it); after(); }
            case "iall" -> { var x = sheet.it(); if (x == null) return; var me = p(); var D = me.dims(); var at = Core.toView(x.x, x.y, me.total(), me.w, me.h); for (var p : pages) { if (p == me || p.items.size() >= Core.MAX_ITEMS) continue; var d = p.dims(); var n = x.copy(true); var q = Core.fromView(at[0] / D[0] * d[0], at[1] / D[1] * d[1], p.total(), p.w, p.h); n.x = q[0]; n.y = q[1]; n.a = x.a + me.total() - p.total(); p.items.add(n); } after(); toast(T("Added to every page.", "Aggiunto a tutte le pagine.")); }
            case "unhide" -> { for (var p : pages) p.items.removeIf(t -> t.t.equals("hide")); sheet.itemId = null; after(); } case "melt" -> { var ids = new HashSet<String>(); for (var f : panels.found) ids.add(f.id()); for (var p : pages) if (ids.contains(p.id)) p.flat = true; panels.found = null; after(); toast(T("Done: those pages will be saved as pictures.", "Fatto: quelle pagine verranno salvate come immagini.")); }
            case "sign" -> dialogs.sign(); case "addpic" -> dialogs.picture(); default -> throw new IllegalArgumentException(what);
        }
    }
    private void undo(boolean back) { flush(); sheet.finish(false, false); settled(() -> { if (back ? S.undo() : S.redo()) { sheet.itemId = null; show(); } }); }
    private void closeAll() { if (S.dirty) sure(T("Close everything?", "Chiudere tutto?"), T("What you did here has not been saved.", "Quello che hai fatto qui non è stato salvato."), T("Close everything", "Chiudi tutto"), this::closeNow); else closeNow(); }
    void closeNow() { main.removeCallbacks(late); waiting = false; sheet.finish(false, false); settled(() -> { S.close(); sheet.itemId = null; sheet.mode = "select"; sheet.zoom = 1; tool = "pages"; open = 0; panels.found = null; hideKeys(); show(); }); }

    // ---------------------------------------------------------------- the text of the document
    private int pend; private final ArrayDeque<Runnable> after = new ArrayDeque<>();
    /** When the changes to the text that are still being written are finished. */
    void settled(Runnable r) { after.add(r); drain(); }
    private void drain() { while (pend == 0 && !after.isEmpty()) after.poll().run(); }
    boolean settling() { return pend > 0; }
    void change(Pg p, Blocks.PageBlocks d, List<Blocks.Change> list, boolean quiet, Runnable done) {
        settled(() -> { int i = S.indexOf(p.id); if (i < 0) { if (done != null) done.run(); return; } var q = S.s.pages.get(i); pend++; sheet.busy(true); later(() -> S.prepare(q, d, list), r -> { S.apply(q, r); S.commit(); S.shot(q, 24); done(done, () -> { sheet.refresh(); info(); rail(); if (sheet.ed == null) panel(); if (!quiet) toast(T("Text changed.", "Testo modificato.")); }); }, e -> done(done, () -> { oops(e); sheet.refresh(); panel(); })); });
    }
    private void done(Runnable done, Runnable then) { pend--; sheet.busy(false); then.run(); if (done != null) main.postDelayed(done, 160); drain(); }
    private static String flat(String t) { return java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFKC).toLowerCase(java.util.Locale.ROOT).replaceAll("[\\s\\u00ad-]+", ""); }
    private record Swap(int n, int no, TreeSet<Integer> on, java.util.Set<String> other, java.util.Set<String> none) { }
    void swapAll(String find, String by, boolean whole, boolean exact) {
        hideKeys(); settled(() -> { var want = flat(find); var say = T("Replacing…", "Sostituisco…"); var all = new ArrayList<>(S.s.pages); this.<Swap>busy(say, step -> {
            int n = 0, no = 0; var on = new TreeSet<Integer>(); var other = new LinkedHashSet<String>(); var none = new LinkedHashSet<String>(); for (int i = 0; i < all.size(); i++) {
                step.say(say, (double) i / all.size()); var p = all.get(i); if (p.s < 0 || !flat(S.words(p).text()).contains(want)) continue; var d = Lane.get(S.blocksOf(p)); var list = new ArrayList<Blocks.Change>(); int k = 0; for (var b : d.list) { var r = Blocks.swap(b, find.trim(), by, whole, exact); if (r == null) continue; if (b.locked) { no += r.n(); continue; } var ch = Blocks.rewrite(b, r.runs(), new Blocks.Look()); if (ch == null) continue; list.add(ch); k += r.n(); other.addAll(ch.other); none.addAll(ch.none); } if (list.isEmpty()) continue; try { S.apply(p, S.prepare(p, d, list)); n += k; on.add(i); } catch (PdfFail e) { no += k; }
            } return new Swap(n, no, on, other, none);
        }, r -> {
            if (r.n > 0) { S.commit(); if (!r.on.contains(S.cur)) S.cur = r.on.first(); show(); int m = r.on.size(); toast(T(r.n + " replaced on " + m + " " + N(m, "page", "pages") + "." + (r.other.isEmpty() ? "" : " Some letters are not in the font of the PDF (" + few(r.other) + "): those words use a similar one.") + (r.none.isEmpty() ? "" : " Left out: " + few(r.none)), r.n + " " + N(r.n, "sostituzione", "sostituzioni") + " in " + m + " " + N(m, "pagina", "pagine") + "." + (r.other.isEmpty() ? "" : " Alcune lettere non sono nel carattere del PDF (" + few(r.other) + "): quelle parole ne usano uno simile.") + (r.none.isEmpty() ? "" : " Lettere saltate: " + few(r.none)))); }
            else toast(r.no > 0 ? T("Found, but this text cannot be changed.", "Trovato, ma questo testo non si può modificare.") : T("Not found. Words inside pictures and form fields are not searched.", "Non trovato. Le parole dentro immagini e campi dei moduli non vengono cercate."), true);
        }, e -> { S.commit(); show(); oops(e); }); });
    }
    void huntAll(java.util.Set<String> kinds, String word) {
        hideKeys(); var text = T("Reading the pages…", "Sto leggendo le pagine…"); this.<Session.Hunted>busy(text, step -> S.hunt(kinds, word, step, text), r -> {
            int n = r.n(), m = r.pages().size(); if (n > 0) { for (var x : r.boxes().entrySet()) x.getKey().items.addAll(x.getValue()); S.commit(); S.cur = r.pages().first(); show(); toast(T(n + " found on " + m + " " + N(m, "page", "pages") + ". Look through them before saving.", n + " " + N(n, "trovato", "trovati") + " in " + m + " " + N(m, "pagina", "pagine") + ". Riguardali prima di salvare.")); } else if (r.withText() > 0) toast(T("Nothing found.", "Non ho trovato niente.")); else toast(T("These pages contain no text, they are pictures: draw the boxes by hand.", "Queste pagine non contengono testo, sono immagini: disegna i rettangoli a mano."), true);
        }, this::oops);
    }
    void coveredAll() { var text = T("Comparing what is seen with what is written…", "Confronto quello che si vede con quello che c’è scritto…"); this.<List<Session.Covered>>busy(text, step -> S.covered(step, text), r -> { panels.found = r; panel(); }, this::oops); }
    Dialogs dialogs() { return dialogs; }

    // ---------------------------------------------------------------- menus of the long press
    private Row mr(String what, String icon, String en, String it, boolean off) { return new Row(icon, T(en, it), () -> act(what), off); } private Row mr(String what, String icon, String en, String it) { return mr(what, icon, en, it, false); }
    void pageMenu(boolean page) {
        if (page) { int n = S.sel.size(); menu(n == 1 ? T("Page ", "Pagina ") + (first() + 1) : T(n + " pages", n + " pagine"), mr("edit", "pen-to-square", "Open and edit", "Apri e modifica"), mr("hide", "eraser", "Black out something", "Oscura qualcosa"), null, mr("ccw", "rotate-left", "Rotate left", "Ruota a sinistra"), mr("cw", "rotate-right", "Rotate right", "Ruota a destra"), mr("dup", "clone", "Duplicate", "Duplica"), mr("blank", "file", "Blank page after", "Pagina bianca dopo"), mr("first", "arrow-up", "Move to the beginning", "Sposta all’inizio"), mr("last", "arrow-down", "Move to the end", "Sposta alla fine"), null, mr("extract", "download", "Save only these", "Salva solo queste"), mr("picture", "image", "Save as a picture", "Salva come immagine"), null, mr("del", "trash", "Delete", "Elimina", n == S.s.pages.size())); }
        else menu(null, mr("add", "plus", "Add files", "Aggiungi file"), mr("blank", "file", "Blank page", "Pagina bianca"), null, mr("undo", "rotate-left", "Undo", "Annulla", !S.canUndo()), mr("redo", "rotate-right", "Redo", "Ripeti", !S.canRedo()), null, mr("save", "download", "Save", "Salva"), mr("close", "xmark", "Close everything", "Chiudi tutto"));
    }
    void itemMenu() { menu(null, mr("idup", "clone", "Duplicate", "Duplica"), mr("iall", "copy", "On every page", "Su tutte le pagine"), mr("ifront", "arrow-up", "Bring to front", "Porta in primo piano"), null, mr("idel", "trash", "Delete", "Elimina")); }
    void wordMenu(int i) {
        var d = sheet.words(); if (d == null) return; var b = d.list.get(i); var p = p(); menu(null, new Row("i-cursor", T("Change this text", "Modifica questo testo"), () -> sheet.editText(i, Double.NaN, 0)), new Row("trash", T("Delete this text", "Elimina questo testo"), () -> { if (b.locked) oops(new PdfFail("edit")); else change(p, d, List.of(Blocks.gone(b)), false, null); }), new Row("eraser", T("Black it out", "Oscuralo"), () -> { if (p.items.size() >= Core.MAX_ITEMS) return; var h = new Item("hide").at(b.box.x(), b.box.y(), b.box.w() + 4, b.box.h() + 3); h.a = b.box.a(); p.items.add(h); S.commit(); go("hide"); openPanel(false); }), null, mr("undo", "rotate-left", "Undo", "Annulla", !S.canUndo()));
    }

    // ---------------------------------------------------------------- a real keyboard
    @Override public boolean dispatchKeyEvent(KeyEvent e) { if (e.getAction() == KeyEvent.ACTION_DOWN && !asking() && hard(e)) return true; return super.dispatchKeyEvent(e); }
    private boolean hard(KeyEvent e) {
        int k = e.getKeyCode(); boolean c = e.isCtrlPressed(), shift = e.isShiftPressed(); var f = getCurrentFocus(); if (c && k == KeyEvent.KEYCODE_O) { choose(); return true; } if (S.s.pages.isEmpty()) { if (c && k == KeyEvent.KEYCODE_V) { paste(); return true; } return false; } if (sheet.ed != null && f == sheet.ed.t) return false; if (sheet.ed != null && k == KeyEvent.KEYCODE_ESCAPE) { sheet.finish(false, false); return true; } if (c && k == KeyEvent.KEYCODE_S) { act("save"); return true; } if (f instanceof EditText) { if (k == KeyEvent.KEYCODE_ESCAPE) { hideKeys(); return true; } return false; }
        if (c && k == KeyEvent.KEYCODE_V) { paste(); return true; } if (c && k == KeyEvent.KEYCODE_Z) { act(shift ? "redo" : "undo"); return true; } if (c && k == KeyEvent.KEYCODE_Y) { act("redo"); return true; } if (k == KeyEvent.KEYCODE_ESCAPE) { if (single()) calm(); else act("none"); return true; } boolean gone = k == KeyEvent.KEYCODE_FORWARD_DEL || k == KeyEvent.KEYCODE_DEL; keys = true;
        if (single()) {
            var it = sheet.it(); if (it != null && gone) { act("idel"); return true; } int x = k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : k == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 0, y = k == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : k == KeyEvent.KEYCODE_DPAD_UP ? -1 : 0; if (it != null && (x != 0 || y != 0)) { int s = shift ? 10 : 1; var p = p(); var v = Core.toView(it.x, it.y, p.total(), p.w, p.h); var q = Core.fromView(v[0] + x * s, v[1] + y * s, p.total(), p.w, p.h); it.x = q[0]; it.y = q[1]; sheet.invalidate(); soon(); return true; }
            if (k == KeyEvent.KEYCODE_PAGE_DOWN || c && x > 0) { sheet.turnTo(S.cur + 1); return true; } if (k == KeyEvent.KEYCODE_PAGE_UP || c && x < 0) { sheet.turnTo(S.cur - 1); return true; } float mx = sheet.getWidth() / 2f, my = sheet.getHeight() / 2f; if (c && (k == KeyEvent.KEYCODE_PLUS || k == KeyEvent.KEYCODE_EQUALS || k == KeyEvent.KEYCODE_NUMPAD_ADD)) { sheet.zoomTo(sheet.zoom * 1.25, mx, my); return true; } if (c && (k == KeyEvent.KEYCODE_MINUS || k == KeyEvent.KEYCODE_NUMPAD_SUBTRACT)) { sheet.zoomTo(sheet.zoom / 1.25, mx, my); return true; } if (c && k == KeyEvent.KEYCODE_0) { sheet.zoomTo(1, mx, my); return true; } return false;
        }
        if (c && k == KeyEvent.KEYCODE_A) { act("all"); return true; } if (c && k == KeyEvent.KEYCODE_D) { act("dup"); return true; } if (e.isAltPressed() && k == KeyEvent.KEYCODE_DPAD_LEFT) { act("back"); return true; } if (e.isAltPressed() && k == KeyEvent.KEYCODE_DPAD_RIGHT) { act("on"); return true; } if (gone) { act("del"); return true; } if (k == KeyEvent.KEYCODE_R && !c) { act(shift ? "ccw" : "cw"); return true; } if (f != null && f.isClickable() && f != grid && !(f instanceof ScrollView)) return false; return !panelOpen() && grid.key(k, shift);
    }
    /** Files or a picture copied in another app. */
    private void paste() { var d = getSystemService(ClipboardManager.class).getPrimaryClip(); if (d == null) return; var l = new LinkedHashSet<Uri>(); Files.clip(d, l); var o = Files.own(this, l); if (!o.isEmpty()) openFiles(o); }
}
