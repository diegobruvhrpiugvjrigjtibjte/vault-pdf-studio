package com.vaultsemplice.pdfstudio.core;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** A font of the document: what its codes mean, how wide they are and which letters it can write. */
public final class PdfFont {
    public String id = "", name = "?", fam = "sans";
    public boolean bold, italic, missing, wide, vertical, type3;
    /** Number of the first instruction that uses it; -1 when not known. */
    public int op = -1;
    /** Bytes for each letter when writing; 0 = only the letters already seen on the page. */
    public int unit;
    public record Seen(int code, double w) { }
    public final Map<String, Integer> map = new LinkedHashMap<>();
    public final Map<String, Seen> seen = new LinkedHashMap<>();
    public Doc src; public Dict d;
    private final Map<Integer, String> uni = new LinkedHashMap<>();
    private final Map<Integer, Double> widths = new HashMap<>();
    private final List<long[]> space = new ArrayList<>(), cids = new ArrayList<>();
    private double def; private boolean identity = true, ucs;

    public double width(int code) { var w = widths.get(wide ? cid(code) : code); return w == null ? def : w; }
    public int cid(int code) { if (identity) return code; for (var c : cids) if (code >= c[0] && code <= c[1]) return (int) (c[2] + code - c[0]); return 0; }
    public String letter(int code) { var u = uni.get(code); return u != null ? u : ucs ? plain(String.valueOf((char) code)) : ""; }
    /** The codes of a string: code, how many bytes, code, how many bytes… */
    public int[] codes(byte[] b) {
        if (!wide) { var o = new int[b.length * 2]; for (int i = 0; i < b.length; i++) { o[i * 2] = b[i] & 255; o[i * 2 + 1] = 1; } return o; }
        var o = new int[b.length * 2]; int at = 0;
        for (int i = 0; i < b.length; ) {
            int n = 0; if (!space.isEmpty()) { long v = 0; for (int l = 1; l <= 4 && i + l <= b.length && n == 0; l++) { v = (v << 8) | (b[i + l - 1] & 255); for (var s : space) if (s[0] == l && v >= s[1] && v <= s[2]) { n = l; break; } } }
            if (n == 0) n = Math.min(2, b.length - i); int c = 0; for (int k = 0; k < n; k++) c = (c << 8) | (b[i + k] & 255); o[at++] = c; o[at++] = n; i += n;
        }
        return at == o.length ? o : java.util.Arrays.copyOf(o, at);
    }

