package com.vaultsemplice.pdfstudio;

import static com.vaultsemplice.kit.Kit.N;
import static com.vaultsemplice.kit.Kit.T;
import static com.vaultsemplice.kit.Kit.c;
import static com.vaultsemplice.kit.Kit.dp;
import static com.vaultsemplice.kit.Ui.at;
import static com.vaultsemplice.kit.Ui.key;
import static com.vaultsemplice.kit.Ui.o;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.Typeface;
import android.net.Uri;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import com.vaultsemplice.kit.Files;
import com.vaultsemplice.kit.Kit;
import com.vaultsemplice.kit.Lane;
import com.vaultsemplice.kit.Ui;
import com.vaultsemplice.pdfstudio.core.Core;
import com.vaultsemplice.pdfstudio.core.Engine;
import com.vaultsemplice.pdfstudio.core.Item;
import com.vaultsemplice.pdfstudio.core.PdfFail;
import com.vaultsemplice.pdfstudio.core.Pixels;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Saving, converting, signing. */
final class Dialogs {
    private static final String PDF = "application/pdf"; private final MainActivity w; Dialogs(MainActivity w) { this.w = w; } private Session S() { return w.S; } private Ui u() { return w.ui; }
    private String name() { var n = Core.fileName(S().s.name); return n.isEmpty() ? T("document", "documento") : n; }
    boolean ready() { var l = S().s.opts.lock; if (l.on && l.open.length() < 8) { w.go("lock"); w.openPanel(true); w.toast(T("The password needs at least 8 characters.", "La password deve avere almeno 8 caratteri."), true); return false; } return !S().s.pages.isEmpty(); }
    private void settle(Runnable then) { w.flush(); w.sheet.finish(true, false); w.settled(then); }
    void whole(Consumer<byte[]> then) { settle(() -> { if (S().fresh()) then.accept(S().built); else w.<byte[]>busy(T("Writing the file…", "Scrivo il file…"), S()::whole, then, w::oops); }); }
    private static String type(String name) { return name.endsWith(".pdf") ? PDF : name.endsWith(".txt") ? "text/plain" : name.endsWith(".png") ? "image/png" : "image/jpeg"; }
    /** One file: where to put it. Many: in which folder. then has the place of the first one. */
    private void store(List<Session.Out> l, Consumer<Uri> then) {
        if (l.size() == 1) { var f = l.get(0); w.create(f.name(), type(f.name()), to -> w.<Boolean>later(() -> { Files.write(w, to, f.data()); return true; }, ok -> then.accept(to), w::oops)); return; }
        w.folder(dir -> { var say = T("Writing the files…", "Scrivo i file…"); w.<Uri>busy(say, step -> { Uri first = null; int i = 0; for (var f : l) { step.say(say, (double) i++ / l.size()); var x = Files.add(w, dir, f.name(), type(f.name()), f.data()); if (first == null) first = x; } return first; }, then, w::oops); });
    }
    private void done(int n) { w.toast(n > 1 ? T(n + " files saved.", n + " file salvati.") : T("File saved.", "File salvato.")); }
    void deliver(List<Engine.Group> groups, long max) {
        if (!ready()) return; settle(() -> w.<List<Engine.OutFile>>busy(T("Writing the file…", "Scrivo il file…"), step -> S().make(groups, max, false, true, step), r -> { int pad = String.valueOf(r.size()).length(), k = 0; var l = new ArrayList<Session.Out>(); for (var f : r) { k++; l.add(new Session.Out(name() + " - " + (f.name() != null && !f.name().isEmpty() ? f.name() : String.format(Locale.ROOT, "%0" + pad + "d", k)) + ".pdf", f.bytes())); } store(l, x -> done(l.size())); }, w::oops));
    }
    void convert(String kind, int dpi) {
        settle(() -> { var list = S().sel.isEmpty() ? new ArrayList<Integer>() : w.picked(); if (list.isEmpty()) for (int i = 0; i < S().s.pages.size(); i++) list.add(i); var say = T("Converting…", "Converto…"); if (kind.equals("txt") || list.size() == 1) { var l = new ArrayList<Session.Out>(); w.<Integer>busy(say, step -> S().convert(kind, dpi, list, name(), step, l::add), n -> { if (n == 0) w.toast(T("There is no text: these pages are pictures.", "Non c’è testo: queste pagine sono immagini."), true); else store(l, x -> done(1)); }, w::oops); return; }
            w.folder(dir -> w.<Integer>busy(say, step -> S().convert(kind, dpi, list, name(), step, f -> Files.add(w, dir, f.name(), type(f.name()), f.data())), this::done, w::oops)); });
    }

