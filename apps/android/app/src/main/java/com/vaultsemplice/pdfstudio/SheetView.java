package com.vaultsemplice.pdfstudio;

import static com.vaultsemplice.kit.Kit.T;
import static com.vaultsemplice.kit.Kit.c;
import static com.vaultsemplice.kit.Kit.dp;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.InputType;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.LeadingMarginSpan;
import android.text.style.LineHeightSpan;
import android.text.style.MetricAffectingSpan;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.OverScroller;
import android.widget.TextView;
import com.vaultsemplice.kit.Kit;
import com.vaultsemplice.kit.Ui;
import com.vaultsemplice.pdfstudio.Session.Pg;
import com.vaultsemplice.pdfstudio.core.Blocks;
import com.vaultsemplice.pdfstudio.core.Core;
import com.vaultsemplice.pdfstudio.core.Item;
import com.vaultsemplice.pdfstudio.core.PdfFail;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;

/** One page, large: here one writes, draws, moves, signs and changes the words of the document. */
final class SheetView extends FrameLayout {
    static final Set<String> DRAWN = Set.of("rect", "oval", "line", "arrow", "pen", "mark", "link");
    private final MainActivity w; String mode = "select", itemId; double zoom = 1; private double ox, oy, k = 1, fit = 1; String inkColor = "#d11a2a"; double inkLine = 2; double lastSize = 14; String lastFont = "sans", lastColor = "#111111"; boolean lastBold;
    private Bitmap pic; private String key = ""; private int have, turnNo; private boolean busy; private LinearLayout nav, bar, itemBar; private TextView where, percent; private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final ScaleGestureDetector pinch; private final OverScroller roll; private VelocityTracker speed; private final int slop; private final Runnable held = this::held;