    public static String plain(String s) {
        if (s.isEmpty()) return s; if (s.length() == 1 && s.charAt(0) < 0xA0) return s; s = Normalizer.normalize(s, Normalizer.Form.NFC); var o = new StringBuilder();
        for (int i = 0; i < s.length(); i++) { char c = s.charAt(i); if (c >= '\ufb00' && c <= '\ufb06') o.append(Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFKC)); else o.append(c == '\u00a0' ? ' ' : c == '\u00ad' ? '-' : c); } return o.toString();
    }

    private static final String HIGH_WIN = "€\u0081‚ƒ„…†‡ˆ‰Š‹Œ\u008dŽ\u008f\u0090‘’“”•–—˜™š›œ\u009džŸ";
    private static final String HIGH_MAC = "ÄÅÇÉÑÖÜáàâäãåçéèêëíìîïñóòôöõúùûü†°¢£§•¶ß®©™´¨≠ÆØ∞±≤≥¥µ∂∑∏π∫ªºΩæø¿¡¬√ƒ≈∆«»…\u00a0ÀÃÕŒœ–—“”‘’÷◊ÿŸ⁄€‹›ﬁﬂ‡·‚„‰ÂÊÁËÈÍÎÏÌÓÔ\uf8ffÒÚÛÙıˆ˜¯˘˙˚¸˝˛ˇ";
    private static final Map<String, String> NAMES = new HashMap<>(), MARK = new HashMap<>();
    static {
        var l = "exclam ! quotedbl \" numbersign # dollar $ percent % ampersand & quotesingle ' parenleft ( parenright ) asterisk * plus + comma , hyphen - period . slash / colon : semicolon ; less < equal = greater > question ? at @ bracketleft [ backslash \\ bracketright ] asciicircum ^ underscore _ grave ` braceleft { bar | braceright } asciitilde ~ zero 0 one 1 two 2 three 3 four 4 five 5 six 6 seven 7 eight 8 nine 9 Euro € quoteleft ‘ quoteright ’ quotedblleft “ quotedblright ” quotesinglbase ‚ quotedblbase „ bullet • endash – emdash — ellipsis … trademark ™ fi fi fl fl ff ff ffi ffi ffl ffl degree ° section § copyright © registered ® guillemotleft « guillemotright » guilsinglleft ‹ guilsinglright › germandbls ß ae æ AE Æ oe œ OE Œ oslash ø Oslash Ø dotlessi ı sterling £ yen ¥ cent ¢ plusminus ± multiply × divide ÷ mu µ onesuperior ¹ twosuperior ² threesuperior ³ ordfeminine ª ordmasculine º periodcentered · exclamdown ¡ questiondown ¿ minus − paragraph ¶ dagger † daggerdbl ‡ onehalf ½ onequarter ¼ threequarters ¾ logicalnot ¬ macron ¯ acute ´ dieresis ¨ cedilla ¸".split(" ");
        NAMES.put("space", " "); NAMES.put("nbspace", " "); for (int i = 0; i + 1 < l.length; i += 2) NAMES.put(l[i], l[i + 1]);
        var m = "grave \u0300 acute \u0301 circumflex \u0302 tilde \u0303 dieresis \u0308 ring \u030a caron \u030c cedilla \u0327 ogonek \u0328 macron \u0304 breve \u0306 dotaccent \u0307 hungarumlaut \u030b".split(" "); for (int i = 0; i < m.length; i += 2) MARK.put(m[i], m[i + 1]);
    }
    private static final Pattern UNI = Pattern.compile("^(?:uni([0-9A-F]{4})|u([0-9A-F]{4,6}))$"), ACCENT = Pattern.compile("^([A-Za-z])([a-z]+)$");
    public static String byName(String n) {
        var v = NAMES.get(n); if (v != null) return v; if (n.length() == 1 && (n.charAt(0) | 32) >= 'a' && (n.charAt(0) | 32) <= 'z') return n; int dot = n.indexOf('.'); if (dot > 0) return byName(n.substring(0, dot));
        var m = UNI.matcher(n); if (m.find()) { int c = Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(2), 16); return c > 0x10FFFF || c >= 0xD800 && c <= 0xDFFF ? "" : new String(Character.toChars(c)); }
        m = ACCENT.matcher(n); return m.find() && MARK.containsKey(m.group(2)) ? Normalizer.normalize(m.group(1) + MARK.get(m.group(2)), Normalizer.Form.NFC) : "";
    }

    /** Width of a letter in a standard font, in thousandths; 0 when the font does not have it. */
    public static int stdWidth(String fam, boolean b, boolean i, String ch) {
        if (ch.length() != 1) return 0; int k = Metrics.SET.indexOf(ch.charAt(0)); return k < 0 ? 0 : fam.equals("mono") ? 600 : Metrics.W.get(fam + (b ? "B" : "") + (i && fam.equals("serif") ? "I" : ""))[k];
    }
    public static double textWidth(String s, String fam, boolean bold, double size) { double w = 0; for (int i = 0; i < s.length(); i++) w += stdWidth(fam, bold, false, s.substring(i, i + 1)); return w * size / 1000; }
    public static byte[] winAnsi(String s) { var o = new byte[s.length()]; for (int i = 0; i < o.length; i++) { char c = s.charAt(i); int k = HIGH_WIN.indexOf(c); o[i] = (byte) (k >= 0 ? 128 + k : c < 256 ? c : '?'); } return o; }
    public static boolean latin(String s) { for (int i = 0; i < s.length(); i++) { char c = s.charAt(i); if (!(c >= ' ' && c <= '~' || c >= 0xa1 && c <= 0xff && c != 0xad || c > 255 && HIGH_WIN.indexOf(c) >= 0)) return false; } return true; }

    private static final int CI = Pattern.CASE_INSENSITIVE;
    private static final Pattern SUBSET = Pattern.compile("^[A-Z]{6}\\+"), MONO = Pattern.compile("cour|mono|consol|code|typewriter", CI), SANS = Pattern.compile("sans|arial|helv|calibri|verdana|segoe|tahoma", CI), SERIF = Pattern.compile("times|serif|roman|georgia|garamond|cambria|book|palat|minion|^cm[rbt]|^lm", CI), BOLD = Pattern.compile("bold|black|heavy|semib", CI), ITAL = Pattern.compile("ital|obli", CI), REG = Pattern.compile("[-,](Regular|Roman|Normal)$", CI), PSMT = Pattern.compile("(PS)?MT\\b");
    private static final Pattern BFCHAR = Pattern.compile("beginbfchar([\\s\\S]*?)endbfchar"), BFRANGE = Pattern.compile("beginbfrange([\\s\\S]*?)endbfrange"), CSPACE = Pattern.compile("begincodespacerange([\\s\\S]*?)endcodespacerange"), CIDR = Pattern.compile("begincidrange([\\s\\S]*?)endcidrange"), CIDC = Pattern.compile("begincidchar([\\s\\S]*?)endcidchar");
    private static final Pattern ONE = Pattern.compile("<([0-9a-fA-F\\s]{1,12})>\\s*<([0-9a-fA-F\\s]*)>"), MANY = Pattern.compile("<([0-9a-fA-F]{1,8})>\\s*<([0-9a-fA-F]{1,8})>\\s*(?:<([0-9a-fA-F\\s]+)>|\\[([^\\]]*)\\])"), HEXES = Pattern.compile("<([0-9a-fA-F]*)>"), TWO = Pattern.compile("<([0-9a-fA-F]{2,8})>\\s*<([0-9a-fA-F]{2,8})>"), THREE = Pattern.compile("<([0-9a-fA-F]{2,8})>\\s*<([0-9a-fA-F]{2,8})>\\s*([0-9]{1,6})"), PAIR = Pattern.compile("<([0-9a-fA-F]{2,8})>\\s*([0-9]{1,6})");
    private static List<String[]> all(String s, Pattern block, Pattern row) {
        var o = new ArrayList<String[]>(); var b = block.matcher(s); while (b.find()) { var m = row.matcher(b.group(1)); while (m.find()) { var g = new String[m.groupCount() + 1]; for (int i = 0; i < g.length; i++) g[i] = m.group(i); o.add(g); } } return o;
    }
    private static String uni(String h) { h = h.replaceAll("\\s", ""); var o = new StringBuilder(); for (int i = 0; i + 3 < h.length(); i += 4) o.append((char) Integer.parseInt(h.substring(i, i + 4), 16)); if (h.length() == 2) o.append((char) Integer.parseInt(h, 16)); return o.toString(); }
    private static int hx(String h) { return (int) Long.parseLong(h.replaceAll("\\s", ""), 16); }
    private void can(int c, String u) { u = plain(u); if (u.isEmpty()) return; for (int i = 0; i < u.length(); i++) if (u.charAt(i) < 32 || u.charAt(i) == '\ufffd') return; map.putIfAbsent(u, c); }
    private void add(int c, String u) { uni.putIfAbsent(c, plain(u)); can(c, u); }

    public static PdfFont read(Doc doc, Dict d, String id) {
        var f = new PdfFont(); f.id = id; f.src = doc; f.d = d; String type = doc.nm(d, "Subtype"), full = doc.nm(d, "BaseFont"), n = SUBSET.matcher(full).replaceFirst(""); boolean subset = !n.equals(full); f.wide = type.equals("Type0"); f.type3 = type.equals("Type3");
        var k0 = f.wide ? doc.arr(d, "DescendantFonts") : null; var kid = k0 != null && !k0.isEmpty() ? doc.d(k0.get(0)) : null; var fd = doc.sub(kid != null ? kid : d, "FontDescriptor"); long flags = doc.num(fd, "Flags", 0);
        f.missing = !f.type3 && (fd == null || !(fd.has("FontFile") || fd.has("FontFile2") || fd.has("FontFile3")));
        f.fam = MONO.matcher(n).find() || (flags & 1) != 0 ? "mono" : SANS.matcher(n).find() ? "sans" : (flags & 2) != 0 || SERIF.matcher(n).find() ? "serif" : "sans";
        f.bold = BOLD.matcher(n).find() || doc.num(fd, "FontWeight", 0) >= 600 || (flags & 262144) != 0; f.italic = ITAL.matcher(n).find() || (flags & 64) != 0;
        n = PSMT.matcher(REG.matcher(n).replaceFirst("")).replaceAll("").replace('-', ' ').replace(',', ' '); f.name = n.isEmpty() ? "?" : n;
        // ---- the table that says which letter every code is
        boolean table = false;
        if (doc.get(d, "ToUnicode") instanceof PdfStream tu) try {
            var s = text(doc, tu);
            for (var m : all(s, BFCHAR, ONE)) { table = true; f.add(hx(m[1]), uni(m[2])); }
            for (var m : all(s, BFRANGE, MANY)) {
                int a = hx(m[1]), z = Math.min(hx(m[2]), a + 65535); if (m[4] != null) { int i = 0; var q = HEXES.matcher(m[4]); while (q.find()) { table = true; f.add(a + i++, uni(q.group(1))); } continue; }
                var u = uni(m[3]); if (!u.isEmpty()) for (int c = a; c <= z; c++) { table = true; f.add(c, u.substring(0, u.length() - 1) + (char) (u.charAt(u.length() - 1) + c - a)); }
            }
        } catch (IllegalArgumentException e) { /* damaged table: the letters seen are enough */ }
        // ---- widths and encoding
        if (f.wide) {
            f.unit = 2; f.def = doc.val(kid == null ? null : kid.get("DW"), 1000); var enc = doc.get(d, "Encoding"); var w = doc.arr(kid, "W");
            if (w != null) for (int i = 0; i + 1 < w.size(); ) { int a = (int) doc.val(w.get(i)); if (doc.of(w.get(i + 1)) instanceof Arr l) { for (int j = 0; j < l.size(); j++) f.widths.put(a + j, doc.val(l.get(j))); i += 2; } else { if (i + 2 >= w.size()) break; int z = Math.min((int) doc.val(w.get(i + 1)), a + 70000); double v = doc.val(w.get(i + 2)); for (int c = a; c <= z; c++) f.widths.put(c, v); i += 3; } }
            if (enc instanceof Name e) { f.vertical = e.v().endsWith("-V"); if (!e.v().equals("Identity-H") && !e.v().equals("Identity-V")) { f.unit = 0; f.ucs = !table && (e.v().contains("UCS2") || e.v().contains("UTF16")); } }
            else if (enc instanceof PdfStream cm) {
                f.unit = 0; f.identity = false; f.vertical = doc.num(cm.d, "WMode", 0) == 1; var s = text(doc, cm);
                for (var m : all(s, CSPACE, TWO)) f.space.add(new long[]{m[1].length() / 2, Long.parseLong(m[1], 16), Long.parseLong(m[2], 16)});
                for (var m : all(s, CIDR, THREE)) f.cids.add(new long[]{Long.parseLong(m[1], 16), Long.parseLong(m[2], 16), Long.parseLong(m[3])});
                for (var m : all(s, CIDC, PAIR)) { long c = Long.parseLong(m[1], 16); f.cids.add(new long[]{c, c, Long.parseLong(m[2])}); }
                if (f.cids.isEmpty()) f.identity = true;
            }
            return f;
        }
        f.unit = f.type3 ? 0 : 1; f.def = doc.val(fd == null ? null : fd.get("MissingWidth")); var fm = f.type3 ? doc.nums(d.get("FontMatrix"), 6) : null; double k3 = fm != null ? Math.abs(fm[0]) * 1000 : 1;
        var en = doc.get(d, "Encoding"); var ed = en instanceof Dict x ? x : null; String bas = ed != null ? doc.nm(ed, "BaseEncoding") : en instanceof Name x ? x.v() : ""; boolean symbolic = (flags & 4) != 0; var own = new LinkedHashMap<Integer, String>();
        var df = doc.arr(ed, "Differences"); if (df != null) { int c = 0; for (var q : df) { var v = doc.of(q); if (v instanceof Name nm) own.put(c++, byName(nm.v())); else c = (int) doc.val(v); } }
        if (!full.contains("Symbol") && !full.contains("Dingbats")) {
            if (!bas.isEmpty() || !symbolic || !table) for (int c = 32; c < 127; c++) own.putIfAbsent(c, String.valueOf((char) c));
            if (bas.contains("Mac")) for (int i = 0; i < HIGH_MAC.length(); i++) own.putIfAbsent(128 + i, HIGH_MAC.substring(i, i + 1)); else if (bas.contains("WinAnsi") || !table && type.equals("TrueType")) { for (int i = 0; i < 32; i++) own.putIfAbsent(128 + i, HIGH_WIN.substring(i, i + 1)); for (int c = 160; c < 256; c++) own.putIfAbsent(c, String.valueOf((char) c)); }
        }
        for (var e : own.entrySet()) { if (e.getValue().isEmpty()) continue; f.uni.putIfAbsent(e.getKey(), plain(e.getValue())); if (!subset || f.missing) f.can(e.getKey(), e.getValue()); } // a font cut down to the letters it uses must not be trusted for the others
        if (f.type3) f.map.clear(); var ws = doc.arr(d, "Widths");
        if (ws != null) { int first = (int) doc.num(d, "FirstChar", 0); for (int i = 0; i < ws.size(); i++) f.widths.put(first + i, doc.val(ws.get(i)) * k3); }
        else for (var e : f.uni.entrySet()) { int w = stdWidth(f.fam, f.bold, f.italic, e.getValue()); if (w > 0) f.widths.put(e.getKey(), (double) w); }
        return f;
    }
    private static String text(Doc doc, PdfStream s) { var b = doc.data(s); return b == null ? "" : Bytes.latin(b); }
}
