package com.vaultsemplice.pdfstudio.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.function.UnaryOperator;

/** Writes values the way a PDF wants them. */
public final class Put {
    private Put() { }
    public static String num(double n) {
        if (Double.isNaN(n) || Double.isInfinite(n)) return "0";
        if (n == Math.rint(n) && Math.abs(n) < 1e15) return Long.toString((long) n);
        if (Math.abs(n) < 1e9) {
            long v = Math.round(Math.abs(n) * 100000); if (v == 0) return "0"; long a = v / 100000, f = v % 100000; var s = new StringBuilder(16); if (n < 0) s.append('-'); s.append(a); if (f == 0) return s.toString();
            s.append('.'); for (int d = 10000; f > 0; d /= 10) { s.append((char) ('0' + f / d)); f %= d; } return s.toString();
        }
        return new BigDecimal(n).setScale(5, RoundingMode.HALF_EVEN).stripTrailingZeros().toPlainString();
    }
    public static void value(Bytes.Out o, Object v) { value(o, v, null); }
    public static void value(Bytes.Out o, Object v, UnaryOperator<byte[]> hide) {
        if (v == null) o.put("null");
        else if (v instanceof Boolean b) o.put(b ? "true" : "false");
        else if (v instanceof Long || v instanceof Integer) o.put(v.toString());
        else if (v instanceof Double n) o.put(num(n));
        else if (v instanceof Name n) name(o, n.v());
        else if (v instanceof Ref r) o.put(r.n() + " " + r.g() + " R");
        else if (v instanceof Str s) text(o, hide == null ? s.b : hide.apply(s.b));
        else if (v instanceof Arr a) { o.write('['); for (int i = 0; i < a.size(); i++) { if (i > 0) o.write(32); value(o, a.get(i), hide); } o.write(']'); }
        else if (v instanceof Dict d) {
            o.put("<<");
            for (var e : d.entrySet()) { var x = e.getValue(); if (x == null) continue; name(o, e.getKey()); if (!(x instanceof Name || x instanceof Str || x instanceof Arr || x instanceof Dict)) o.write(32); value(o, x, hide); }
            o.put(">>");
        }
        else throw new IllegalStateException("not a PDF value: " + v.getClass().getSimpleName());
    }
    private static final String HEX = "0123456789ABCDEF";
    private static void name(Bytes.Out o, String s) {
        o.write('/');
        for (int i = 0; i < s.length(); i++) { int c = s.charAt(i) & 255; if (c <= 32 || c >= 127 || c == '#' || Lexer.delim(c)) { o.write('#'); o.write(HEX.charAt(c >> 4)); o.write(HEX.charAt(c & 15)); } else o.write(c); }
    }
    private static void text(Bytes.Out o, byte[] b) {
        for (byte c : b) if (c < 32 || c > 126) { o.put("<" + Bytes.hex(b) + ">"); return; }
        o.write('('); for (byte c : b) { if (c == '(' || c == ')' || c == '\\') o.write('\\'); o.write(c); } o.write(')');
    }
}
