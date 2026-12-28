package com.vaultsemplice.kit;

import static com.vaultsemplice.kit.Kit.T;
import static com.vaultsemplice.kit.Kit.c;
import static com.vaultsemplice.kit.Kit.dp;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** The screen: under everything the work, above it short messages, questions and progress. */
public abstract class Shell extends Activity {
    public final Handler main = new Handler(Looper.getMainLooper()); public Ui ui; protected FrameLayout root, body; private FrameLayout layer, toasts; private View load; private TextView loadName; private boolean light = true;
    private static final Lane JOBS = new Lane("jobs", false);
    public boolean keyboard; public String lastToast = "";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(null); Kit.start(this); ui = new Ui(this); root = new FrameLayout(this); setContentView(root); if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false); else getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        getWindow().getAttributes().layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30 ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES; getWindow().setStatusBarContrastEnforced(false); getWindow().setNavigationBarContrastEnforced(false); root.setOnApplyWindowInsetsListener((v, i) -> { insets(i); return i; }); skin();
    }
    @SuppressWarnings("deprecation") private void insets(WindowInsets i) {
        int l, t, r, b; boolean kb; if (Build.VERSION.SDK_INT >= 30) { var q = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime()); l = q.left; t = q.top; r = q.right; b = q.bottom; kb = i.isVisible(WindowInsets.Type.ime()); } else { l = i.getSystemWindowInsetLeft(); t = i.getSystemWindowInsetTop(); r = i.getSystemWindowInsetRight(); b = i.getSystemWindowInsetBottom(); kb = b > dp(140); }
        root.setPadding(l, t, r, b); if (kb != keyboard) { keyboard = kb; main.post(this::keyboardMoved); }
    }
    protected void keyboardMoved() { }
    /** Everything again, in the language and in the colours chosen. */
    private void skin() {
        light = !Kit.dark(); getWindow().setBackgroundDrawable(new ColorDrawable(c("Bg"))); root.setBackgroundColor(c("Bg")); if (Build.VERSION.SDK_INT >= 30) { int m = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS; getWindow().getDecorView().getWindowInsetsController().setSystemBarsAppearance(light ? m : 0, m); } else { var d = getWindow().getDecorView(); int m = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR; d.setSystemUiVisibility(light ? d.getSystemUiVisibility() | m : d.getSystemUiVisibility() & ~m); }
        root.removeAllViews(); body = new FrameLayout(this); layer = new FrameLayout(this); toasts = new FrameLayout(this); for (var v : new View[]{body, layer, toasts}) root.addView(v, new FrameLayout.LayoutParams(Ui.FULL, Ui.FULL)); loadName = ui.line(ui.text("", 14, true, "Text")); var ic = ui.icon("rotate", 16, "Accent"); var spin = ObjectAnimator.ofFloat(ic, View.ROTATION, 0, 360).setDuration(1000); spin.setRepeatCount(ValueAnimator.INFINITE); spin.setInterpolator(null);
        load = ui.box(ui.row(11, ic, loadName), "Panel", 14, 12, "BorderStrong"); load.setVisibility(View.GONE); load.setElevation(dp(8)); load.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() { @Override public void onViewAttachedToWindow(View v) { spin.start(); } @Override public void onViewDetachedFromWindow(View v) { spin.cancel(); } }); root.addView(load, low());
    }
    private FrameLayout.LayoutParams low() { var p = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL); p.setMargins(dp(16), 0, dp(16), dp(92)); return p; }
    protected void prefer(String lang, String look) { Kit.choose(lang, look); skin(); rebuild(); }
    protected abstract void rebuild();
    @Override public void onConfigurationChanged(Configuration n) { super.onConfigurationChanged(n); Kit.start(this); if (light == Kit.dark()) skin(); if (!asking()) rebuild(); else { late = true; } }
    private boolean late;
    public int wide() { return Math.round(getResources().getConfiguration().screenWidthDp); }

    // ---------------------------------------------------------------- short messages
    private final Runnable hush = () -> toasts.removeAllViews();
    /** It does not take the touches: what is below can still be used. */
    public void toast(String text, boolean bad) {
        lastToast = text; toasts.removeAllViews(); var t = ui.text(text, 14, false, bad ? "#ffffff" : "ToastText"); var r = ui.line("a*", ui.icon(bad ? "triangle-exclamation" : "circle-check", 16, bad ? "#ffffff" : "ToastIcon"), Ui.at(t, 12, 0, 0, 0)); Ui.lp(t).width = Ui.WRAP; Ui.lp(t).weight = 0; r.setBackground(Ui.shape(bad ? 0xFFA3231D : c("Toast"), 11)); Ui.pad(r, 16, 12, 18, 12); r.setElevation(dp(8)); r.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); var at = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.TOP | Gravity.CENTER_HORIZONTAL); at.setMargins(dp(14), dp(66), dp(14), 0); toasts.addView(r, at); main.removeCallbacks(hush); main.postDelayed(hush, bad ? 7000 : 3500 + text.length() * 25L);
    }
    public void toast(String text) { toast(text, false); }
    public void loading(String name) { load.setVisibility(name == null ? View.GONE : View.VISIBLE); loadName.setText(name == null ? "" : name); }
    public boolean busyLoading() { return load.getVisibility() == View.VISIBLE; }

    // ---------------------------------------------------------------- questions
    private static final class Card { View v; Runnable back; }
    private final ArrayDeque<Card> cards = new ArrayDeque<>();
    public boolean asking() { return !cards.isEmpty(); }
    private Card raise(View card, double width, boolean low, Runnable back) {
        hideKeys(); hush.run(); var g = new FrameLayout(this); g.setBackgroundColor(c("Shade")); g.setClickable(true); if (back != null) g.setOnClickListener(v -> back.run()); card.setClickable(true); if (Build.VERSION.SDK_INT >= 28) g.setAccessibilityPaneTitle(" "); int w = getResources().getDisplayMetrics().widthPixels; var p = new FrameLayout.LayoutParams(Math.min(dp(width), w - dp(24)), Ui.WRAP, (low ? Gravity.BOTTOM : Gravity.CENTER_VERTICAL) | Gravity.CENTER_HORIZONTAL); p.setMargins(0, dp(12), 0, dp(12)); g.addView(card, p); layer.addView(g, new FrameLayout.LayoutParams(Ui.FULL, Ui.FULL)); g.setAlpha(0); g.animate().alpha(1).setDuration(130);
        var k = new Card(); k.v = g; k.back = back; cards.push(k); body.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS); return k;
    }
    private void lower(Card k) { if (!cards.remove(k)) return; hideKeys(); layer.removeView(k.v); if (!cards.isEmpty()) return; body.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO); if (late) { late = false; rebuild(); } }
    /** Not taller than the screen: the middle scrolls. */
    private View paper(View head, View middle, View foot) {
        var p = new LinearLayout(this) { @Override protected void onMeasure(int w, int h) { super.onMeasure(w, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(h), MeasureSpec.AT_MOST)); } }; p.setOrientation(LinearLayout.VERTICAL); p.setBackground(Ui.shape(c("Panel"), 17, c("BorderStrong"), 1)); p.setClipToOutline(true); p.setElevation(dp(16)); if (head != null) { p.addView(head); p.addView(ui.rule()); }
        var s = new ScrollView(this); s.addView(middle, new FrameLayout.LayoutParams(Ui.FULL, Ui.WRAP)); s.setFillViewport(false); p.addView(s, new LinearLayout.LayoutParams(Ui.FULL, Ui.WRAP, 1)); if (foot != null) { p.addView(ui.rule()); p.addView(foot); } return p;
    }
    /** A question. done answers with the result, or null when something is still missing; then has the answer, or null when it was closed. */
    public <R> Runnable ask(String title, View inside, String yes, String icon, Supplier<R> done, Consumer<R> then, EditText focus) {
        var k = new Card[1]; Consumer<R> end = r -> { lower(k[0]); then.accept(r); }; Runnable shut = () -> { if (cards.contains(k[0])) end.accept(null); }, go = () -> { var r = done.get(); if (r != null && cards.contains(k[0])) end.accept(r); }; var h = ui.line("*a", ui.h2(title), Ui.key(ui.ib("xmark", T("Close", "Chiudi"), shut), "x")); Ui.pad(h, 20, 8, 8, 8); Ui.pad(inside, 20, 18, 20, 20); LinearLayout foot = null; if (yes != null) { foot = new LinearLayout(this); foot.setGravity(Gravity.END); foot.addView(Ui.key(ui.btn(icon, yes, go, true), "main")); Ui.pad(foot, 20, 12, 20, 12); }
        k[0] = raise(paper(h, inside, foot), 520, false, null); k[0].back = shut; if (focus != null) { if (focus.getMaxLines() <= 1) Ui.enter(focus, android.view.inputmethod.EditorInfo.IME_ACTION_DONE, go); main.postDelayed(() -> type(focus, true), 180); } return shut;
    }
    public void sure(String title, String text, String yes, Runnable go) { this.<Boolean>ask(title, ui.text(text, 15), yes, null, () -> true, r -> { if (r != null) go.run(); }, null); }
    /** A short window with one icon and a few buttons; the answer is the number of the button, -1 when it is closed. */
    public void tell(String title, String text, String hint, Consumer<Integer> then, String... buttons) {
        var k = new Card[1]; Consumer<Integer> end = i -> { if (!cards.contains(k[0])) return; lower(k[0]); then.accept(i); }; var ic = ui.icon("check", 22, "OnAccent"); ic.setBackground(Ui.shape(c("Ok"), 28)); Ui.size(ic, 56, 56); Ui.lp(ic).gravity = Gravity.CENTER_HORIZONTAL; var l = new ArrayList<View>(List.of(ic)); var a = ui.text(title, 21, true, "Text"); var b = ui.text(text, 15); var e = ui.hint(hint); for (var t : new TextView[]{a, b, e}) { t.setGravity(Gravity.CENTER); l.add(t); } var row = new LinearLayout(this); row.setOrientation(LinearLayout.VERTICAL); for (int i = 0; i < buttons.length; i++) { int n = i; Ui.add(row, 8, Ui.key(ui.btn(null, buttons[i], () -> end.accept(n), i == 0), "tell-" + i)); } l.add(Ui.at(row, 0, 6, 0, 0)); Ui.lp(row).width = Ui.FULL;
        k[0] = raise(paper(null, Ui.pad(ui.col(13, l.toArray(new View[0])), 24, 26, 24, 22), null), 430, false, () -> end.accept(-1));
    }
    public record Row(String icon, String text, Runnable go, boolean off) { public Row(String icon, String text, Runnable go) { this(icon, text, go, false); } }
    /** What can be done with the thing held down; null is a line between two groups. */
    public void menu(String title, Row... rows) {
        var k = new Card[1]; Runnable shut = () -> lower(k[0]); var l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); if (title != null) l.addView(Ui.pad(ui.line(ui.text(title, 13, true, "Muted")), 18, 10, 18, 8)); for (var r : rows) { if (r == null) { l.addView(Ui.at(ui.rule(), 12, 5, 12, 5)); continue; } var v = ui.line("a*", Ui.size(ui.icon(r.icon, 16, "Muted"), 26, 26), Ui.at(ui.text(r.text, 15), 12, 0, 0, 0)); v.setBackground(Ui.press(Ui.shape(0, 10), 10)); Ui.pad(v, 14, 6, 14, 6); Ui.tall(v, 46); Ui.role(Ui.named(v, r.text), android.widget.Button.class, null); Ui.key(v, "menu-" + r.icon); Ui.off(v, r.off); l.addView(Ui.on(v, () -> { shut.run(); r.go.run(); })); }
        k[0] = raise(paper(null, Ui.pad(l, 6, 8, 6, 8), null), 420, true, shut);
    }
    /** What a long work can say while it goes on. */
    public final class Step { public volatile boolean stop; public volatile Runnable onStop; private final Consumer<Object[]> show; Step(Consumer<Object[]> show) { this.show = show; } public void say(String s, Double k) { check(); main.post(() -> show.accept(new Object[]{s, k})); } public void check() { if (stop) throw new CancellationException(); } void halt() { stop = true; var r = onStop; if (r != null) r.run(); } }
    public interface Work<R> { R run(Step s) throws Exception; }
    /** Long work: what it is doing, how far it is, a button to stop. */
    public <R> void busy(String text, Work<R> work, Consumer<R> then, Consumer<Exception> failed) {
        var t = ui.text(text, 15, true, "Text"); t.setGravity(Gravity.CENTER); var fill = new View(this); fill.setBackground(Ui.shape(c("Accent"), 4)); var track = new FrameLayout(this); track.setBackground(Ui.shape(c("Line"), 4)); track.addView(fill, new FrameLayout.LayoutParams(Ui.FULL, dp(8))); track.setClipToOutline(true); fill.setPivotX(0); var pulse = ObjectAnimator.ofFloat(fill, View.ALPHA, 1, .35f).setDuration(1100); pulse.setRepeatCount(ValueAnimator.INFINITE); pulse.setRepeatMode(ValueAnimator.REVERSE);
        Consumer<Object[]> show = a -> { t.setText((String) a[0]); var k = (Double) a[1]; fill.setScaleX(k == null ? 1 : (float) Math.min(1, Math.max(0, k))); if (k == null) { if (!pulse.isStarted()) pulse.start(); } else { pulse.cancel(); fill.setAlpha(1); } }; var s = new Step(show); show.accept(new Object[]{text, null}); var b = Ui.key(ui.btn(null, T("Stop", "Interrompi"), s::halt), "stop"); Ui.lp(b).gravity = Gravity.CENTER_HORIZONTAL; var card = raise(paper(null, Ui.pad(ui.col(18, t, track, b), 26), null), 380, false, null); card.back = s::halt;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); JOBS.run(() -> { s.check(); return work.run(s); }).whenComplete((r, e) -> main.post(() -> { pulse.cancel(); getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); lower(card); if (e != null) failed.accept(Lane.bare(e)); else then.accept(r); }));
    }
    /** Work of a moment, without a window. */
    public <R> void later(java.util.concurrent.Callable<R> work, Consumer<R> then, Consumer<Exception> failed) { JOBS.run(work).whenComplete((r, e) -> main.post(() -> { if (e != null) failed.accept(Lane.bare(e)); else then.accept(r); })); }
    /** The system button to go back. True when something was closed. */
    protected boolean shut() { if (cards.isEmpty()) return false; var b = cards.peek().back; if (b != null) b.run(); return true; }

    // ---------------------------------------------------------------- keyboard
    public void type(EditText t, boolean all) { if (!t.isAttachedToWindow()) return; t.requestFocus(); if (all) t.selectAll(); getSystemService(InputMethodManager.class).showSoftInput(t, 0); }
    public void hideKeys() { var f = getCurrentFocus(); ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(root.getWindowToken(), 0); if (f instanceof EditText) f.clearFocus(); }

    // ---------------------------------------------------------------- files, through the windows of the system
    /** Only for the tests: the answers in place of the windows of the system. */
    public static ArrayDeque<List<Uri>> answers;
    private Consumer<List<Uri>> waiting; private int code = 10;
    private void go(Intent i, Consumer<List<Uri>> then) { if (answers != null) { then.accept(answers.isEmpty() ? List.of() : answers.poll()); return; } waiting = then; try { startActivityForResult(i, ++code); } catch (ActivityNotFoundException e) { waiting = null; toast(T("This device has no app to choose files.", "Su questo dispositivo non c’è un’app per scegliere i file."), true); } }
    @Override protected void onActivityResult(int req, int res, Intent d) { super.onActivityResult(req, res, d); var w = waiting; if (req != code || w == null) return; waiting = null; var l = new java.util.LinkedHashSet<Uri>(); if (res == RESULT_OK && d != null) { if (d.getClipData() != null) Files.clip(d.getClipData(), l); if (d.getData() != null) l.add(d.getData()); } w.accept(new ArrayList<>(l)); }
    public void open(boolean many, Consumer<List<Uri>> then, String... types) { var i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(types.length == 1 ? types[0] : "*/*"); if (types.length > 1) i.putExtra(Intent.EXTRA_MIME_TYPES, types); if (many) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true); go(i, l -> { if (!l.isEmpty()) then.accept(l); }); }
    public void create(String name, String type, Consumer<Uri> then) { go(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type).putExtra(Intent.EXTRA_TITLE, name), l -> { if (!l.isEmpty()) then.accept(l.get(0)); }); }
    public void folder(Consumer<Uri> then) { go(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), l -> { if (!l.isEmpty()) then.accept(l.get(0)); }); }
    public void web(String url) { if (answers != null) return; try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (ActivityNotFoundException e) { toast(url); } }
    /** Gives a saved file to another app: the person chooses which one. */
    public void share(Uri u, String type, String name) { if (answers != null) return; var i = new Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, u).putExtra(Intent.EXTRA_TITLE, name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); i.setClipData(android.content.ClipData.newRawUri(name, u)); try { startActivity(Intent.createChooser(i, name)); } catch (RuntimeException e) { toast(T("It could not be shared.", "Non è stato possibile condividerlo."), true); } }
    public static View byKey(View v, String id) { return v.findViewWithTag(id); }
}