    SheetView(MainActivity w) {
        super(w); this.w = w; setWillNotDraw(false); setClipChildren(true); slop = ViewConfiguration.get(w).getScaledTouchSlop(); roll = new OverScroller(w);
        pinch = new ScaleGestureDetector(w, new ScaleGestureDetector.SimpleOnScaleGestureListener() { private float x, y; @Override public boolean onScaleBegin(ScaleGestureDetector d) { x = d.getFocusX(); y = d.getFocusY(); return true; } @Override public boolean onScale(ScaleGestureDetector d) { ox += d.getFocusX() - x; oy += d.getFocusY() - y; x = d.getFocusX(); y = d.getFocusY(); zoomTo(zoom * d.getScaleFactor(), x, y); return true; } }); pinch.setQuickScaleEnabled(false); skin();
    }
    /** The buttons under the page, in the language and in the colours of now. */
    void skin() {
        for (var v : new View[]{nav, bar, itemBar}) if (v != null) removeView(v); setBackgroundColor(c("Alt")); var u = w.ui; where = u.text("", 14, true, "Text"); where.setGravity(Gravity.CENTER); Ui.pad(where, 6, 11, 6, 11); where.setMinWidth(dp(58)); Ui.on(Ui.key(where, "nav-n"), this::askPage); percent = u.text("", 13.5, true, "Text"); percent.setGravity(Gravity.CENTER); Ui.pad(percent, 2, 11, 2, 11); percent.setMinWidth(dp(48)); Ui.on(Ui.key(percent, "zoom-n"), () -> zoomTo(1, getWidth() / 2f, getHeight() / 2f)); Ui.role(percent, android.widget.Button.class, null); var line = Ui.size(new View(w), 1, 22); line.setBackgroundColor(c("Line"));
        nav = u.row(0, Ui.key(u.ib("chevron-left", T("Previous page", "Pagina precedente"), () -> turnTo(w.S.cur - 1), 15, 42), "nav-p"), where, Ui.key(u.ib("chevron-right", T("Next page", "Pagina successiva"), () -> turnTo(w.S.cur + 1), 15, 42), "nav-x"), Ui.at(line, 3, 0, 3, 0), Ui.key(u.ib("magnifying-glass-minus", T("Smaller", "Rimpicciolisci"), () -> zoomTo(zoom / 1.25, getWidth() / 2f, getHeight() / 2f), 15, 42), "zoom-o"), percent, Ui.key(u.ib("magnifying-glass-plus", T("Larger", "Ingrandisci"), () -> zoomTo(zoom * 1.25, getWidth() / 2f, getHeight() / 2f), 15, 42), "zoom-i"));
        itemBar = u.row(0, Ui.key(u.ib("sliders", T("Options", "Opzioni"), () -> w.openPanel(true), 16, 46), "it-more"), Ui.key(u.ib("clone", T("Duplicate", "Duplica"), () -> w.act("idup"), 16, 46), "it-dup"), Ui.key(u.ib("trash", T("Delete", "Elimina"), () -> w.act("idel"), 16, 46), "it-del"));
        var ok = u.btn("check", T("Done", "Fatto"), () -> finish(true, false), true); Ui.tall(ok, 42); Ui.pad(ok, 14, 6, 16, 6); bar = u.row(2, Ui.key(ok, "ed-ok"), Ui.key(u.ib("xmark", T("Cancel", "Annulla"), () -> finish(false, false), 16, 44), "ed-no"), Ui.key(u.ib("trash", T("Delete this text", "Elimina questo testo"), () -> finish(true, true), 15, 44), "ed-del"), Ui.key(u.ib("sliders", T("Options", "Opzioni"), () -> w.openPanel(true), 16, 44), "ed-more"));
        for (var v : new LinearLayout[]{nav, itemBar, bar}) { v.setBackground(Ui.shape(c("Panel"), 13, c("BorderStrong"), 1)); v.setElevation(dp(5)); v.setClickable(true); Ui.pad(v, 3); var p = new LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL); p.bottomMargin = dp(v == itemBar ? 66 : 9); addView(v, p); } bars(); invalidate();
    }
    private void bars() { if (nav == null) return; boolean e = ed != null; nav.setVisibility(e || w.keyboard ? GONE : VISIBLE); bar.setVisibility(e ? VISIBLE : GONE); boolean it = !e && it() != null && !w.big() && !w.panelOpen() && !w.keyboard; itemBar.setVisibility(it ? VISIBLE : GONE); }
    private void askPage() { var v = new String[]{""}; var f = Ui.key(w.ui.field("", x -> v[0] = x, "go-n", 5, (w.S.cur + 1) + " / " + w.S.s.pages.size(), 1), "go-n"); f.setInputType(InputType.TYPE_CLASS_NUMBER); w.<Integer>ask(T("Go to page", "Vai a pagina"), f, T("Go", "Vai"), null, () -> { try { int n = Integer.parseInt(v[0]); return n >= 1 && n <= w.S.s.pages.size() ? n : null; } catch (NumberFormatException e) { return null; } }, n -> { if (n != null) turnTo(n - 1); }, f); }

    Pg p() { return w.S.page(); }
    Item it() { var p = p(); if (p != null && itemId != null) for (var x : p.items) if (x.id.equals(itemId)) return x; return null; }
    Blocks.PageBlocks found() { var p = p(); return p != null && p.s >= 0 ? w.S.blocksNow.get(p.ver()) : null; }
    Blocks.PageBlocks words() { return w.tool.equals("edit") && mode.equals("select") ? found() : null; }
    boolean ready() { return pic != null || p() != null && p().s < 0; } boolean busy() { return busy; } void busy(boolean on) { busy = on; }
    /** Where a point of the page is in this view. */
    float[] spot(double x, double y) { return new float[]{(float) (ox + x * k), (float) (oy + y * k)}; }
    double scale() { return k; }

    // ---------------------------------------------------------------- how large, and where
    private int foot() { return dp(64); }
    void refresh() {
        var p = p(); if (p == null || getWidth() == 0 || getHeight() == 0) return; var d = p.dims(); int m = dp(12); double f = Math.max(.02, Math.min((getWidth() - 2 * m) / d[0], (getHeight() - foot() - 1.5 * m) / d[1])); if (ed != null) zoom = k / f; fit = f; k = fit * zoom; clamp(d); where.setText((w.S.cur + 1) + " / " + w.S.s.pages.size()); where.setContentDescription(T("Page ", "Pagina ") + (w.S.cur + 1) + T(" of ", " di ") + w.S.s.pages.size()); percent.setText(Math.round(zoom * 100) + "%"); percent.setContentDescription(T("Fit the page", "Adatta la pagina") + ", " + Math.round(zoom * 100) + "%"); setContentDescription(T("Page ", "Pagina ") + (w.S.cur + 1));
        int n = ++turnNo; var q = p.id + "," + p.total() + "," + p.ver(); if (!q.equals(key)) { if (!key.startsWith(p.id + "," + p.total() + ",")) pic = null; key = q; have = 0; } bars(); invalidate(); placeEd(); findText(p, n); int want = (int) Math.min(Math.min(3000, 4000 * d[0] / d[1]), Math.round(d[0] * k)); if (p.s < 0 || have >= want) return; w.main.postDelayed(() -> draw(p, q, want, n), have == 0 ? 1 : 90);
    }
    private void clamp(double[] d) { double pw = d[0] * k, ph = d[1] * k, m = dp(12), room = getHeight() - foot() - m; ox = pw <= getWidth() - 2 * m ? (getWidth() - pw) / 2 : Math.min(m, Math.max(getWidth() - m - pw, ox)); oy = ph <= room ? m / 2 + (room - ph) / 2 : Math.min(m, Math.max(getHeight() - foot() - ph, oy)); }
    private void draw(Pg p, String q, int want, int n) { if (n != turnNo) return; w.S.shot(p, want).whenComplete((b, e) -> w.main.post(() -> { if (!q.equals(key)) return; if (e != null) { w.oops(com.vaultsemplice.kit.Lane.bare(e)); return; } if (want < have) return; pic = b; have = want; invalidate(); })); }
    private void findText(Pg p, int n) { if (!w.tool.equals("edit") || p.s < 0 || w.S.blocksNow.containsKey(p.ver()) || w.S.src.get(p.s).picture && p.edits.isEmpty()) return; var v = p.ver(); w.main.postDelayed(() -> { if (n != turnNo || w.S.page() != p || !p.ver().equals(v)) return; w.S.blocksOf(p).whenComplete((b, e) -> w.main.post(() -> { if (b == null) return; w.S.known(v, b); if (w.tool.equals("edit") && w.S.page() == p && p.ver().equals(v)) { invalidate(); if (itemId == null && ed == null) w.panel(); } })); }, 90); }
    void turnTo(int i) { int to = Math.min(w.S.s.pages.size() - 1, Math.max(0, i)); if (to == w.S.cur) return; finish(true, false); w.S.cur = to; itemId = null; roll.forceFinished(true); oy = 1e6; refresh(); w.panel(); }
    void zoomTo(double z, float x, float y) { var p = p(); if (p == null) return; double a = (x - ox) / k, b = (y - oy) / k; zoom = Math.min(Math.max(5, ed != null ? 12 : 5), Math.max(.5, z)); k = fit * zoom; ox = x - a * k; oy = y - b * k; refresh(); }
    private void pan(double dx, double dy) { ox += dx; oy += dy; clamp(p().dims()); placeEd(); invalidate(); }
    @Override public void computeScroll() { if (roll.computeScrollOffset() && p() != null) { ox = roll.getCurrX(); oy = roll.getCurrY(); clamp(p().dims()); placeEd(); postInvalidateOnAnimation(); } }
    @Override protected void onSizeChanged(int a, int b, int c, int d) { super.onSizeChanged(a, b, c, d); if (isShown()) post(() -> { refresh(); if (ed != null) seeCaret(); }); }

    // ---------------------------------------------------------------- adding
    /** x, y: where on the page as it is seen; NaN is near the top. */
    Item put(Item it, double x, double y) {
        var p = p(); if (p.items.size() >= Core.MAX_ITEMS) { w.toast(T("At most " + Core.MAX_ITEMS + " items per page.", "Al massimo " + Core.MAX_ITEMS + " elementi per pagina."), true); return null; } var d = p.dims(); if (Double.isNaN(x)) { x = Math.min(d[0], Math.max(0, (getWidth() / 2.0 - ox) / k)); y = zoom > 1.05 ? (getHeight() * .4 - oy) / k : d[1] / 3; }
        var q = Core.fromView(Math.min(d[0], Math.max(0, x)), Math.min(d[1], Math.max(0, y)), p.total(), p.w, p.h); it.x = q[0]; it.y = q[1]; it.a = -p.total(); it.id = Core.uid(); p.items.add(it); itemId = it.id; mode = w.tool.equals("hide") ? "hide" : "select"; w.after(); return it;
    }
    void addText(String text, double x, double y) { var it = new Item("text"); it.text = text; it.size = lastSize; it.font = lastFont; it.bold = lastBold; it.color = lastColor; boolean sign = text.equals("✓") || text.equals("✗"); if (sign) { it.size = 18; it.font = "sans"; } Draw.fit(it); if (put(it, Double.isNaN(x) ? x : x + it.w / 2, y) != null && !sign) w.focusField("i-text", true); }

    // ---------------------------------------------------------------- the box where one changes the words of the document
    static final class Editor { Pg p; Blocks.PageBlocks data; Blocks.Block b; int i; final Blocks.Look o = new Blocks.Look(); Words t; boolean ready; double zoom, ox, oy; }
    Editor ed;
    private static final class Face extends MetricAffectingSpan { final int style; Typeface f; float size; int color; Face(int style) { this.style = style; } private void on(TextPaint p) { p.setTypeface(f); p.setTextSize(size); p.setLinearText(true); p.setSubpixelText(true); } @Override public void updateMeasureState(TextPaint p) { on(p); } @Override public void updateDrawState(TextPaint p) { on(p); p.setColor(color); } }
    /** Rows as far from each other as on the page, without adding up the rounding. */
    private static final class Lead implements LineHeightSpan { double lead; int asc; @Override public void chooseHeight(CharSequence s, int a, int b, int spanTop, int top, Paint.FontMetricsInt m) { int n = (int) Math.round(top / lead), h = (int) Math.max(1, Math.round((n + 1) * lead) - top); m.ascent = m.top = -asc; m.descent = m.bottom = h - asc; } }
    final class Words extends EditText {
        private final Lead lead = new Lead(); private LeadingMarginSpan first; private boolean own;
        Words(Blocks.Block b) {
            super(w); setBackground(null); setPadding(0, 0, 0, 0); setIncludeFontPadding(false); setFallbackLineSpacing(false); setLineSpacing(0, 1); setGravity(Gravity.TOP | Gravity.START); setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE); setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE); setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING); setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO); setSaveEnabled(false); setTextIsSelectable(true); setFocusableInTouchMode(true); setTag("txed"); setContentDescription(T("Text of the document", "Testo del documento"));
            var s = new SpannableStringBuilder(); for (var r : b.runs()) { int a = s.length(); s.append(r.text()); s.setSpan(new Face(r.s()), a, s.length(), Spanned.SPAN_EXCLUSIVE_INCLUSIVE); } setText(s, BufferType.EDITABLE); getText().setSpan(lead, 0, length(), Spanned.SPAN_INCLUSIVE_INCLUSIVE); addTextChangedListener(new Ui.Watch(x -> mend())); setSelection(length());
        }
        /** Letters just written get the look of the ones before them. */
        private void mend() { if (own) return; own = true; var e = getText(); int n = e.length(); for (int i = 0; i < n; ) { var f = e.getSpans(i, i + 1, Face.class); if (f.length > 0) { i = Math.max(i + 1, e.getSpanEnd(f[f.length - 1])); continue; } int z = i + 1; while (z < n && e.getSpans(z, z + 1, Face.class).length == 0) z++; int st = ed == null ? 0 : ed.b.main; if (i > 0) { var g = e.getSpans(i - 1, i, Face.class); if (g.length > 0) st = g[g.length - 1].style; } else if (z < n) st = e.getSpans(z, z + 1, Face.class)[0].style; e.setSpan(new Face(st), i, z, Spanned.SPAN_EXCLUSIVE_INCLUSIVE); i = z; } own = false; if (ed != null && ed.ready) { placeEd(); post(SheetView.this::seeCaret); w.edSay(); } }
        List<Blocks.Run> typed() { var e = getText(); var l = new ArrayList<Blocks.Run>(); int last = ed == null ? 0 : ed.b.main; var s = new StringBuilder(); int now = last; for (int i = 0; i < e.length(); i++) { var f = e.getSpans(i, i + 1, Face.class); int st = f.length > 0 ? f[f.length - 1].style : last; if (st != now && s.length() > 0) { l.add(new Blocks.Run(now, s.toString())); s.setLength(0); } now = last = st; char ch = e.charAt(i); if (ch != '\r') s.append(ch); } if (s.length() > 0) l.add(new Blocks.Run(now, s.toString())); return l; }
        @Override public boolean onTextContextMenuItem(int id) { return super.onTextContextMenuItem(id == android.R.id.paste ? android.R.id.pasteAsPlainText : id); }
        @Override public boolean onKeyDown(int code, KeyEvent e) { if (code == KeyEvent.KEYCODE_ESCAPE) { finish(false, false); return true; } if (e.isCtrlPressed() && (code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_S)) { finish(true, false); if (code == KeyEvent.KEYCODE_S) w.act("save"); return true; } return super.onKeyDown(code, e); }
        @Override protected void onSelectionChanged(int a, int b) { super.onSelectionChanged(a, b); if (ed != null && ed.ready) post(SheetView.this::seeCaret); }
    }
    /** x, y: the point touched on the page, to put the cursor there; NaN is at the end. */
    void editText(int i, double x, double y) {
        w.settled(() -> {
            var p = p(); if (p == null || ed != null) return; var d = w.S.blocksNow.get(p.ver()); if (d == null || i < 0 || i >= d.list.size()) return; var b = d.list.get(i); if (b.locked) { w.oops(new PdfFail("edit")); return; } itemId = null; w.openPanel(false); var e = new Editor(); e.p = p; e.data = d; e.b = b; e.i = i; e.zoom = zoom; e.ox = ox; e.oy = oy; ed = e;
            double least = dp(15) / Math.max(1, b.size); if (k < least) { double z = Math.min(12, least / fit); float cx = getWidth() / 2f, cy = getHeight() / 2f; if (!Double.isNaN(x)) { var s = spot(x, y); cx = s[0]; cy = s[1]; } zoomTo(z, cx, cy); }
            e.t = new Words(b); e.t.setBackgroundColor(ground(p, b)); addView(e.t, 0, new LayoutParams(dp(50), Ui.WRAP)); placeEd(); e.t.measure(MeasureSpec.makeMeasureSpec(e.t.getLayoutParams().width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)); e.t.layout(0, 0, e.t.getMeasuredWidth(), e.t.getMeasuredHeight());
            if (!Double.isNaN(x)) { var s = spot(x, y); double r = -Math.toRadians(e.t.getRotation()), dx = s[0] - e.t.getTranslationX(), dy = s[1] - e.t.getTranslationY(); int at = e.t.getOffsetForPosition((float) (dx * Math.cos(r) - dy * Math.sin(r)), (float) (dx * Math.sin(r) + dy * Math.cos(r))); if (at >= 0) e.t.setSelection(Math.min(at, e.t.length())); } e.ready = true; bars(); invalidate(); w.panel(); w.type(e.t, false); post(this::seeCaret);
        });
    }
    /** The colour behind the text: the one that most points of the page have there. */
    private int ground(Pg p, Blocks.Block b) {
        if (pic == null) return Color.WHITE; double z = pic.getWidth() / p.dims()[0]; var v = Core.toView(b.box.x(), b.box.y(), p.total(), p.w, p.h); double r = Math.toRadians(b.box.a() + p.total()), co = Math.abs(Math.cos(r)), si = Math.abs(Math.sin(r)), bw = (b.box.w() * co + b.box.h() * si) * z, bh = (b.box.w() * si + b.box.h() * co) * z; int W = pic.getWidth(), H = pic.getHeight(), x0 = (int) Math.min(W - 1, Math.max(0, v[0] * z - bw / 2)), y0 = (int) Math.min(H - 1, Math.max(0, v[1] * z - bh / 2)), pw = (int) Math.min(W - x0, Math.max(1, bw)), ph = (int) Math.min(H - y0, Math.max(1, bh));
        var n = new HashMap<Integer, int[]>(); var row = new int[pw]; int sy = Math.max(1, ph / 200), sx = Math.max(1, pw / 300); for (int y = 0; y < ph; y += sy) { pic.getPixels(row, 0, pw, x0, y0 + y, pw, 1); for (int x = 0; x < pw; x += sx) { int q = row[x]; n.computeIfAbsent(q & 0xFCFCFC, o -> new int[]{0, q})[0]++; } } int most = 0, col = Color.WHITE; for (var e : n.values()) if (e[0] > most) { most = e[0]; col = e[1]; } return 0xFF000000 | col;
    }
    void placeEd() {
        var e = ed; if (e == null || e.t == null || w.S.page() != e.p) return; var b = e.b; var o = e.o; var p = e.p; var t = e.t; var st = b.styles.get(b.main); double z = o.size != null ? o.size / st.size : 1, co = Math.cos(b.th), si = Math.sin(b.th), h = b.lines.get(0).t; var al = o.align != null ? o.align : b.align; var v = e.data.view; var q = Core.toView(b.left * co - h * si - v[0], v[3] - (b.left * si + h * co), p.total(), p.w, p.h);
        double in = al.equals("left") || al.equals("justify") ? b.indent * k : 0; int out = (int) Math.ceil(Math.max(0, -in)), pad = dp(3); t.setPadding(pad + out, pad, pad, pad); var lay = (LayoutParams) t.getLayoutParams(); int wide = (int) Math.ceil(Math.max(8, (b.limit - b.left) * k + 1)) + 2 * pad + out; if (lay.width != wide) { lay.width = wide; t.setLayoutParams(lay); }
        var x = t.getText(); for (var f : x.getSpans(0, x.length(), Face.class)) { var s = b.styles.get(f.style); var face = o.font != null ? Faces.std(o.font, o.bold, o.italic) : Faces.of(s.f); float size = (float) Math.max(1, s.size * z * k); int col = Kit.hex(o.color != null ? o.color : s.color); if (f.f != face || f.size != size || f.color != col) { f.f = face; f.size = size; f.color = col; x.setSpan(f, x.getSpanStart(f), x.getSpanEnd(f), x.getSpanFlags(f)); } }
        t.setTypeface(o.font != null ? Faces.std(o.font, o.bold, o.italic) : Faces.of(st.f)); t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, (float) Math.max(1, b.size * z * k)); double lead = Math.max(1, b.lead * z * k); int asc = (int) Math.round(Math.min(b.size * z * k * .95, Math.max(lead * .85, b.size * z * k * .75))); if (t.lead.lead != lead || t.lead.asc != asc) { t.lead.lead = lead; t.lead.asc = asc; x.setSpan(t.lead, 0, x.length(), Spanned.SPAN_INCLUSIVE_INCLUSIVE); }
        if (t.first != null) x.removeSpan(t.first); t.first = new LeadingMarginSpan.Standard((int) Math.round(in), 0); x.setSpan(t.first, 0, x.length(), Spanned.SPAN_INCLUSIVE_INCLUSIVE); t.setGravity(Gravity.TOP | (al.equals("center") ? Gravity.CENTER_HORIZONTAL : al.equals("right") ? Gravity.END : Gravity.START)); int ink = Kit.hex(o.color != null ? o.color : st.color); t.setTextColor(ink); t.setHighlightColor(0x401F5EFF);
        double r = Math.toRadians(b.box.a() + p.total()), dx = -(pad + out), dy = -(pad + asc); t.setPivotX(0); t.setPivotY(0); t.setRotation((float) Math.toDegrees(r)); t.setTranslationX((float) (ox + q[0] * k + dx * Math.cos(r) - dy * Math.sin(r))); t.setTranslationY((float) (oy + q[1] * k + dx * Math.sin(r) + dy * Math.cos(r)));
    }
    /** The place where one is writing must be above the keyboard and inside the screen. */
    private void seeCaret() {
        var e = ed; if (e == null || e.t == null || e.t.getLayout() == null || !e.t.hasFocus()) return; var t = e.t; int at = Math.max(0, t.getSelectionEnd()), line = t.getLayout().getLineForOffset(at); double r = Math.toRadians(t.getRotation()), lx = t.getPaddingLeft() + t.getLayout().getPrimaryHorizontal(at), top = t.getPaddingTop() + t.getLayout().getLineTop(line), low = t.getPaddingTop() + t.getLayout().getLineBottom(line); double x = t.getTranslationX() + lx * Math.cos(r) - low * Math.sin(r), y = t.getTranslationY() + lx * Math.sin(r) + low * Math.cos(r), y0 = t.getTranslationY() + lx * Math.sin(r) + top * Math.cos(r); int m = dp(26); double dx = x < m ? m - x : x > getWidth() - m ? getWidth() - m - x : 0, dy = y0 < m / 2.0 ? m / 2.0 - y0 : y > getHeight() - foot() - dp(6) ? getHeight() - foot() - dp(6) - y : 0; if (dx == 0 && dy == 0) return; roll.forceFinished(true); pan(dx, dy);
    }
    Blocks.Change result() { return ed == null || !ed.ready ? null : Blocks.rewrite(ed.b, ed.t.typed(), ed.o); }
    /** Closes the box; the page is written again only if something changed. */
    void finish(boolean ok, boolean del) {
        var e = ed; if (e == null) return; Blocks.Change r = null; try { r = del ? Blocks.gone(e.b) : ok ? result() : null; } catch (RuntimeException x) { w.oops(x); } ed = null; if (e.t != null) { w.hideKeys(); e.t.clearFocus(); e.t.setCursorVisible(false); e.t.setFocusable(false); } zoom = e.zoom; k = fit * zoom; ox = e.ox; oy = e.oy; Runnable off = () -> { removeView(e.t); invalidate(); };
        if (r == null) { off.run(); if (p() != null && isShown()) { refresh(); w.panel(); } return; } var c = r; if (e.t != null) { ed = e; placeEd(); ed = null; } refresh(); w.change(e.p, e.data, List.of(r), !r.none.isEmpty(), () -> { off.run(); if (!c.none.isEmpty()) w.toast(T("Left out: ", "Lettere saltate: ") + MainActivity.few(c.none), true); }); w.panel();
    }

    // ---------------------------------------------------------------- drawing
    private void frame(Canvas cv, Pg p, double x, double y, double a) { var v = Core.toView(x, y, p.total(), p.w, p.h); cv.translate((float) v[0], (float) v[1]); cv.rotate((float) (a + p.total())); }
    @Override protected void onDraw(Canvas cv) {
        var p = p(); if (p == null) return; var d = p.dims(); float l = (float) ox, t = (float) oy, r = (float) (ox + d[0] * k), b = (float) (oy + d[1] * k); paint.reset(); paint.setFlags(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG); for (int i = 3; i > 0; i--) { paint.setColor(i == 1 ? 0x2E0B1220 : 0x0E0B1220); float q = dp(i); cv.drawRoundRect(l - q, t - q + dp(1), r + q, b + q, q, q, paint); }
        cv.save(); cv.clipRect(l, t, r, b); cv.drawColor(Color.WHITE); paint.setColor(Color.WHITE); if (pic != null) cv.drawBitmap(pic, null, new RectF(l, t, r, b), paint); cv.translate(l, t); cv.scale((float) k, (float) k); float u = (float) (dp(1) / k); var ws = words(); if (ws != null) for (int i = 0; i < ws.list.size(); i++) {
            boolean mv = drag != null && drag.kind.equals("words") && drag.i == i && drag.lifted; if (ed != null && ed.data == ws && ed.i == i) continue; var q = ws.list.get(i).box; cv.save(); if (mv) cv.translate((float) (drag.tx - drag.x), (float) (drag.ty - drag.y)); frame(cv, p, q.x(), q.y(), q.a()); var box = new RectF((float) -q.w() / 2 - 1.5f, (float) -q.h() / 2 - .5f, (float) q.w() / 2 + 1.5f, (float) q.h() / 2 + .5f); if (mv) { paint.setStyle(Paint.Style.FILL); paint.setColor(0x221F5EFF); cv.drawRoundRect(box, 1.5f, 1.5f, paint); } paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(mv ? 1.5f * u : u); paint.setColor(mv ? Draw.BLUE : 0x471F5EFF); cv.drawRoundRect(box, 1.5f, 1.5f, paint); cv.restore();
        }
        Draw.items(cv, p.items, w.S.assets, p.w, p.h, p.total()); Draw.items(cv, w.S.marksOf(p, w.S.cur), w.S.assets, p.w, p.h, p.total()); cv.restore(); var it = it(); if (it == null || !w.tool.equals("edit") && !w.tool.equals("hide")) return;
        cv.save(); cv.translate(l, t); cv.scale((float) k, (float) k); frame(cv, p, it.x, it.y, it.a); float hw = (float) it.w / 2, hh = (float) it.h / 2, big = 7.5f * u; if (it.t.equals("line") || it.t.equals("arrow")) for (int q : new int[]{-1, 1}) knob(cv, q * hw, 0, big, u); else { paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.5f * u); paint.setColor(Draw.BLUE); cv.drawRect(-hw - 2 * u, -hh - 2 * u, hw + 2 * u, hh + 2 * u, paint); knob(cv, hw + 2 * u, hh + 2 * u, big, u); } cv.restore();
    }
    private void knob(Canvas cv, float x, float y, float r, float u) { paint.setStyle(Paint.Style.FILL); paint.setColor(Color.WHITE); cv.drawCircle(x, y, r, paint); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2 * u); paint.setColor(Draw.BLUE); cv.drawCircle(x, y, r, paint); }

    // ---------------------------------------------------------------- what is under the finger
    private static double[] local(Pg p, double x, double y, double a, double px, double py) { var v = Core.toView(x, y, p.total(), p.w, p.h); double r = -Math.toRadians(a + p.total()), dx = px - v[0], dy = py - v[1]; return new double[]{dx * Math.cos(r) - dy * Math.sin(r), dx * Math.sin(r) + dy * Math.cos(r)}; }
    private static double away(double x, double y, double ax, double ay, double bx, double by) { double dx = bx - ax, dy = by - ay, l = dx * dx + dy * dy, t = l == 0 ? 0 : Math.min(1, Math.max(0, ((x - ax) * dx + (y - ay) * dy) / l)); return Math.hypot(x - ax - t * dx, y - ay - t * dy); }
    private Item hit(Pg p, double x, double y) {
        double near = dp(12) / k; for (int i = p.items.size() - 1; i >= 0; i--) {
            var it = p.items.get(i); var q = local(p, it.x, it.y, it.a, x, y); double a = it.w / 2, b = it.h / 2, tol = Math.max(near, it.line / 2); boolean in = switch (it.t) {
                case "line", "arrow" -> away(q[0], q[1], -a, 0, a, 0) <= tol; case "rect" -> Math.abs(q[0]) <= a + tol && Math.abs(q[1]) <= b + tol && (Math.abs(q[0]) >= a - tol || Math.abs(q[1]) >= b - tol); case "oval" -> Math.abs(Math.hypot(q[0] / a, q[1] / b) - 1) * Math.min(a, b) <= tol;
                case "pen" -> { boolean on = false; if (it.pts != null) for (int j = 1; j < it.pts.size() && !on; j++) { var s = it.pts.get(j - 1); var e = it.pts.get(j); on = away(q[0], q[1], s[0] * it.w, s[1] * it.h, e[0] * it.w, e[1] * it.h) <= tol; } yield on; } default -> { double more = Math.max(0, dp(18) / k - Math.min(a, b)); yield Math.abs(q[0]) <= a + Math.min(more, near) && Math.abs(q[1]) <= b + Math.min(more, near); } }; if (in) return it;
        } return null;
    }
    private int word(Pg p, double x, double y) { var ws = words(); if (ws == null) return -1; double near = dp(5) / k; for (int pass = 0; pass < 2; pass++) for (int i = ws.list.size() - 1; i >= 0; i--) { var b = ws.list.get(i).box; var q = local(p, b.x(), b.y(), b.a(), x, y); if (Math.abs(q[0]) <= b.w() / 2 + pass * near + 1.5 && Math.abs(q[1]) <= b.h() / 2 + pass * near + .5) return i; } return -1; }
    private int grip(Pg p, double x, double y) { var it = it(); if (it == null) return 0; var q = local(p, it.x, it.y, it.a, x, y); double r = dp(20) / k; if (it.t.equals("line") || it.t.equals("arrow")) { for (int s : new int[]{1, -1}) if (Math.hypot(q[0] - s * it.w / 2, q[1]) < r) return s; return 0; } return Math.hypot(q[0] - it.w / 2, q[1] - it.h / 2) < r ? 2 : 0; }

    // ---------------------------------------------------------------- fingers
    private static final class Drag { String kind = ""; Item it; double x, y, cx, cy, tx, ty, fx, fy, w, h, size; int q, i; boolean moved, lifted; List<double[]> pts = new ArrayList<>(); }
    private Drag drag; private float dx0, dy0, lx, ly; private long tapAt; private float tapX, tapY; private boolean many;
    @Override public boolean onInterceptTouchEvent(MotionEvent e) { if (e.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN) { if (ed != null && ed.t != null) ed.t.cancelLongPress(); return true; } return false; }
    @Override public boolean onTouchEvent(MotionEvent e) {
        var p = p(); if (p == null || busy) return true; if (speed == null) speed = VelocityTracker.obtain(); speed.addMovement(e); pinch.onTouchEvent(e); float x = e.getX(), y = e.getY(); double px = (x - ox) / k, py = (y - oy) / k; boolean edit = w.tool.equals("edit") || w.tool.equals("hide");
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> { roll.forceFinished(true); many = false; dx0 = lx = x; dy0 = ly = y; drag = ed == null && edit ? start(p, px, py) : pan(); if (drag.kind.equals("words") || drag.kind.equals("pan")) postDelayed(held, ViewConfiguration.getLongPressTimeout()); }
            case MotionEvent.ACTION_POINTER_DOWN -> { removeCallbacks(held); many = true; stop(p); }
            case MotionEvent.ACTION_MOVE -> { if (many || drag == null) return true; if (!drag.moved) { if (Math.hypot(x - dx0, y - dy0) < slop) return true; removeCallbacks(held); drag.moved = true; if (drag.kind.equals("words") && !drag.lifted) drag = pan(); drag.moved = true; if (drag.kind.equals("pan")) { lx = x; ly = y; } } if (drag.kind.equals("pan")) { pan(x - lx, y - ly); lx = x; ly = y; } else { for (int i = 0; drag.kind.equals("new") && mode.equals("pen") && i < e.getHistorySize(); i++) to(p, (e.getHistoricalX(i) - ox) / k, (e.getHistoricalY(i) - oy) / k, false); to(p, px, py, (e.getMetaState() & KeyEvent.META_SHIFT_ON) != 0); } }
            case MotionEvent.ACTION_UP -> { removeCallbacks(held); var d = drag; drag = null; if (!many && d != null) end(p, d, x, y, px, py, e); else if (many) refresh(); speed.recycle(); speed = null; }
            case MotionEvent.ACTION_CANCEL -> { removeCallbacks(held); stop(p); speed.recycle(); speed = null; }
            default -> { }
        } return true;
    }
    private static Drag pan() { var d = new Drag(); d.kind = "pan"; return d; }
    private Drag start(Pg p, double x, double y) {
        var d = new Drag(); d.x = d.tx = x; d.y = d.ty = y; int g = grip(p, x, y); var it = it(); if (g != 0) { d.it = it; d.q = g; var v = Core.toView(it.x, it.y, p.total(), p.w, p.h); d.cx = v[0]; d.cy = v[1]; d.w = it.w; d.h = it.h; d.size = it.size; double r = Math.toRadians(it.a + p.total()); if (Math.abs(g) == 1) { d.kind = "end"; d.fx = v[0] - g * it.w / 2 * Math.cos(r); d.fy = v[1] - g * it.w / 2 * Math.sin(r); } else d.kind = "size"; return d; }
        if (!DRAWN.contains(mode)) { var h = hit(p, x, y); if (h != null) { d.kind = "move"; d.it = h; var v = Core.toView(h.x, h.y, p.total(), p.w, p.h); d.cx = v[0]; d.cy = v[1]; return d; } } if (mode.equals("text")) { d.kind = "pan"; return d; } if (mode.equals("hide") || DRAWN.contains(mode)) { d.kind = "new"; d.pts.add(new double[]{x, y}); return d; } d.i = word(p, x, y); d.kind = d.i >= 0 ? "words" : "pan"; return d;
    }
    /** Held down without moving: the paragraph can be taken somewhere else, or there is a menu. */
    private void held() { var d = drag; if (d == null || d.moved) return; performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); d.lifted = true; d.moved = false; if (d.kind.equals("pan")) { drag = null; many = true; if (ed == null) w.pageMenu(false); } else invalidate(); }
    private static void set(Pg p, Item it, double x, double y) { var q = Core.fromView(x, y, p.total(), p.w, p.h); it.x = q[0]; it.y = q[1]; }
    private static void seg(Pg p, Item it, double ax, double ay, double bx, double by) { it.w = Math.max(1, Math.hypot(bx - ax, by - ay)); it.h = 1; it.a = Math.toDegrees(Math.atan2(by - ay, bx - ax)) - p.total(); set(p, it, (ax + bx) / 2, (ay + by) / 2); }
    private static double[] snap(boolean on, double ax, double ay, double bx, double by) { if (!on) return new double[]{bx, by}; double s = Math.PI / 12, r = Math.round(Math.atan2(by - ay, bx - ax) / s) * s, l = Math.hypot(bx - ax, by - ay); return new double[]{ax + l * Math.cos(r), ay + l * Math.sin(r)}; }
    private static double in(double v, double a, double b) { return Math.min(b, Math.max(a, v)); }
    private void to(Pg p, double x, double y, boolean shift) {
        var d = drag; var s = p.dims(); double W = s[0], H = s[1]; switch (d.kind) {
            case "words" -> { d.tx = x; d.ty = y; } case "end" -> { var z = snap(shift, d.fx, d.fy, x, y); if (d.q > 0) seg(p, d.it, d.fx, d.fy, z[0], z[1]); else seg(p, d.it, z[0], z[1], d.fx, d.fy); } case "move" -> { if (!d.it.id.equals(itemId)) { itemId = d.it.id; bars(); } set(p, d.it, in(d.cx + x - d.x, 0, W), in(d.cy + y - d.y, 0, H)); }
            case "size" -> { var it = d.it; double r = Math.toRadians(it.a + p.total()), dx = x - d.x, dy = y - d.y, nw = Math.max(6, d.w + dx * Math.cos(r) + dy * Math.sin(r)), nh = Math.max(4, d.h - dx * Math.sin(r) + dy * Math.cos(r)); if (it.t.equals("text") || it.t.equals("image")) { double z = Math.max(.05, Math.max(nw / d.w, nh / d.h)); nw = d.w * z; nh = d.h * z; if (it.t.equals("text")) { it.size = Math.round(in(d.size * z, 4, 300) * 10) / 10.0; Draw.fit(it); nw = it.w; nh = it.h; } } it.w = nw; it.h = nh; double ax = (nw - d.w) / 2, ay = (nh - d.h) / 2; set(p, it, d.cx + ax * Math.cos(r) - ay * Math.sin(r), d.cy + ax * Math.sin(r) + ay * Math.cos(r)); }
            case "new" -> {
                if (d.it == null) { if (p.items.size() >= Core.MAX_ITEMS) return; d.it = new Item(mode); d.it.a = -p.total(); d.it.w = d.it.h = 1; if (mode.equals("mark")) d.it.color = "#ffe04d"; else if (Draw.LINES.contains(mode)) { d.it.color = inkColor; d.it.line = inkLine; } p.items.add(d.it); itemId = d.it.id; } var it = d.it;
                if (it.t.equals("line") || it.t.equals("arrow")) { var z = snap(shift, d.x, d.y, x, y); seg(p, it, d.x, d.y, z[0], z[1]); }
                else if (it.t.equals("pen")) { var last = d.pts.get(d.pts.size() - 1); if (d.pts.size() < 4000 && Math.hypot(x - last[0], y - last[1]) > .8) d.pts.add(new double[]{in(x, 0, W), in(y, 0, H)}); double a = 1e9, b = 1e9, c = -1e9, e = -1e9; for (var q : d.pts) { a = Math.min(a, q[0]); c = Math.max(c, q[0]); b = Math.min(b, q[1]); e = Math.max(e, q[1]); } double nw = Math.max(1, c - a), nh = Math.max(1, e - b); it.w = nw; it.h = nh; var l = new ArrayList<double[]>(); for (var q : d.pts) l.add(new double[]{Math.round(((q[0] - a) / nw - .5) * 1e4) / 1e4, Math.round(((q[1] - b) / nh - .5) * 1e4) / 1e4}); it.pts = l; set(p, it, a + nw / 2, b + nh / 2); }
                else { double x1 = Math.max(0, Math.min(d.x, x)), y1 = Math.max(0, Math.min(d.y, y)), x2 = Math.min(W, Math.max(d.x, x)), y2 = Math.min(H, Math.max(d.y, y)); it.w = Math.max(2, x2 - x1); it.h = Math.max(2, y2 - y1); set(p, it, (x1 + x2) / 2, (y1 + y2) / 2); }
            } default -> { }
        } invalidate();
    }
    /** A second finger, or the system, takes over: what was half done goes back. */
    private void stop(Pg p) { var d = drag; drag = null; if (d == null) return; if (d.kind.equals("new") && d.it != null) { p.items.remove(d.it); itemId = null; } else if (d.moved && (d.kind.equals("move") || d.kind.equals("size") || d.kind.equals("end"))) w.S.commit(); invalidate(); }
    private void end(Pg p, Drag d, float x, float y, double px, double py, MotionEvent e) {
        if (!d.moved && !d.lifted) { performClick(); tap(p, d, x, y, px, py, e); return; }
        switch (d.kind) {
            case "pan" -> { speed.computeCurrentVelocity(1000); float vx = speed.getXVelocity(), vy = speed.getYVelocity(); var s = p.dims(); boolean wideFits = s[0] * k <= getWidth() - 2 * dp(12) + 1; if (wideFits && ed == null && Math.abs(vx) > dp(500) && Math.abs(vx) > 1.6 * Math.abs(vy) && Math.abs(x - dx0) > dp(50)) { turnTo(w.S.cur + (vx < 0 ? 1 : -1)); return; } roll.fling((int) ox, (int) oy, (int) vx, (int) vy, (int) Math.min(ox, getWidth() - s[0] * k - dp(12)), (int) Math.max(ox, dp(12)), (int) Math.min(oy, getHeight() - foot() - s[1] * k), (int) Math.max(oy, dp(12))); postInvalidateOnAnimation(); }
            case "words" -> { var t = words(); if (t == null) return; if (!d.moved) { invalidate(); w.wordMenu(d.i); return; } var a = Core.fromView(d.x, d.y, p.total(), p.w, p.h); var z = Core.fromView(d.tx, d.ty, p.total(), p.w, p.h); w.change(p, t, List.of(Blocks.shift(t.list.get(d.i), z[0] - a[0], a[1] - z[1])), false, null); invalidate(); }
            default -> { if (d.kind.equals("new") && w.tool.equals("edit")) { if (mode.equals("pen")) itemId = null; else mode = "select"; } w.S.commit(); refresh(); w.panel(); w.rail(); if (d.kind.equals("new") && d.it != null && d.it.t.equals("link")) w.focusField("i-url", false); }
        }
    }
    private void tap(Pg p, Drag d, float x, float y, double px, double py, MotionEvent e) {
        boolean twice = e.getEventTime() - tapAt < ViewConfiguration.getDoubleTapTimeout() && Math.hypot(x - tapX, y - tapY) < dp(30); tapAt = twice ? 0 : e.getEventTime(); tapX = x; tapY = y; if (ed != null) { finish(true, false); return; }
        if (d.kind.equals("move")) { if (twice && d.it.t.equals("text")) { w.focusField("i-text", true); return; } itemId = d.it.id; refresh(); w.panel(); return; } if (d.kind.equals("words")) { itemId = null; editText(d.i, px, py); return; } if (d.kind.equals("size") || d.kind.equals("end")) return; if (mode.equals("text")) { mode = "select"; addText(T("Text", "Testo"), px, py); return; } if (itemId != null) { itemId = null; refresh(); w.panel(); return; } if (twice) zoomTo(zoom > 1.05 ? 1 : 2.5, x, y);
    }
    @Override public boolean performClick() { return super.performClick(); }
    @Override public boolean onGenericMotionEvent(MotionEvent e) { if (e.getActionMasked() != MotionEvent.ACTION_SCROLL || p() == null) return super.onGenericMotionEvent(e); float v = e.getAxisValue(MotionEvent.AXIS_VSCROLL); if ((e.getMetaState() & KeyEvent.META_CTRL_ON) != 0) zoomTo(zoom * (v > 0 ? 1.12 : .89), e.getX(), e.getY()); else pan(-e.getAxisValue(MotionEvent.AXIS_HSCROLL) * dp(56), v * dp(56)); return true; }
}
