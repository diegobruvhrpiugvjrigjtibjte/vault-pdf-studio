package com.vaultsemplice.pdfstudio.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** The font kept inside a document, made into one that a program can use: a PDF leaves out the names, the measures and the table of letters. */
public final class FontFile {
    private FontFile() { }
    // the first 229 names every CFF font knows, as letters (\u0001 and \u0002 are fi and fl)
    private static final String STD = " !\"#$%&’()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_‘abcdefghijklmnopqrstuvwxyz{|}~¡¢£⁄¥ƒ§¤'“«‹›\1\2–†‡·¶•‚„”»…‰¿`´ˆ˜¯˘˙¨˚¸˝˛ˇ—ÆªŁØŒºæıłøœß¹¬µ™Ð½±Þ¼÷¦°þ¾²®−ð×³©ÁÂÄÀÅÃÇÉÊËÈÍÎÏÌÑÓÔÖÒÕŠÚÛÜÙÝŸŽáâäàåãçéêëèíîïìñóôöòõšúûüùýÿž";
    private static int u2(byte[] b, int i) { return i >= 0 && i + 2 <= b.length ? (b[i] & 255) << 8 | b[i + 1] & 255 : 0; }
    private static long u4(byte[] b, int i) { return i >= 0 && i + 4 <= b.length ? (long) u2(b, i) << 16 | u2(b, i + 2) : 0; }

    /** A complete OpenType font called name, or null when it cannot be made. */
    public static byte[] make(PdfFont f, String name) { try { return f.src == null || f.d == null || f.type3 || f.missing ? null : build(f, f.src, f.d, name); } catch (RuntimeException e) { return null; } }
    private static Map<String, byte[]> tables(byte[] b) { var t = new HashMap<String, byte[]>(); int n = u2(b, 4); for (int i = 0; i < n; i++) { int o = 12 + i * 16; long at = u4(b, o + 8), len = u4(b, o + 12); if (at < b.length && o + 4 <= b.length) t.put(Bytes.latin(b, o, 4), Arrays.copyOfRange(b, (int) at, (int) Math.min(b.length, at + len))); } return t; }
    private static int in(Map<Integer, Integer> m, int k) { var v = m == null ? null : m.get(k); return v == null ? 0 : v; }
    private interface Gid { int of(int code, String u); }

