package com.vaultsemplice.pdfstudio.core;

/** Reads the pieces of a PDF from its bytes: null, Boolean, Long, Double, Name, Str, Arr, Dict, Ref. */
public final class Lexer {
    /** A word that is not a value: obj, endobj, stream, the instructions of a page. */
    public record Word(String v) { }
    public static final Object END = new Object();
    private static final Object CLOSE_ARR = new Object(), CLOSE_DICT = new Object();
    public final byte[] b;
    public int i;
    public Lexer(byte[] b) { this(b, 0); }
    public Lexer(byte[] b, int at) { this.b = b; i = at; }

    public static boolean white(int c) { return c == 0 || c == 9 || c == 10 || c == 12 || c == 13 || c == 32; }
    public static boolean delim(int c) { return c == '(' || c == ')' || c == '<' || c == '>' || c == '[' || c == ']' || c == '{' || c == '}' || c == '/' || c == '%'; }
    public static boolean is(Object o, String w) { return o instanceof Word x && x.v.equals(w); }
    static boolean digit(int c) { return c >= '0' && c <= '9'; }

    public void skip() {
        while (i < b.length) {
            if (white(b[i])) i++;
            else if (b[i] == '%') { while (i < b.length && b[i] != 10 && b[i] != 13) i++; }
            else return;
        }
    }
    public Object read() { return read(0); }
    private Object read(int deep) {
        if (deep > 400) throw new PdfFail("damaged", "nested too deep");
        skip();
        if (i >= b.length) return END;
        int c = b[i];
        switch (c) {
            case '/': i++; return name();
            case '(': return string();
            case '[': {
                i++; var a = new Arr();
                for (;;) {
                    var v = read(deep + 1);
                    if (v == CLOSE_ARR || v == END) return a;
                    if (v == CLOSE_DICT) continue;
                    if (v instanceof Word w) { if (w.v.equals("R")) { fold(a); continue; } if (stops(w)) { i -= w.v.length(); return a; } continue; }
                    a.add(v);
                }
            }
            case ']': i++; return CLOSE_ARR;
            case '<':
                if (i + 1 < b.length && b[i + 1] == '<') {
                    i += 2; var d = new Dict(); var l = new Arr();
                    for (;;) {
                        var v = read(deep + 1);
                        if (v == CLOSE_DICT || v == END) break;
                        if (v == CLOSE_ARR) continue;
                        if (v instanceof Word w) { if (w.v.equals("R")) { fold(l); continue; } if (stops(w)) { i -= w.v.length(); break; } continue; }
                        l.add(v);
                    }
                    for (int k = 0; k < l.size(); ) { if (!(l.get(k) instanceof Name n)) { k++; continue; } d.put(n.v(), k + 1 < l.size() ? l.get(k + 1) : null); k += 2; }
                    return d;
                }
                return hexString();
            case '>':
                if (i + 1 < b.length && b[i + 1] == '>') { i += 2; return CLOSE_DICT; }
                i++; return read(deep);
            case ')': case '{': case '}': i++; return read(deep);
            default:
        }
        int s = i;
        while (i < b.length && !white(b[i]) && !delim(b[i])) i++;
        if (digit(c) || c == '+' || c == '-' || c == '.') { var n = number(b, s, i); if (n != null) return n; }
        var t = Bytes.latin(b, s, i - s);
        return switch (t) { case "true" -> true; case "false" -> false; case "null" -> null; default -> new Word(t); };
    }
    private static boolean stops(Word w) { return w.v.equals("endobj") || w.v.equals("obj") || w.v.equals("stream"); }
    private static void fold(Arr a) {
        int n = a.size(); if (n >= 2 && a.get(n - 2) instanceof Long x && a.get(n - 1) instanceof Long g) { a.remove(n - 1); a.remove(n - 2); a.add(new Ref((int) (long) x, (int) (long) g)); }
    }

    public static Object number(byte[] s, int i, int z) {
        boolean neg = false, dot = false, any = false; long v = 0; double f = 0, k = 1;
        while (i < z && (s[i] == '+' || s[i] == '-')) { neg = s[i] == '-'; i++; if (i >= z) return null; }
        for (; i < z; i++) {
            int c = s[i];
            if (c == '.') { if (dot) break; dot = true; f = v; }
            else if (digit(c)) { any = true; if (dot) { k /= 10; f += (c - '0') * k; } else if (v < Long.MAX_VALUE / 20) v = v * 10 + (c - '0'); }
            else if (c == '-') break; // "12-3", written by some old programs
            else return null;
        }
        if (!any) return dot ? (Object) 0L : null;
        if (dot) return neg ? -f : f;
        return neg ? -v : v;
    }

    private Name name() {
        var o = new StringBuilder();
        while (i < b.length && !white(b[i]) && !delim(b[i])) {
            int c = b[i++] & 255;
            if (c == '#' && i + 1 < b.length && hex(b[i]) >= 0 && hex(b[i + 1]) >= 0) { c = hex(b[i]) * 16 + hex(b[i + 1]); i += 2; }
            o.append((char) c);
        }
        return new Name(o.toString());
    }
    public static int hex(int c) { return c >= '0' && c <= '9' ? c - '0' : c >= 'a' && c <= 'f' ? c - 87 : c >= 'A' && c <= 'F' ? c - 55 : -1; }
    private Str hexString() {
        i++; var o = new Bytes.Out(32); int h = -1;
        while (i < b.length && b[i] != '>') { int x = hex(b[i++]); if (x < 0) continue; if (h < 0) h = x; else { o.write(h * 16 + x); h = -1; } }
        i++; if (h >= 0) o.write(h * 16);
        return new Str(o.toByteArray());
    }
    private Str string() {
        i++; int d = 1; var o = new Bytes.Out(32);
        while (i < b.length) {
            int c = b[i++];
            if (c == '\\') {
                if (i >= b.length) break;
                int e = b[i++];
                if (e >= '0' && e <= '7') { int v = e - '0'; for (int k = 0; k < 2 && i < b.length && b[i] >= '0' && b[i] <= '7'; k++) v = v * 8 + b[i++] - '0'; o.write(v); }
                else if (e == 13) { if (i < b.length && b[i] == 10) i++; }
                else if (e != 10) o.write(switch (e) { case 'n' -> 10; case 'r' -> 13; case 't' -> 9; case 'b' -> 8; case 'f' -> 12; default -> e; });
            }
            else if (c == '(') { d++; o.write(c); }
            else if (c == ')') { if (--d == 0) break; o.write(c); }
            else if (c == 13) { if (i < b.length && b[i] == 10) i++; o.write(10); }
            else o.write(c);
        }
        return new Str(o.toByteArray());
    }
}
