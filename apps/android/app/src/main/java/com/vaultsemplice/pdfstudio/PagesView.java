package com.vaultsemplice.pdfstudio;

import static com.vaultsemplice.kit.Kit.T;
import static com.vaultsemplice.kit.Kit.c;
import static com.vaultsemplice.kit.Kit.dp;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import com.vaultsemplice.kit.Kit;
import com.vaultsemplice.kit.Svg;
import com.vaultsemplice.kit.Ui;
import com.vaultsemplice.pdfstudio.Session.Pg;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** All the pages together. Only the ones that can be seen exist, so a document of thousands of pages stays quick. */
final class PagesView extends ScrollView {
    private final MainActivity w; private final Board board; private final Map<String, Card> cards = new HashMap<>(); private int pad, gx, gy, foot, cw = 1, ch = 1, per = 1, focus = -1; private String anchor = "", downId; private boolean lifted, dragged; private int to = -1; private float dx, dy, px, py; private long tapAt; private String tapId = ""; private final Runnable held = this::held, creep = this::creep;

    PagesView(MainActivity w) { super(w); this.w = w; board = new Board(); setFillViewport(true); addView(board, new LayoutParams(Ui.FULL, Ui.WRAP)); setClipToPadding(false); skin(); }
    void skin() { setBackgroundColor(c("Alt")); setContentDescription(T("Pages", "Pagine")); board.invalidate(); }
    private Session S() { return w.S; }
    private int[] place(int i) { return new int[]{pad + i % per * (cw + gx), pad + i / per * (ch + gy)}; }
    void refresh() {
        if (getWidth() == 0) return; boolean big = w.wide() >= 600; pad = dp(big ? 20 : 12); gx = dp(big ? 14 : 8); gy = dp(big ? 16 : 10); foot = dp(34); int least = dp(big ? 168 : 132), W = getWidth() - 2 * pad; per = Math.max(1, (W + gx) / (least + gx)); cw = (W - (per - 1) * gx) / per; ch = cw - dp(16) + dp(10) + foot + dp(4); int n = S().s.pages.size(); board.tall = 2 * pad + (n + per - 1) / per * (ch + gy) - gy + dp(74); board.requestLayout(); focus = Math.min(focus, n - 1);
        var ids = new HashSet<String>(); for (var p : S().s.pages) ids.add(p.id); for (var k : new ArrayList<>(cards.keySet())) if (!ids.contains(k)) board.removeView(cards.remove(k)); realise(true);
    }
    private void realise(boolean all) {
        if (getHeight() == 0 || !isShown() || ch < 2) return; int n = S().s.pages.size(), more = dp(300), a = Math.max(0, (getScrollY() - more - pad) / (ch + gy) * per), z = Math.min(n, ((getScrollY() + getHeight() + more - pad) / (ch + gy) + 1) * per); boolean many = S().files().size() > 1; var seen = new HashSet<String>();
        for (int i = a; i < z; i++) { var p = S().s.pages.get(i); seen.add(p.id); var c = cards.get(p.id); if (c == null) { c = new Card(); cards.put(p.id, c); board.addView(c); } else if (!all && c.index == i) continue; c.set(i, p, many); } for (var k : new ArrayList<>(cards.keySet())) if (!seen.contains(k)) board.removeView(cards.remove(k));
    }
    @Override protected void onScrollChanged(int l, int t, int ol, int ot) { super.onScrollChanged(l, t, ol, ot); realise(false); }
    @Override protected void onSizeChanged(int a, int b, int c, int d) { super.onSizeChanged(a, b, c, d); post(this::refresh); }
    void marks() { for (var c : cards.values()) c.look(); }
    private void selected() { marks(); w.selected(); }
    private Card at(float x, float y) { for (var c : cards.values()) if (x >= c.getX() && x < c.getX() + cw && y >= c.getY() && y < c.getY() + ch) return c; return null; }
    void pick(int i, boolean span) { var l = S().s.pages; var id = l.get(i).id; int a = S().indexOf(anchor); if (span && a >= 0) for (int k = Math.min(a, i); k <= Math.max(a, i); k++) S().sel.add(l.get(k).id); else { if (!S().sel.remove(id)) S().sel.add(id); anchor = id; } focus = w.keys ? i : -1; selected(); }
    private void only(String id) { if (S().sel.contains(id)) return; S().sel = new LinkedHashSet<>(List.of(id)); anchor = id; selected(); }
    void show(int i) { int y = place(i)[1]; if (y - pad < getScrollY()) smoothScrollTo(0, y - pad); else if (y + ch + pad > getScrollY() + getHeight()) smoothScrollTo(0, y + ch + pad - getHeight()); }
    /** Middle of a page in this view. */
    float[] spot(int i) { var p = place(i); return new float[]{p[0] + cw / 2f, p[1] + ch * .4f - getScrollY()}; }
    boolean pictured() { for (var c : cards.values()) if (c.pic == null && c.p.s >= 0) return false; return !cards.isEmpty(); }