    private static byte[] build(PdfFont f, Doc doc, Dict d, String name) {
        var k = f.wide ? doc.arr(d, "DescendantFonts") : null; var kid = k != null && !k.isEmpty() ? doc.d(k.get(0)) : null; var fd = doc.sub(kid != null ? kid : d, "FontDescriptor");
        byte[] raw = doc.get(fd, "FontFile2") instanceof PdfStream two ? doc.data(two) : doc.get(fd, "FontFile3") instanceof PdfStream three ? doc.data(three) : null; if (raw == null || raw.length < 20) return null;
        long sig = u4(raw, 0); boolean sfnt = sig == 0x00010000 || sig == 0x4F54544F || sig == 0x74727565; var t = sfnt ? tables(raw) : new HashMap<String, byte[]>(); var cff = sfnt ? t.get("CFF ") : raw; var c = cff != null ? new Cff(cff) : null; if (c == null && !t.containsKey("glyf")) return null;
        int glyphs = c != null ? c.count : u2(t.get("maxp"), 4), em = c != null ? c.em : u2(t.get("head"), 18); if (glyphs < 1 || em < 16) return null; long flags = doc.num(fd, "Flags", 0);
        // ---- which drawing every code is
        Gid gid; var gids = kid != null && doc.get(kid, "CIDToGIDMap") instanceof PdfStream g ? doc.data(g) : null;
        if (f.wide) gid = (code, u) -> { int cid = f.cid(code); return gids != null ? u2(gids, cid * 2) : c != null && c.cid ? in(c.ofCid, cid) : cid; };
        else if (c != null) {
            var named = new HashMap<Integer, String>(); var df = doc.arr(doc.get(d, "Encoding") instanceof Dict ed ? ed : null, "Differences"); if (df != null) { int i = 0; for (var q : df) { var v = doc.of(q); if (v instanceof Name nm) named.put(i++, nm.v()); else i = (int) doc.val(v); } }
            gid = (code, u) -> { var nm = named.get(code); var a = nm == null ? null : c.ofName.get(nm); if (a == null) a = c.ofLetter.get(u); return a != null ? a : in(c.ofCode, code); };
        } else {
            var m = t.containsKey("cmap") ? maps(t.get("cmap")) : new HashMap<Integer, Map<Integer, Integer>>();
            gid = (code, u) -> { int uni = in(m.get(3 << 16 | 1), u.codePointAt(0)), sym = in(m.get(3 << 16), 0xF000 + code), mac = in(m.get(1 << 16), code); if (sym == 0) sym = in(m.get(3 << 16), code); return (flags & 4) != 0 ? sym > 0 ? sym : mac > 0 ? mac : uni : uni > 0 ? uni : mac > 0 ? mac : sym; };
        }
        var list = new TreeMap<Integer, Integer>(); var wide = new HashMap<Integer, Double>(); var use = new ArrayList<Map.Entry<String, Integer>>(f.map.entrySet()); for (var e : f.seen.entrySet()) use.add(Map.entry(e.getKey(), e.getValue().code()));
        for (var e : use) { var u = e.getKey(); if (u.isEmpty() || u.length() != Character.charCount(u.codePointAt(0))) continue; int q = gid.of(e.getValue(), u); if (q <= 0 || q >= glyphs) continue; list.put(u.codePointAt(0), q); wide.put(q, f.width(e.getValue())); } if (list.isEmpty()) return null;
        // ---- the tables
        var o = new TreeMap<String, byte[]>(); if (c == null) for (var n : new String[]{"glyf", "loca", "cvt ", "fpgm", "prep", "head", "hhea", "hmtx", "maxp"}) if (t.containsKey(n)) o.put(n, t.get(n));
        if (c != null) {
            o.put("CFF ", cff); o.put("head", new Bytes.Out().u4(0x10000, 0x10000, 0, 0x5F0F3CF5).u2(3, em).u4(0, 0, 0, 0).u2(0, -em / 4, em, em, 0, 6, 2, 0, 0).toByteArray()); o.put("maxp", new Bytes.Out().u4(0x5000).u2(glyphs).toByteArray()); o.put("hhea", new Bytes.Out().u4(0x10000).u2(em * 4 / 5, -em / 5, 0, em, 0, 0, em, 1, 0, 0, 0, 0, 0, 0, 0, glyphs).toByteArray());
            var h = new Bytes.Out(); for (int i = 0; i < glyphs; i++) { var w = wide.get(i); h.u2((int) Math.round((w == null ? 500 : w) * em / 1000), 0); } o.put("hmtx", h.toByteArray());
        }
        if (!o.containsKey("head") || !o.containsKey("hhea") || !o.containsKey("hmtx") || !o.containsKey("loca") && c == null) return null; if (o.get("head").length < 54 || o.get("hhea").length < 36) return null;
        int up = (short) u2(o.get("hhea"), 4), down = (short) u2(o.get("hhea"), 6); if (up <= 0 || up > em * 3 || down < -em * 2 || down > 0) { up = em * 4 / 5; down = -em / 5; var h = o.get("hhea").clone(); h[4] = (byte) (up >> 8); h[5] = (byte) up; h[6] = (byte) (down >> 8); h[7] = (byte) down; o.put("hhea", h); }
        if (!list.containsKey(32) && c == null && t.containsKey("cmap")) for (var m : maps(t.get("cmap")).values()) { int sp = in(m, 32); if (sp > 0 && sp < glyphs) { list.put(32, sp); break; } }
        var four = new ArrayList<Map.Entry<Integer, Integer>>(); for (var x : list.entrySet()) if (x.getKey() < 0xFFFF) four.add(x); int seg = four.size() + 1, pow = 1, lg = 0; while (pow * 2 <= seg) { pow *= 2; lg++; }
        var f4 = new Bytes.Out().u2(4, 16 + seg * 8, 0, seg * 2, pow * 2, lg, seg * 2 - pow * 2); for (var x : four) f4.u2(x.getKey()); f4.u2(0xFFFF, 0); for (var x : four) f4.u2(x.getKey()); f4.u2(0xFFFF); for (var x : four) f4.u2(x.getValue() - x.getKey() & 0xFFFF); f4.u2(1); for (int i = 0; i < seg; i++) f4.u2(0); var b4 = f4.toByteArray();
        var f12 = new Bytes.Out().u2(12, 0).u4(16 + list.size() * 12L, 0, list.size()); for (var x : list.entrySet()) f12.u4(x.getKey(), x.getKey(), x.getValue()); o.put("cmap", new Bytes.Out().u2(0, 2, 3, 1).u4(20).u2(3, 10).u4(20 + b4.length).put(b4).put(f12.toByteArray()).toByteArray());
        var nt = new Bytes.Out(); var data = new Bytes.Out(); int[] ids = {1, 2, 3, 4, 5, 6}; String[] says = {name, "Regular", name, name, "Version 1.0", name}; nt.u2(0, 6, 78); for (int i = 0; i < 6; i++) { var b = says[i].getBytes(StandardCharsets.UTF_16BE); nt.u2(3, 1, 0x409, ids[i], b.length, data.size()); data.put(b); } o.put("name", nt.put(data.toByteArray()).toByteArray()); o.put("post", new Bytes.Out().u4(0x30000, 0).u2(-em / 10, em / 20).u4(0, 0, 0, 0, 0).toByteArray());
        o.put("OS/2", new Bytes.Out().u2(3, em / 2, 400, 5, 0, em / 2, em / 2, 0, em / 10, em / 2, em / 2, 0, em / 3, em / 20, em / 4, 0).put(new byte[10]).u4(1, 0, 0, 0).put("    ").u2(0x40, Math.min(0xFFFF, list.firstKey()), Math.min(0xFFFF, list.lastKey()), up, down, 0, Math.max(0, up), Math.max(0, -down)).u4(1, 0).u2(em / 2, em * 7 / 10, 0, 32, 1).toByteArray());
        // ---- one file
        int count = o.size(); pow = 1; lg = 0; while (pow * 2 <= count) { pow *= 2; lg++; } var r = new Bytes.Out().u4(c != null ? 0x4F54544F : 0x10000).u2(count, pow * 16, lg, count * 16 - pow * 16); int at = 12 + count * 16;
        for (var e : o.entrySet()) { var b = e.getValue(); int sum = 0; for (int i = 0; i < b.length; i += 4) sum += (b[i] & 255) << 24 | (i + 1 < b.length ? (b[i + 1] & 255) << 16 : 0) | (i + 2 < b.length ? (b[i + 2] & 255) << 8 : 0) | (i + 3 < b.length ? b[i + 3] & 255 : 0); r.put(e.getKey()).u4(sum, at, b.length); at += b.length + 3 & ~3; }
        for (var b : o.values()) { r.put(b); r.put(new byte[(4 - b.length % 4) % 4]); } return r.toByteArray();
    }

