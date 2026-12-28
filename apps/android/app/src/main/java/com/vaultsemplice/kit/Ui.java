package com.vaultsemplice.kit;

import static com.vaultsemplice.kit.Kit.T;
import static com.vaultsemplice.kit.Kit.c;
import static com.vaultsemplice.kit.Kit.dp;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

/** The pieces of the interface: the same shapes, words and icons as the site. */
public final class Ui {
    private final Context x;
    public Ui(Context c) { x = c; }
    public static final int FULL = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    public static final Typeface SEMI = Typeface.create(Typeface.SANS_SERIF, 600, false);
    public record Opt<V>(V v, String text, String hint) { public Opt(V v, String text) { this(v, text, null); } }
    public static <V> Opt<V> o(V v, String text) { return new Opt<>(v, text); }
    public static <V> Opt<V> o(V v, String text, String hint) { return new Opt<>(v, text, hint); }

    // ---------------------------------------------------------------- small helpers
    public static <V extends View> V key(V v, String id) { v.setTag(id); return v; }
    public static <V extends View> V named(V v, String name) { v.setContentDescription(name); return v; }
    public static <V extends View> V tip(V v, String name) { v.setContentDescription(name); v.setTooltipText(name); return v; }
    public static <V extends View> V pad(V v, double l, double t, double r, double b) { v.setPadding(dp(l), dp(t), dp(r), dp(b)); return v; }
    public static <V extends View> V pad(V v, double a) { return pad(v, a, a, a, a); }
    public static <V extends View> V size(V v, double w, double h) { v.setLayoutParams(new LinearLayout.LayoutParams(w < 0 ? (int) w : dp(w), h < 0 ? (int) h : dp(h))); return v; }
    public static LinearLayout.LayoutParams lp(View v) { if (v.getLayoutParams() instanceof LinearLayout.LayoutParams p) return p; var p = new LinearLayout.LayoutParams(WRAP, WRAP); v.setLayoutParams(p); return p; }
    /** Space around, in dp. */
    public static <V extends View> V at(V v, double l, double t, double r, double b) { lp(v).setMargins(dp(l), dp(t), dp(r), dp(b)); return v; }
    public static <V extends View> V tall(V v, double h) { v.setMinimumHeight(dp(h)); return v; }
    public static <V extends View> V on(V v, Runnable go) { v.setOnClickListener(q -> go.run()); return v; }
    public static <V extends View> V off(V v, boolean off) { v.setEnabled(!off); v.setAlpha(off ? .38f : 1); return v; }
    public static void drop(View v) { if (v != null && v.getParent() instanceof ViewGroup g) g.removeView(v); }
    /** What a screen reader says it is. */
    public static <V extends View> V role(V v, Class<?> like, Boolean picked) {
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() { @Override public void onInitializeAccessibilityNodeInfo(View h, AccessibilityNodeInfo i) { super.onInitializeAccessibilityNodeInfo(h, i); i.setClassName(like.getName()); if (picked != null) { i.setCheckable(true); i.setChecked(h.isSelected()); } } }); return v;
    }
    public static GradientDrawable shape(int fill, double round, int line, double wide) { var d = new GradientDrawable(); d.setColor(fill); d.setCornerRadius(dp(round)); if (line != 0) d.setStroke(Math.max(1, dp(wide)), line); return d; }
    public static GradientDrawable shape(int fill, double round) { return shape(fill, round, 0, 0); }
    public static Drawable press(Drawable d, double round) { return new RippleDrawable(ColorStateList.valueOf(c("Accent") & 0xFFFFFF | 0x2E000000), d, shape(Color.WHITE, round)); }

    // ---------------------------------------------------------------- words and icons
    public ImageView icon(String n, double size, String color) { return icon(n, size, color, 0); }
    public ImageView icon(String n, double size, String color, float turn) { var v = new ImageView(x); v.setImageDrawable(new Svg(n, size, c(color), turn)); v.setScaleType(ImageView.ScaleType.CENTER); v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); return v; }
    /** **word** is bold. */
    public static CharSequence rich(String s) { if (!s.contains("**")) return s; var b = new SpannableStringBuilder(); int i = 0; for (var part : s.split("\\*\\*", -1)) { int a = b.length(); b.append(part); if (i++ % 2 == 1) b.setSpan(new TypefaceSpan(SEMI), a, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); } return b; }
    public TextView text(String s, double size, boolean bold, String color) { var t = new TextView(x); t.setText(rich(s)); t.setTextSize((float) size); t.setTextColor(c(color)); if (bold) t.setTypeface(SEMI); t.setIncludeFontPadding(false); t.setLineSpacing(0, 1.12f); return t; }
    public TextView text(String s, double size) { return text(s, size, false, "Text"); }
    public TextView line(TextView t) { t.setSingleLine(true); t.setEllipsize(android.text.TextUtils.TruncateAt.END); return t; }
    public TextView h2(String s) { var t = text(s, 20, true, "Text"); if (android.os.Build.VERSION.SDK_INT >= 28) t.setAccessibilityHeading(true); return t; }
    public TextView hint(String s) { var t = text(s, 13.5, false, "Muted"); t.setLineSpacing(0, 1.22f); return t; }

    // ---------------------------------------------------------------- places
    public LinearLayout col(double gap, View... l) { var p = new LinearLayout(x); p.setOrientation(LinearLayout.VERTICAL); for (var v : l) add(p, gap, v); return p; }
    public static void add(LinearLayout p, double gap, View v) { if (v == null) return; drop(v); boolean had = v.getLayoutParams() instanceof LinearLayout.LayoutParams; var q = lp(v); if (!had) q.width = FULL; if (p.getChildCount() > 0) q.topMargin += dp(gap); p.addView(v, q); }
    public LinearLayout row(double gap, View... l) { var p = new LinearLayout(x); p.setGravity(Gravity.CENTER_VERTICAL); for (var v : l) { if (v == null) continue; drop(v); var q = lp(v); if (p.getChildCount() > 0) q.leftMargin += dp(gap); p.addView(v, q); } return p; }
    /** Side by side: "a" as wide as needed, "*" takes the rest. */
    public LinearLayout line(String cols, View... l) { var p = row(0, l); for (int i = 0; i < l.length; i++) if (cols.charAt(i) == '*') { var q = lp(l[i]); q.width = 0; q.weight = 1; } return p; }
    public LinearLayout two(View a, View b) { var p = line("**", a, at(b, 10, 0, 0, 0)); p.setGravity(Gravity.TOP); p.setBaselineAligned(false); return p; }
    /** A table with columns as wide as each other. */
    public LinearLayout grid(int cols, double gap, View... l) {
        var p = new LinearLayout(x); p.setOrientation(LinearLayout.VERTICAL); var all = new ArrayList<View>(); for (var v : l) if (v != null) all.add(v);
        for (int i = 0; i < all.size(); i += cols) { var r = new LinearLayout(x); r.setBaselineAligned(false); for (int k = 0; k < cols; k++) { var v = i + k < all.size() ? all.get(i + k) : new View(x); var q = new LinearLayout.LayoutParams(0, FULL, 1); if (k > 0) q.leftMargin = dp(gap); drop(v); r.addView(v, q); } var q = new LinearLayout.LayoutParams(FULL, WRAP); if (i > 0) q.topMargin = dp(gap); p.addView(r, q); } return p;
    }
    public FrameLayout box(View v, String bg, double pad, double round, String line) { var b = new FrameLayout(x); b.addView(v, new FrameLayout.LayoutParams(FULL, WRAP)); b.setBackground(shape(c(bg), round, line == null ? 0 : c(line), 1)); pad(b, pad); return b; }
    public View rule() { var v = new View(x); v.setBackgroundColor(c("Line")); v.setLayoutParams(new LinearLayout.LayoutParams(FULL, Math.max(1, dp(1)))); return v; }
    public View gap(double h) { return size(new View(x), 1, h); }
    /** Pieces that go to a new line when there is no more room. */
    public Flow flow(double gap, View... l) { var f = new Flow(x, dp(gap)); for (var v : l) f.addView(v); return f; }
    public static final class Flow extends ViewGroup {
        private final int gap; Flow(Context c, int gap) { super(c); this.gap = gap; }
        private int place(int w, boolean put) { int px = 0, py = 0, h = 0; for (int i = 0; i < getChildCount(); i++) { var v = getChildAt(i); int a = v.getMeasuredWidth(), b = v.getMeasuredHeight(); if (px > 0 && px + a > w) { px = 0; py += h + gap; h = 0; } if (put) v.layout(px, py, px + a, py + b); px += a + gap; h = Math.max(h, b); } return py + h; }
        @Override protected void onMeasure(int ws, int hs) { int w = MeasureSpec.getSize(ws); for (int i = 0; i < getChildCount(); i++) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)); setMeasuredDimension(w, place(w, false)); }
        @Override protected void onLayout(boolean ch, int l, int t, int r, int b) { place(r - l, true); }
    }

    // ---------------------------------------------------------------- buttons
    private LinearLayout face(String icon, String text, double size, String ink, String iconInk, boolean bold) { var r = new LinearLayout(x); r.setGravity(Gravity.CENTER); if (icon != null) r.addView(icon(icon, size + 1, iconInk)); if (text != null) { var t = text(text, size, bold, ink); var q = new LinearLayout.LayoutParams(WRAP, WRAP); if (icon != null) q.leftMargin = dp(9); r.addView(t, q); } role(r, android.widget.Button.class, null); if (text != null) r.setContentDescription(text); return r; }
    public LinearLayout btn(String icon, String text, Runnable go, boolean main) { var b = face(icon, text, 14.5, main ? "OnAccent" : "Text", main ? "OnAccent" : "Text", true); b.setBackground(press(shape(c(main ? "Accent" : "Panel"), 9, c(main ? "Accent" : "BorderStrong"), 1), 9)); pad(b, 15, 10, 15, 10); tall(b, 46); return on(b, go); }
    public LinearLayout btn(String icon, String text, Runnable go) { return btn(icon, text, go, false); }
    public LinearLayout wide(String icon, String text, Runnable go, boolean main, String key, boolean off) { return size(key(off(btn(icon, text, go, main), off), key), FULL, WRAP); }
    public ImageView ib(String icon, String name, Runnable go, double size, double box) { return ib(icon, name, go, size, box, "Text"); }
    public ImageView ib(String icon, String name, Runnable go, double size, double box, String ink) { var b = icon(icon, size, ink); b.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES); role(b, android.widget.Button.class, null); tip(b, name); b.setBackground(press(shape(0, 9), 9)); size(b, box, box); return on(b, go); }
    public ImageView ib(String icon, String name, Runnable go) { return ib(icon, name, go, 17, 44); }
    public TextView link(String text, Runnable go) { var t = text(text, 14, true, "Accent"); t.setGravity(Gravity.CENTER_VERTICAL); pad(t, 4, 9, 4, 9); t.setBackground(press(shape(0, 7), 7)); role(t, android.widget.Button.class, null); return on(t, go); }
    /** An action of a tool: on means that it is the one in use. */
    public LinearLayout act(String icon, String text, Runnable go, boolean off, boolean on) { var r = face(icon, text, 13.8, "Text", "Accent", false); r.setGravity(Gravity.CENTER_VERTICAL); r.setBackground(press(shape(c(on ? "AccentSoft" : "Panel"), 9, c(on ? "Accent" : "Line"), 1), 9)); pad(r, 12, 8, 8, 8); tall(r, 48); r.setSelected(on); lp(r.getChildAt(1)).weight = 1; return off(on(r, go), off); }
    public LinearLayout acts(View... l) { return grid(2, 8, l); }
    public TextView chip(String text, Runnable go) { var t = text(text, 13.5, false, "Text"); t.setBackground(press(shape(c("Panel"), 18, c("BorderStrong"), 1), 18)); pad(t, 14, 9, 14, 9); role(t, android.widget.Button.class, null); return on(t, go); }

    // ---------------------------------------------------------------- one choice among a few
    @SafeVarargs public final <V> FrameLayout seg(V now, Consumer<V> set, String key, Opt<V>... l) { return seg(now, set, key, l.length, List.of(l)); }
    public <V> FrameLayout seg(V now, Consumer<V> set, String key, int cols, List<Opt<V>> l) { var faces = new ArrayList<View>(); for (var q : l) { var t = text(q.text, 13.6, true, "Text"); t.setGravity(Gravity.CENTER); t.setMaxLines(2); faces.add(t); } return segOf(now, set, key, cols, l, faces, false); }
    @SafeVarargs public final <V> FrameLayout segCol(V now, Consumer<V> set, String key, Opt<V>... l) { var faces = new ArrayList<View>(); for (var q : l) faces.add(q.hint == null ? text(q.text, 14, true, "Text") : col(2, text(q.text, 14, true, "Text"), text(q.hint, 12.8, false, "Muted"))); return segOf(now, set, key, 1, List.of(l), faces, true); }
    /** text is the name of the icon, hint what it is. */
    @SafeVarargs public final <V> FrameLayout segIcons(V now, Consumer<V> set, String key, Opt<V>... l) { var faces = new ArrayList<View>(); for (var q : l) faces.add(icon(q.text, 16, "Text")); return segOf(now, set, key, l.length, List.of(l), faces, false); }
    private <V> FrameLayout segOf(V now, Consumer<V> set, String key, int cols, List<Opt<V>> l, List<View> faces, boolean left) {
        var cells = new ArrayList<View>(); Consumer<V> look = v -> { for (int i = 0; i < cells.size(); i++) { boolean on = l.get(i).v.equals(v); var b = cells.get(i); b.setSelected(on); b.setBackground(press(shape(on ? c("Panel") : 0, 7, on ? c("BorderStrong") : 0, 1), 7)); if (faces.get(i) instanceof TextView t) t.setTextColor(c(on ? "Accent" : "Muted")); else if (faces.get(i) instanceof ViewGroup g) ((TextView) g.getChildAt(0)).setTextColor(c(on ? "Accent" : "Text")); } };
        for (int i = 0; i < l.size(); i++) { var q = l.get(i); var f = new FrameLayout(x); f.addView(faces.get(i), new FrameLayout.LayoutParams(left ? FULL : WRAP, WRAP, left ? Gravity.CENTER_VERTICAL : Gravity.CENTER)); pad(f, left ? 12 : 3, left ? 10 : 6, left ? 10 : 3, left ? 10 : 6); tall(f, 40); f.setContentDescription(faces.get(i) instanceof ImageView ? q.hint : q.hint != null && left ? q.text + ". " + q.hint : q.text); role(f, android.widget.RadioButton.class, true); key(f, key + "-" + q.v); on(f, () -> { if (f.isSelected()) return; look.accept(q.v); set.accept(q.v); }); cells.add(f); }
        look.accept(now); return box(grid(cols, 3, cells.toArray(new View[0])), "Alt", 3, 10, "Line");
    }

    // ---------------------------------------------------------------- yes or no
    private static ColorStateList tint(String on, String off) { return new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{c(on), c(off)}); }
    public LinearLayout toggle(boolean on, Consumer<Boolean> set, String text, String hint, String key) {
        var s = new Switch(x); s.setChecked(on); s.setThumbTintList(ColorStateList.valueOf(Color.WHITE)); s.setTrackTintList(tint("Accent", "Muted")); s.setTrackTintMode(android.graphics.PorterDuff.Mode.SRC_IN); s.setClickable(false); s.setFocusable(false); s.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); return tick(s, set, col(3, text(text, 14.5, true, "Text"), hint == null ? null : text(hint, 13, false, "Muted")), hint == null ? text : text + ". " + hint, key, Switch.class);
    }
    public LinearLayout check(boolean on, Consumer<Boolean> set, String text, String key) { var s = new CheckBox(x); s.setChecked(on); s.setButtonTintList(tint("Accent", "Muted")); s.setClickable(false); s.setFocusable(false); s.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); s.setMinWidth(0); s.setMinHeight(0); s.setBackground(null); return tick(s, set, text(text, 13.8), text, key, CheckBox.class); }
    private LinearLayout tick(CompoundButton s, Consumer<Boolean> set, View words, String name, String key, Class<?> like) { var r = line("a*", s, at(words, like == Switch.class ? 12 : 6, 0, 0, 0)); tall(r, 44); r.setBackground(press(shape(0, 8), 8)); r.setSelected(s.isChecked()); role(r, like, true); key(named(r, name), key); return on(r, () -> { s.setChecked(!s.isChecked()); r.setSelected(s.isChecked()); set.accept(s.isChecked()); }); }

    // ---------------------------------------------------------------- things to write
    public LinearLayout labelled(String label, View v, String hint) { if (v instanceof EditText e && e.getContentDescription() == null) e.setContentDescription(label); return col(0, at(text(label, 13.2, true, "Text"), 0, 0, 0, 6), v, hint == null ? null : at(text(hint, 12.8, false, "Muted"), 0, 6, 0, 0)); }
    public LinearLayout labelled(String label, View v) { return labelled(label, v, null); }
    public static final class Watch implements TextWatcher { private final Consumer<String> f; public Watch(Consumer<String> f) { this.f = f; } @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { } @Override public void onTextChanged(CharSequence s, int a, int b, int c) { } @Override public void afterTextChanged(Editable e) { f.accept(e.toString()); } }
    private static Drawable fieldLook(boolean bad) { var s = new StateListDrawable(); s.addState(new int[]{android.R.attr.state_focused}, shape(c("Panel"), 9, c(bad ? "Bad" : "Accent"), 2)); s.addState(new int[]{}, shape(c("Panel"), 9, c(bad ? "Bad" : "BorderStrong"), 1)); return s; }
    public EditText field(String value, Consumer<String> set, String key, int max, String hint, int rows) {
        var t = new EditText(x); t.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)}); t.setTextSize(15); t.setTextColor(c("Text")); t.setHintTextColor(c("Muted")); t.setHint(hint); t.setBackground(fieldLook(false)); pad(t, 12, 9, 12, 9); tall(t, 46); t.setSaveEnabled(false); t.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO); t.setInputType(InputType.TYPE_CLASS_TEXT | (rows > 1 ? InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES : 0)); t.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | (rows > 1 ? 0 : EditorInfo.IME_ACTION_DONE));
        if (rows > 1) { t.setMinLines(rows); t.setMaxLines(6); t.setGravity(Gravity.TOP); } else t.setSingleLine(true); t.setText(value); t.setSelection(t.length()); t.addTextChangedListener(new Watch(set)); return key(t, key);
    }
    public EditText field(String value, Consumer<String> set, String key) { return field(value, set, key, 200, "", 1); }
    /** The key that ends the writing on the keyboard. */
    public static EditText enter(EditText t, int action, Runnable go) { t.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | action); t.setOnEditorActionListener((v, a, e) -> { if (e != null && e.getAction() != android.view.KeyEvent.ACTION_DOWN) return true; go.run(); return true; }); return t; }
    public static Double read(String s) { try { double v = Double.parseDouble(s.trim().replace(',', '.')); return Double.isFinite(v) ? v : null; } catch (NumberFormatException e) { return null; } }
    public static String num(double v) { var s = String.format(Kit.it() ? Locale.ITALY : Locale.UK, "%.2f", v); int k = s.length(); while (s.charAt(k - 1) == '0') k--; if (s.charAt(k - 1) == ',' || s.charAt(k - 1) == '.') k--; return s.substring(0, k); }
    /** A number: written, or with the two buttons. */
    public LinearLayout number(double value, double min, double max, double step, DoubleConsumer set, String key) {
        var hold = new EditText[1]; var t = hold[0] = field(num(value), s -> { var v = read(s); boolean ok = v != null && v >= min && v <= max; if (hold[0] != null) hold[0].setBackground(fieldLook(!ok)); if (ok) set.accept(v); }, key, 9, "", 1); t.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL); t.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789.,")); t.setGravity(Gravity.CENTER); pad(t, 2, 9, 2, 9);
        Consumer<Double> go = d -> { var v = read(t.getText().toString()); double n = Math.round(((v == null ? value : v) + d) / step) * step; t.setText(num(Math.min(max, Math.max(min, n)))); t.setSelection(t.length()); }; t.setOnFocusChangeListener((v, on) -> { if (on) return; var n = read(t.getText().toString()); if (n == null || n < min || n > max) t.setText(num(Math.min(max, Math.max(min, n == null ? value : n)))); });
        return line("a*a", key(ib("minus", T("Less", "Meno"), () -> go.accept(-step), 13, 38), key + "-less"), t, key(ib("plus", T("More", "Più"), () -> go.accept(step), 13, 38), key + "-more"));
    }
    public SeekBar range(double v, double min, double max, double step, DoubleConsumer set, String key, String name) {
        var s = new SeekBar(x); s.setMax((int) Math.round((max - min) / step)); s.setProgress((int) Math.round((v - min) / step)); s.setProgressTintList(ColorStateList.valueOf(c("Accent"))); s.setThumbTintList(ColorStateList.valueOf(c("Accent"))); s.setProgressBackgroundTintList(ColorStateList.valueOf(c("Muted"))); s.setContentDescription(name); pad(s, 12, 12, 12, 12); tall(s, 46);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() { @Override public void onProgressChanged(SeekBar b, int p, boolean user) { set.accept(Math.round((min + p * step) * 1000) / 1000.0); } @Override public void onStartTrackingTouch(SeekBar b) { b.getParent().requestDisallowInterceptTouchEvent(true); } @Override public void onStopTrackingTouch(SeekBar b) { } }); return key(s, key);
    }
    @SafeVarargs public final <V> View combo(V now, Consumer<V> set, String key, String name, Opt<V>... l) {
        var t = line(text("", 14.5)); for (var q : l) if (q.v.equals(now)) t.setText(q.text); var r = line("*a", t, icon("chevron-right", 11, "Muted", 90)); r.setBackground(press(shape(c("Panel"), 9, c("BorderStrong"), 1), 9)); pad(r, 12, 0, 12, 0); tall(r, 46); role(named(r, name + ": " + t.getText()), android.widget.Spinner.class, null);
        on(r, () -> { var m = new PopupMenu(x, r, Gravity.START); for (int i = 0; i < l.length; i++) m.getMenu().add(0, i, i, l[i].text); m.setOnMenuItemClickListener(i -> { var q = l[i.getItemId()]; t.setText(q.text); r.setContentDescription(name + ": " + q.text); set.accept(q.v); return true; }); m.show(); }); return key(r, key);
    }
    public FrameLayout note(String icon, String s, String color) { var t = text(s, 13.2, false, "Muted"); t.setLineSpacing(0, 1.2f); var r = line("a*", at(icon(icon, 15, color), 0, 2, 11, 0), t); r.setGravity(Gravity.TOP); return box(r, "Alt", 13, 10, null); }

    /** A password with the button that shows it. */
    public static final class Secret extends FrameLayout {
        public final EditText t; private boolean shown; private final ImageView eye;
        Secret(Ui u, String value, Consumer<String> set, String key, boolean open) {
            super(u.x); t = u.field(value, set, key, 100, "", 1); t.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD); t.setTypeface(Typeface.MONOSPACE); t.setContentDescription("Password"); pad(t, 12, 9, 50, 9); addView(t, new LayoutParams(FULL, WRAP)); eye = u.ib("eye", T("Show the password", "Mostra la password"), () -> show(!shown), 16, 44); addView(eye, new LayoutParams(dp(46), dp(46), Gravity.END | Gravity.CENTER_VERTICAL)); show(open);
        }
        void show(boolean on) { shown = on; int a = t.getSelectionStart(); t.setTransformationMethod(on ? null : PasswordTransformationMethod.getInstance()); if (a >= 0) t.setSelection(Math.min(a, t.length())); eye.setImageDrawable(new Svg(on ? "eye-slash" : "eye", 16, c("Muted"))); eye.setContentDescription(on ? T("Hide the password", "Nascondi la password") : T("Show the password", "Mostra la password")); }
    }
    public Secret secret(String value, Consumer<String> set, String key, boolean open) { return new Secret(this, value, set, key, open); }

    // ---------------------------------------------------------------- colours
    private static final String[] SWATCHES = {"#111111", "#333333", "#6b7280", "#9ca3af", "#d1d5db", "#ffffff", "#d11a2a", "#ea580c", "#f59e0b", "#ffe04d", "#84cc16", "#0f7b4f", "#0e7490", "#1f5eff", "#12256b", "#6d28d9", "#a21caf", "#be123c"};
    public View colour(Shell w, String now, Consumer<String> set, String key, String name) {
        var chip = new View(x); var cur = new String[]{now}; Runnable look = () -> chip.setBackground(shape(Kit.hex(cur[0]), 6, c("BorderStrong"), 1)); look.run(); var b = new FrameLayout(x); b.addView(chip, new FrameLayout.LayoutParams(FULL, dp(30), Gravity.CENTER)); b.setBackground(press(shape(c("Panel"), 9, c("BorderStrong"), 1), 9)); pad(b, 8, 7, 8, 7); tall(b, 46); role(named(b, name), android.widget.Button.class, null);
        on(b, () -> { var p = new Picker(cur[0], v -> { cur[0] = v; look.run(); set.accept(v); }); w.ask(T("Colour", "Colore"), p.view(), T("Done", "Fatto"), "check", () -> true, v -> { }, null); }); return key(b, key);
    }
    private final class Picker {
        final float[] hsv = new float[3]; final Consumer<String> set; EditText hex; boolean own; View area, strip;
        Picker(String now, Consumer<String> set) { this.set = set; Color.colorToHSV(Kit.hex(now), hsv); }
        void show(boolean write) { var s = Kit.hex(Color.HSVToColor(hsv)); if (write) { own = true; hex.setText(s); own = false; } area.invalidate(); strip.invalidate(); set.accept(s); }
        View view() {
            var l = new ArrayList<View>(); for (var s : SWATCHES) { var v = new View(x); v.setBackground(press(shape(Kit.hex(s), 8, c("BorderStrong"), 1), 8)); tall(v, 34); role(named(v, s), android.widget.Button.class, null); l.add(on(v, () -> { Color.colorToHSV(Kit.hex(s), hsv); show(true); })); }
            hex = field(Kit.hex(Color.HSVToColor(hsv)), s -> { if (own || !s.matches("#[0-9a-fA-F]{6}")) return; Color.colorToHSV(Kit.hex(s), hsv); show(false); }, "colour-hex", 7, "#rrggbb", 1); named(hex, "#rrggbb");
            area = new Pane(150) { @Override void paint(Canvas k, float w, float h, Paint p) { p.setShader(new LinearGradient(0, 0, w, 0, Color.WHITE, Color.HSVToColor(new float[]{hsv[0], 1, 1}), Shader.TileMode.CLAMP)); k.drawRoundRect(0, 0, w, h, dp(8), dp(8), p); p.setShader(new LinearGradient(0, 0, 0, h, 0, Color.BLACK, Shader.TileMode.CLAMP)); k.drawRoundRect(0, 0, w, h, dp(8), dp(8), p); ring(k, hsv[1] * w, (1 - hsv[2]) * h, p); } @Override void pick(float a, float b) { hsv[1] = a; hsv[2] = 1 - b; } };
            strip = new Pane(30) { @Override void paint(Canvas k, float w, float h, Paint p) { var cs = new int[7]; for (int i = 0; i < 7; i++) cs[i] = Color.HSVToColor(new float[]{i * 60 % 360, 1, 1}); p.setShader(new LinearGradient(0, 0, w, 0, cs, null, Shader.TileMode.CLAMP)); k.drawRoundRect(0, h * .2f, w, h * .8f, h * .3f, h * .3f, p); ring(k, hsv[0] / 360 * w, h / 2, p); } @Override void pick(float a, float b) { hsv[0] = Math.min(359, a * 360); } }; return col(14, grid(6, 8, l.toArray(new View[0])), area, strip, hex);
        }
        abstract class Pane extends View {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); Pane(int h) { super(x); setLayoutParams(new LinearLayout.LayoutParams(FULL, dp(h))); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); } abstract void paint(Canvas k, float w, float h, Paint p); abstract void pick(float a, float b);
            @Override protected void onDraw(Canvas k) { p.setStyle(Paint.Style.FILL); paint(k, getWidth(), getHeight(), p); } void ring(Canvas k, float a, float b, Paint p) { p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(5)); p.setColor(0x66000000); k.drawCircle(a, b, dp(8), p); p.setStrokeWidth(dp(3)); p.setColor(Color.WHITE); k.drawCircle(a, b, dp(8), p); }
            @Override public boolean onTouchEvent(MotionEvent e) { getParent().requestDisallowInterceptTouchEvent(true); pick(Math.min(1, Math.max(0, e.getX() / getWidth())), Math.min(1, Math.max(0, e.getY() / getHeight()))); show(true); return true; }
        }
    }
}