    // ---------------------------------------------------------------- keys of a real keyboard
    boolean key(int code, boolean shift) {
        int n = S().s.pages.size(); if (n == 0) return false; int f = Math.max(0, focus), page = per * Math.max(1, getHeight() / (ch + gy)), t = switch (code) { case KeyEvent.KEYCODE_DPAD_LEFT -> f - 1; case KeyEvent.KEYCODE_DPAD_RIGHT -> f + 1; case KeyEvent.KEYCODE_DPAD_UP -> f - per; case KeyEvent.KEYCODE_DPAD_DOWN -> f + per; case KeyEvent.KEYCODE_MOVE_HOME -> 0; case KeyEvent.KEYCODE_MOVE_END -> n - 1; case KeyEvent.KEYCODE_PAGE_UP -> f - page; case KeyEvent.KEYCODE_PAGE_DOWN -> f + page; default -> Integer.MIN_VALUE; };
        if (t != Integer.MIN_VALUE) { int was = f; focus = focus < 0 ? 0 : Math.min(n - 1, Math.max(0, t)); if (shift) { if (S().indexOf(anchor) < 0) anchor = S().s.pages.get(was).id; pick(focus, true); } show(focus); marks(); return true; } if (code == KeyEvent.KEYCODE_SPACE && focus >= 0) { pick(focus, shift); return true; } if (code == KeyEvent.KEYCODE_ENTER && focus >= 0) { w.openPage(focus); return true; } if (code == KeyEvent.KEYCODE_MENU && focus >= 0) { only(S().s.pages.get(focus).id); w.pageMenu(true); return true; } return false;
    }