    /** The tables of letters of a font: platform * 65536 + encoding, then letter and drawing. */
    private static Map<Integer, Map<Integer, Integer>> maps(byte[] c) {
        var all = new LinkedHashMap<Integer, Map<Integer, Integer>>();
        for (int i = 0; i < u2(c, 2); i++) {
            var m = new HashMap<Integer, Integer>(); int s = (int) u4(c, 8 + i * 8), kind = u2(c, s); all.put(u2(c, 4 + i * 8) << 16 | u2(c, 6 + i * 8), m); if (kind == 0) for (int u = 0; u < 256 && s + 6 + u < c.length; u++) m.put(u, c[s + 6 + u] & 255); else if (kind == 6) { int a = u2(c, s + 6); for (int u = 0; u < u2(c, s + 8); u++) m.put(a + u, u2(c, s + 10 + u * 2)); }
            else if (kind == 4) { int n = u2(c, s + 6) / 2; for (int q = 0; q < n; q++) { int z = u2(c, s + 14 + q * 2), a = u2(c, s + 16 + n * 2 + q * 2), d = u2(c, s + 16 + n * 4 + q * 2), ro = s + 16 + n * 6 + q * 2, r = u2(c, ro); for (int u = a; u <= z && u < 0xFFFF; u++) { int id = r != 0 ? u2(c, ro + r + (u - a) * 2) : u; if (id != 0 || r == 0) m.put(u, id + d & 0xFFFF); } } }
            else if (kind == 12) for (long q = 0; q < Math.min(u4(c, s + 12), 20000); q++) { int p = s + 16 + (int) q * 12; long a = u4(c, p), z = u4(c, p + 4), d = u4(c, p + 8); for (long u = a; u <= z && u - a < 70000; u++) m.put((int) u, (int) (d + u - a)); }
        }
        return all;
    }