    /** What will happen when saving, in words. */
    private View plan(Consumer<String> go) {
        var q = S().s.opts; var k = u().col(0); int hid = 0; for (var p : S().s.pages) if (p.hides()) hid++; boolean comments = false, signed = false; for (int i : S().files()) { var r = S().src.get(i).report; if (r != null) { comments |= r.comments > 0; signed |= r.signatures > 0; } }
        add(k, go, q.clean.info ? "circle-check" : "triangle-exclamation", "clean", q.clean.info ? T("Author, dates and hidden data removed", "Autore, date e dati nascosti eliminati") : T("Author, dates and hidden data stay in the file", "Autore, date e dati nascosti restano nel file"), q.clean.info ? "Ok" : "Warn"); if (!q.clean.comments && comments) add(k, go, "comments", "clean", T("Comments stay in the file", "I commenti restano nel file"), "Muted"); add(k, go, q.lock.on ? "lock" : "unlock", "lock", q.lock.on ? T("Encrypted with a password (AES-256)", "Cifrato con password (AES-256)") : T("No password: anyone who has the file can open it", "Senza password: chi ha il file può aprirlo"), q.lock.on ? "Ok" : "Muted"); if (hid > 0) add(k, go, "eraser", "hide", T(hid + " " + N(hid, "page", "pages") + " with blacked out parts, removed for good", hid + " " + N(hid, "pagina", "pagine") + " con parti oscurate, eliminate davvero"), "Ok");
        if (!q.pack.equals("none")) add(k, go, "compress", "pack", T("Compressed", "Compresso"), "Muted"); if (q.flat) add(k, go, "image", "pack", T("Every page becomes a picture", "Ogni pagina diventa un’immagine"), "Muted"); if (q.marks.num || q.marks.head || q.marks.water) add(k, go, "stamp", "marks", T("With page numbers, heading or watermark", "Con numeri di pagina, intestazione o filigrana"), "Muted"); if (!q.paper.isEmpty() || q.up > 1) add(k, go, "print", "sheet", q.up > 1 ? T(q.up + " pages on each sheet", q.up + " pagine per foglio") : T("All pages on the same paper size", "Tutte le pagine nello stesso formato"), "Muted"); if (signed) add(k, go, "signature", "clean", T("The digital signature inside will no longer be valid", "La firma digitale presente non sarà più valida"), "Warn"); return k;
    }
    private void add(LinearLayout k, Consumer<String> go, String icon, String tool, String text, String color) { Ui.add(k, 6, u().line("a*a", at(Ui.size(u().icon(icon, 15, color), 20, 20), 0, 0, 9, 0), u().text(text, 14), at(Ui.named(u().link(T("Change", "Cambia"), () -> go.accept(tool)), T("Change: ", "Cambia: ") + text), 8, 0, 0, 0))); }
    void save() {
        if (S().s.pages.isEmpty() || w.asking()) return; settle(() -> {
            var files = S().files(); var each = new boolean[1]; var shut = new Runnable[1]; int n = S().s.pages.size(); var f = u().field(S().s.name, v -> { }, "d-name", 100, "", 1); var in = u().col(16, u().labelled(T("File name", "Nome del file"), f), files.size() > 1 ? u().seg(false, v -> each[0] = v, "each", o(false, T("One PDF", "Un solo PDF")), o(true, T("One for each file", "Uno per ogni file"))) : null, u().text(T(n + " " + N(n, "page", "pages") + ". What happens when saving:", n + " " + N(n, "pagina", "pagine") + ". Cosa succede quando salvi:"), 14.4, true, "Text"), plan(t -> { shut[0].run(); w.go(t); w.openPanel(true); }));
            shut[0] = w.<Boolean>ask(T("Save", "Salva"), in, T("Save", "Salva"), "download", () -> true, r -> { if (r == null) return; var x = f.getText().toString().trim(); if (!x.isEmpty() && !x.equals(S().s.name)) { S().s.name = x; S().commit(); w.show(); } if (!ready()) return; if (each[0]) apart(files); else one(); }, null);
        });
    }
    private void apart(List<Integer> files) {
        var seen = new HashSet<String>(); var g = new ArrayList<Engine.Group>(); for (int s : files) { var x = Core.fileName(S().src.get(s).name); var y = x; for (int i = 2; !seen.add(y.toLowerCase(Locale.ROOT)); i++) y = x + " (" + i + ")"; var l = new ArrayList<Integer>(); for (int i = 0; i < S().s.pages.size(); i++) if (S().s.pages.get(i).s == s) l.add(i); g.add(new Engine.Group(y, l)); }
        w.<List<Engine.OutFile>>busy(T("Writing the files…", "Scrivo i file…"), step -> S().make(g, 0, false, true, step), r -> { var l = new ArrayList<Session.Out>(); for (var q : r) l.add(new Session.Out(q.name() + ".pdf", q.bytes())); store(l, x -> { S().dirty = false; done(l.size()); }); }, w::oops);
    }
    private void one() {
        whole(b -> w.create(name() + ".pdf", PDF, to -> w.<String>later(() -> { Files.write(w, to, b); return Files.name(w, to); }, nm -> { S().dirty = false; long a = S().before(); int less = a > 0 && !S().s.opts.pack.equals("none") && b.length < a ? (int) Math.round((1 - (double) b.length / a) * 100) : 0; w.tell(T("Saved", "Salvato"), nm + ", " + Core.size(b.length, Kit.it()) + (less > 0 ? T(", " + less + "% smaller", ", il " + less + "% in meno") : ""), T("What you opened has not been touched, unless you chose the same file.", "Quello che hai aperto non è stato toccato, a meno che tu non abbia scelto lo stesso file."), k -> { if (k == 1) w.share(to, PDF, nm); else if (k == 2) w.closeNow(); }, T("Keep working", "Continua a lavorare"), T("Share", "Condividi"), T("Close the document", "Chiudi il documento")); }, w::oops)));
    }
    void licences() { w.<Boolean>ask(T("Licences", "Licenze"), u().col(13, u().text("**Vault PDF Studio " + BuildConfig.VERSION_NAME + "**\nCopyright 2026 Diego Lacarbonara\nPolyForm Noncommercial 1.0.0 " + T("with additional permissions: the app is free for everybody, also at work.", "con permessi aggiuntivi: l’app è gratuita per tutti, anche per lavoro."), 14), u().hint(T("The icons are by Font Awesome Free (CC BY 4.0). The Liberation fonts, used in place of Helvetica, Times and Courier, have the SIL Open Font License 1.1. There are no other libraries: the pages are drawn by Android.", "Le icone sono di Font Awesome Free (CC BY 4.0). I caratteri Liberation, usati al posto di Helvetica, Times e Courier, hanno la licenza SIL Open Font License 1.1. Non ci sono altre librerie: le pagine le disegna Android.")), u().hint(T("The app asks for no permission and cannot use the internet.", "L’app non chiede nessun permesso e non può usare internet.")), u().link(T("Source code on GitHub", "Codice sorgente su GitHub"), () -> w.web("https://github.com/diegobruvhrpiugvjrigjtibjte/vault-pdf-studio"))), null, null, () -> true, r -> { }, null); }