    // ---------------------------------------------------------------- fingers: touch to choose, twice to open, hold to move or for the menu
    private void held() { if (downId == null) return; lifted = true; performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); requestDisallowInterceptTouchEvent(true); getParent().requestDisallowInterceptTouchEvent(true); board.hold = true; only(downId); }
    private void creep() { if (!dragged) return; float y = py - getScrollY(); int d = y < dp(56) ? -dp(9) : y > getHeight() - dp(56) ? dp(9) : 0; if (d != 0) { int was = getScrollY(); scrollBy(0, d); py += getScrollY() - was; aim(); } postOnAnimation(creep); }
    private void aim() { int n = S().s.pages.size(), row = Math.min((n - 1) / per, Math.max(0, (int) ((py - pad) / (ch + gy)))), col = Math.min(per - 1, Math.max(0, (int) ((px - pad + gx / 2f) / (cw + gx)))), i = Math.min(n - 1, row * per + col); boolean right = px > place(i)[0] + cw / 2f; to = i + (right ? 1 : 0); board.invalidate(); }
    private void end() { removeCallbacks(held); removeCallbacks(creep); downId = null; lifted = dragged = board.hold = false; to = -1; for (var c : cards.values()) c.setAlpha(1); board.invalidate(); }
    private final class Board extends FrameLayout {
        int tall; boolean hold; private final Paint q = new Paint(Paint.ANTI_ALIAS_FLAG); Board() { super(w); setWillNotDraw(false); setClickable(true); }
        @Override protected void onMeasure(int a, int b) { super.onMeasure(a, MeasureSpec.makeMeasureSpec(Math.max(tall, MeasureSpec.getMode(b) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(b) : 0), MeasureSpec.EXACTLY)); }
        @Override public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX(), y = e.getY(); switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> { end(); var c = at(x, y); dx = x; dy = y; downId = c == null ? null : c.p.id; if (c != null) PagesView.this.postDelayed(held, ViewConfiguration.getLongPressTimeout()); }
                case MotionEvent.ACTION_MOVE -> { px = x; py = y; if (!dragged) { if (Math.hypot(x - dx, y - dy) < ViewConfiguration.get(w).getScaledTouchSlop()) return true; if (!lifted) { removeCallbacks(held); PagesView.this.removeCallbacks(held); downId = null; return true; } dragged = true; for (var c : cards.values()) c.setAlpha(S().sel.contains(c.p.id) ? .5f : 1); PagesView.this.postOnAnimation(creep); } aim(); }
                case MotionEvent.ACTION_UP -> { var id = downId; boolean l = lifted, d = dragged; int t = to; end(); if (d) { w.moveTo(t); return true; } if (id == null) return true; int i = S().indexOf(id); var c = cards.get(id); if (i < 0 || c == null) return true; if (l || c.more(x - c.getX(), y - c.getY())) { only(id); w.pageMenu(true); return true; } performClick(); boolean twice = id.equals(tapId) && e.getEventTime() - tapAt < ViewConfiguration.getDoubleTapTimeout() + 60; tapId = twice ? "" : id; tapAt = e.getEventTime(); pick(i, (e.getMetaState() & KeyEvent.META_SHIFT_ON) != 0); if (twice) w.openPage(i); }
                case MotionEvent.ACTION_CANCEL -> end(); default -> { }
            } return true;
        }
        @Override protected void dispatchDraw(Canvas k) {
            super.dispatchDraw(k); if (!dragged || to < 0) return; int n = S().s.pages.size(); boolean right = to >= n || to % per == 0 && px > place(Math.max(0, to - 1))[0] + cw / 2f && to > 0; int i = right ? to - 1 : to; var r = place(Math.min(n - 1, Math.max(0, i))); float x = right ? r[0] + cw + gx / 2f : r[0] - gx / 2f; q.setColor(c("Accent")); k.drawRoundRect(x - dp(2), r[1] + dp(4), x + dp(2), r[1] + ch - dp(4), dp(2), dp(2), q); var s = String.valueOf(S().sel.size()); q.setTypeface(Ui.SEMI); q.setTextSize(Kit.sp(w, 15)); float tw = q.measureText(s), h = dp(32), X = px - dp(18) - tw / 2, Y = py - dp(70); k.drawRoundRect(X, Y, X + tw + dp(24), Y + h, dp(9), dp(9), q); q.setColor(c("OnAccent")); k.drawText(s, X + dp(12), Y + h / 2 + q.getTextSize() * .35f, q);
        }
    }

    /** One page among the others: its picture, what was added, its number. */
    final class Card extends View {
        int index = -1; Pg p; Bitmap pic; private String have = ""; private boolean many, on, ring; private final Paint q = new Paint();
        Card() {
            super(w); setAccessibilityDelegate(new AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View v, AccessibilityNodeInfo i) { super.onInitializeAccessibilityNodeInfo(v, i); i.setClassName(android.widget.CheckBox.class.getName()); i.setCheckable(true); i.setChecked(on); i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK); i.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, T("Actions", "Azioni"))); }
                @Override public boolean performAccessibilityAction(View v, int a, Bundle b) { if (a == AccessibilityNodeInfo.ACTION_CLICK) { pick(index, false); return true; } if (a == AccessibilityNodeInfo.ACTION_LONG_CLICK) { only(p.id); w.pageMenu(true); return true; } return super.performAccessibilityAction(v, a, b); }
            }); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }
        void set(int i, Pg page, boolean many) { index = i; p = page; this.many = many; var l = getLayoutParams(); if (l == null || l.width != cw || l.height != ch) setLayoutParams(new FrameLayout.LayoutParams(cw, ch)); var at = place(i); setX(at[0]); setY(at[1]); on = S().sel.contains(p.id); ring = focus == i; setContentDescription(T("Page ", "Pagina ") + (i + 1) + (many && p.s >= 0 ? ", " + S().src.get(p.s).name : "")); load(); invalidate(); }
        void look() { boolean a = S().sel.contains(p.id), b = focus == index; if (a == on && b == ring) return; on = a; ring = b; invalidate(); }
        boolean more(float x, float y) { return x > cw - dp(44) && y > ch - dp(42); }
        private void load() {
            if (p.s < 0) { pic = null; have = ""; return; } var d = p.dims(); int want = Math.max(24, (int) Math.round((cw - dp(16)) * Math.min(1, d[0] / d[1]))); var k = p.ver() + "|" + p.total() + "|" + want; if (have.equals(k)) return; var same = p.s + ":" + p.n; if (!have.startsWith(same + "|") && !have.startsWith(same + ":") || !have.contains("|" + p.total() + "|")) pic = null; have = k; S().shot(p, want).whenComplete((b, e) -> w.main.post(() -> { if (!have.equals(k)) return; if (b != null) pic = b; else have = "?"; invalidate(); }));
        }
        @Override protected void onDraw(Canvas k) {
            if (index >= S().s.pages.size() || p.s >= S().src.size()) return; float one = dp(1); q.reset(); q.setFlags(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG); if (on) { q.setColor(c("AccentSoft")); k.drawRoundRect(one, one, cw - one, ch - one, dp(11), dp(11), q); q.setStyle(Paint.Style.STROKE); q.setStrokeWidth(dp(2)); q.setColor(c("Accent")); k.drawRoundRect(one, one, cw - one, ch - one, dp(11), dp(11), q); } if (ring) { q.setStyle(Paint.Style.STROKE); q.setStrokeWidth(dp(1.5)); q.setColor(c("Accent")); q.setPathEffect(new DashPathEffect(new float[]{dp(5), dp(3)}, 0)); k.drawRoundRect(dp(4), dp(4), cw - dp(4), ch - dp(4), dp(8), dp(8), q); q.setPathEffect(null); }
            q.setStyle(Paint.Style.FILL); var d = p.dims(); double in = cw - dp(16), pw = d[0] >= d[1] ? in : Math.max(in * .18, d[0] / d[1] * in), ph = pw * d[1] / d[0]; float l = Math.round((cw - pw) / 2), b = ch - foot - dp(4), t = Math.round(b - ph), r = l + Math.round(pw); for (int i = 3; i > 0; i--) { q.setColor(i == 1 ? 0x2E0B1220 : 0x0E0B1220); k.drawRoundRect(l - i * one, t - i * one + one, r + i * one, b + i * one, dp(2), dp(2), q); } q.setColor(Color.WHITE); var box = new RectF(l, t, r, b); k.drawRect(box, q); if (pic != null) k.drawBitmap(pic, null, box, q); if (have.equals("?")) Svg.draw(k, "triangle-exclamation", (l + r) / 2, (t + b) / 2, dp(22), c("Bad"));
            k.save(); k.clipRect(box); k.translate(l, t); float z = (float) (pw / d[0]); k.scale(z, z); Draw.items(k, p.items, S().assets, p.w, p.h, p.total()); Draw.items(k, S().marksOf(p, index), S().assets, p.w, p.h, p.total()); k.restore(); if (on) { q.setColor(Draw.BLUE); var c = new RectF(l + dp(6), t + dp(6), l + dp(28), t + dp(28)); k.drawRoundRect(c, dp(6), dp(6), q); Svg.draw(k, "check", c.centerX(), c.centerY(), dp(12), Color.WHITE); }
            float x = dp(12), y = ch - dp(20); if (many && p.s >= 0) { q.setColor(Kit.hex(S().src.get(p.s).tag)); k.drawCircle(x + dp(4.5), y, dp(4.5), q); x += dp(15); } q.setColor(c("Text")); q.setTypeface(Ui.SEMI); q.setTextSize(Kit.sp(w, 14)); k.drawText(String.valueOf(index + 1), x, y + q.getTextSize() * .35f, q); Svg.draw(k, "ellipsis-vertical", cw - dp(20), y, dp(16), c("Muted"));
        }
    }
}