    /** What is needed of a font in the compact format: how many drawings, their names, numbers and codes. */
    private static final class Cff {
        final byte[] b; int count, em = 1000; boolean cid; final Map<Integer, Integer> ofCid = new HashMap<>(), ofCode = new HashMap<>(); final Map<String, Integer> ofName = new HashMap<>(), ofLetter = new HashMap<>();
        private int end;
        private List<int[]> index(int p) {
            int n = u2(b, p); var l = new ArrayList<int[]>(); if (n == 0) { end = p + 2; return l; } int s = b[p + 2], at = p + 2 + (n + 1) * s, last = 0; for (int i = 0; i <= n; i++) { int v = 0; for (int k = 0; k < s; k++) v = v << 8 | b[p + 3 + i * s + k] & 255; if (i > 0) l.add(new int[]{at + last, at + v}); last = v; } end = at + last; return l;
        }
        private static Map<Integer, List<Double>> words(byte[] b, int i, int z) {
            var d = new HashMap<Integer, List<Double>>(); var a = new ArrayList<Double>();
            while (i < z) {
                int x = b[i++] & 255; if (x <= 21) { if (x == 12) x = 1200 + (b[i++] & 255); d.put(x, a); a = new ArrayList<>(); } else if (x == 28) { a.add((double) (short) u2(b, i)); i += 2; } else if (x == 29) { a.add((double) (int) u4(b, i)); i += 4; }
                else if (x == 30) { var s = new StringBuilder(); for (boolean on = true; on; ) { int v = b[i++] & 255; for (int q : new int[]{v >> 4, v & 15}) { if (q == 15) { on = false; break; } s.append(q < 10 ? String.valueOf(q) : q == 10 ? "." : q == 11 ? "E" : q == 12 ? "E-" : q == 14 ? "-" : ""); } } double r = 0; try { r = Double.parseDouble(s.toString()); } catch (NumberFormatException e) { /* zero */ } a.add(r); }
                else if (x >= 32 && x <= 246) a.add(x - 139.0); else if (x >= 247 && x <= 250) a.add((x - 247) * 256.0 + (b[i++] & 255) + 108); else if (x >= 251 && x <= 254) a.add(-(x - 251) * 256.0 - (b[i++] & 255) - 108);
            }
            return d;
        }
        private static int one(Map<Integer, List<Double>> w, int k) { var v = w.get(k); return v == null || v.isEmpty() ? 0 : (int) (double) v.get(0); }
        Cff(byte[] b) {
            this.b = b; index(b[2]); var top = index(end); var str = index(end); var w = words(b, top.get(0)[0], top.get(0)[1]); cid = w.containsKey(1230); var m = w.get(1207); if (m != null && !m.isEmpty() && m.get(0) > 0) em = (int) Math.min(16384, Math.max(16, Math.round(1 / m.get(0)))); count = u2(b, one(w, 17));
            var sid = new int[count]; int p = one(w, 15); if (p <= 2) for (int g = 0; g < count; g++) sid[g] = g; else { int kind = b[p++]; for (int g = 1; g < count; ) { int v = u2(b, p), left = 0; p += 2; if (kind == 1) left = b[p++] & 255; else if (kind == 2) { left = u2(b, p); p += 2; } for (int k = 0; k <= left && g < count; k++) sid[g++] = v + k; } }
            for (int g = 1; g < count; g++) { if (cid) { ofCid.put(sid[g], g); continue; } if (sid[g] >= 391 && sid[g] - 391 < str.size()) { var s = str.get(sid[g] - 391); var n = Bytes.latin(b, s[0], s[1] - s[0]); ofName.putIfAbsent(n, g); var u = PdfFont.byName(n); if (!u.isEmpty()) ofLetter.putIfAbsent(u, g); } else if (sid[g] <= STD.length() && sid[g] > 0) ofLetter.putIfAbsent(STD.substring(sid[g] - 1, sid[g]), g); }
            int e = one(w, 16); if (cid || e <= 1) return; int fmt = b[e] & 127, cnt = b[e + 1] & 255; e += 2; if (fmt == 0) for (int g = 1; g <= cnt; g++) ofCode.put(b[e++] & 255, g); else for (int g = 1, r = 0; r < cnt; r++) { int first = b[e++] & 255, left = b[e++] & 255; for (int q = 0; q <= left; q++) ofCode.put(first + q, g++); }
        }
    }
}