    // ---------------------------------------------------------------- pictures and signature
    void put(Asset a, double width) { var id = Core.uid(); S().assets.put(id, a); double k = Math.min(width, w.S.page().dims()[0] * .7); var it = new Item("image"); it.img = id; it.w = k; it.h = k * a.look().getHeight() / a.look().getWidth(); w.openPanel(false); w.sheet.put(it, Double.NaN, 0); }
    void picture() { w.open(false, l -> { w.loading(T("Opening the picture", "Apro l’immagine")); w.<Asset>later(() -> { var raw = Files.read(w, l.get(0), Core.MAX_BYTES); var b = Droid.open(raw, true, 32_000_000); if (b == null) throw new PdfFail("damaged"); b = Droid.fit(b, 2400); return new Asset(Droid.pack(b, !(raw.length > 2 && (raw[0] & 255) == 0xFF && (raw[1] & 255) == 0xD8), .92), b); }, a -> { w.loading(null); put(a, 220); }, e -> { w.loading(null); w.oops(e instanceof java.io.IOException && !(e instanceof Files.TooLarge) ? new PdfFail("read") : e); }); }, "image/*"); }
    private static final int INK = 0xFF12256B;
    /** Drawn, written or from a photo; never kept. */
    void sign() {
        w.sheet.finish(true, false); var how = new String[]{"draw"}; var strokes = new ArrayList<List<PointF>>(); var photo = new Pixels[1]; var written = new String[]{""}; var file = new String[]{""}; var fam = Typeface.create("cursive", Typeface.NORMAL); var body = new FrameLayout(w); var look = new Runnable[1]; look[0] = () -> {
            body.removeAllViews(); View v; if (how[0].equals("draw")) { var pad = key(new Pad(w, strokes), "sg-pad"); v = u().col(4, pad, u().link(T("Clear", "Cancella"), () -> { strokes.clear(); pad.invalidate(); })); } else if (how[0].equals("type")) { var f = u().field(written[0], x -> written[0] = x, "sg-text", 60, "", 1); f.setTypeface(fam); f.setTextSize(28); if (!Kit.dark()) f.setTextColor(INK); Ui.tall(f, 68); v = u().labelled(T("Name", "Nome"), f); w.main.postDelayed(() -> w.type(f, false), 80); }
            else { var im = new ImageView(w); im.setAdjustViewBounds(true); im.setMaxHeight(dp(150)); if (photo[0] != null) im.setImageBitmap(Droid.show(photo[0])); var white = u().box(im, "#ffffff", 8, 10, "BorderStrong"); v = u().col(12, key(u().btn("image", T("Choose a picture", "Scegli un’immagine"), () -> w.open(false, l -> w.<Pixels>later(() -> { file[0] = Files.name(w, l.get(0)); return lift(Files.read(w, l.get(0), Core.MAX_BYTES)); }, p -> { photo[0] = p; look[0].run(); }, w::oops), "image/*")), "sg-pick"), u().hint(photo[0] == null ? T("A photo of the signature on white paper: the white is removed.", "Una foto della firma su carta bianca: il bianco viene tolto.") : file[0]), photo[0] != null ? white : null); } body.addView(v, new FrameLayout.LayoutParams(Ui.FULL, Ui.WRAP));
        }; look[0].run();
        w.<Pixels>ask(T("Your signature", "La tua firma"), u().col(16, u().seg(how[0], v -> { how[0] = v; w.hideKeys(); look[0].run(); }, "sg", o("draw", T("Draw", "Disegna")), o("type", T("Write", "Scrivi")), o("pic", T("Picture", "Immagine"))), body, u().hint(T("It stays in this window and disappears when you close it. It is a picture of a signature, not a digital signature with legal value.", "Resta in questa finestra e sparisce quando la chiudi. È l’immagine di una firma, non una firma digitale con valore legale."))), T("Put it on the page", "Mettila sulla pagina"), null, () -> {
            if (how[0].equals("pic")) return photo[0] == null ? null : trim(photo[0]); if (how[0].equals("draw") ? strokes.isEmpty() : Core.blank(written[0])) return null; var b = Bitmap.createBitmap(1200, 420, Bitmap.Config.ARGB_8888); var k = new Canvas(b); if (how[0].equals("draw")) paint(k, strokes); else { var p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG); p.setColor(INK); p.setTypeface(fam); float s = 170; p.setTextSize(s); var t = written[0].trim(); while (p.measureText(t) > 1140 && s > 20) p.setTextSize(s -= 8); var m = p.getFontMetrics(); k.drawText(t, 30, 210 - (m.ascent + m.descent) / 2, p); } var r = trim(Droid.read(b)); b.recycle(); return r;
        }, r -> { if (r == null) return; var b = Droid.show(r); put(new Asset(Droid.pack(b, true, 1), b), 170); }, null);
    }
    /** Ink without the paper. */
    private static Pixels lift(byte[] raw) { var b = Droid.open(raw, true, 16_000_000); if (b == null) throw new PdfFail("damaged"); var p = Droid.read(Droid.fit(b, 1200)); var s = p.rgba(); for (int i = 0; i < s.length; i += 4) { int r = s[i] & 255, g = s[i + 1] & 255, e = s[i + 2] & 255; double l = Math.min(r, Math.min(g, e)) * .5 + (r + g + e) / 6.0; int a = l > 200 ? 0 : l > 140 ? (int) Math.round((200 - l) / 60 * 255) : 255; s[i + 3] = (byte) Math.min(s[i + 3] & 255, a); } return p; }
    private static Pixels trim(Pixels p) { int W = p.w(), H = p.h(), a = W, b = H, k = -1, e = -1; var s = p.rgba(); for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) if ((s[(y * W + x) * 4 + 3] & 255) > 12) { a = Math.min(a, x); k = Math.max(k, x); b = Math.min(b, y); e = Math.max(e, y); } if (k < 0) return null; int w = k - a + 9, h = e - b + 9; var o = new byte[w * h * 4]; for (int y = b; y <= e; y++) System.arraycopy(s, (y * W + a) * 4, o, ((y - b + 4) * w + 4) * 4, (k - a + 1) * 4); return new Pixels(w, h, o); }
    /** The line is thinner when the hand is quick. */
    private static void paint(Canvas k, List<List<PointF>> strokes) {
        var p = new Paint(Paint.ANTI_ALIAS_FLAG); p.setColor(INK); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND); for (var s : strokes) { if (s.size() < 3) { p.setStyle(Paint.Style.FILL); k.drawCircle(s.get(0).x, s.get(0).y, 4, p); continue; } p.setStyle(Paint.Style.STROKE); for (int i = 1; i < s.size() - 1; i++) { var a = s.get(i - 1); var b = s.get(i); var e = s.get(i + 1); var q = new Path(); q.moveTo((a.x + b.x) / 2, (a.y + b.y) / 2); q.quadTo(b.x, b.y, (b.x + e.x) / 2, (b.y + e.y) / 2); p.setStrokeWidth((float) Math.max(3.5, 9 - Math.hypot(e.x - a.x, e.y - a.y) / 14)); k.drawPath(q, p); } }
    }
    static final class Pad extends View {
        private final List<List<PointF>> s; private final Paint q = new Paint(Paint.ANTI_ALIAS_FLAG); Pad(android.content.Context c, List<List<PointF>> s) { super(c); this.s = s; setLayoutParams(new LinearLayout.LayoutParams(Ui.FULL, dp(170))); setContentDescription(T("Draw your signature here", "Disegna qui la firma")); }
        private float k() { return getWidth() / 1200f; }
        @Override protected void onDraw(Canvas c) { q.setStyle(Paint.Style.FILL); q.setColor(Color.WHITE); c.drawRoundRect(1, 1, getWidth() - 1, getHeight() - 1, dp(10), dp(10), q); q.setStyle(Paint.Style.STROKE); q.setStrokeWidth(dp(1)); q.setColor(Kit.c("BorderStrong")); c.drawRoundRect(1, 1, getWidth() - 1, getHeight() - 1, dp(10), dp(10), q); q.setColor(0xFFCFD5DF); c.drawLine(dp(20), getHeight() * .76f, getWidth() - dp(20), getHeight() * .76f, q); c.scale(k(), k()); paint(c, s); }
        @Override public boolean onTouchEvent(MotionEvent e) { getParent().requestDisallowInterceptTouchEvent(true); switch (e.getActionMasked()) { case MotionEvent.ACTION_DOWN -> { var l = new ArrayList<PointF>(); l.add(new PointF(e.getX() / k(), e.getY() / k())); s.add(l); } case MotionEvent.ACTION_MOVE -> { if (s.isEmpty()) return true; var l = s.get(s.size() - 1); for (int i = 0; i <= e.getHistorySize(); i++) { float x = (i < e.getHistorySize() ? e.getHistoricalX(i) : e.getX()) / k(), y = (i < e.getHistorySize() ? e.getHistoricalY(i) : e.getY()) / k(); var z = l.get(l.size() - 1); if (Math.hypot(x - z.x, y - z.y) >= 1.5) l.add(new PointF(x, y)); } } default -> { } } invalidate(); return true; }
    }
}
