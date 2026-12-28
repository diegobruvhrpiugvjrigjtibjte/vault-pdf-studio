package com.vaultsemplice.pdfstudio.core;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Password protection of PDFs: reads every version (RC4, AES-128, AES-256), writes only AES-256 (revision 6). */
public final class Crypt {
    private byte[] key = {};
    private boolean old; // key made again for each object
    private String stm = "RC4", str = "RC4";
    public boolean plainMeta;
    private static final byte[] PAD = Bytes.unhex("28BF4E5E4E758A4164004E56FFFA01082E2E00B6D0683E802F0CA9FE6453697A");

    private static byte[] rc4(byte[] key, byte[] d) {
        var s = new int[256]; for (int i = 0; i < 256; i++) s[i] = i;
        for (int i = 0, j = 0; i < 256; i++) { j = (j + s[i] + (key[i % key.length] & 255)) & 255; int t = s[i]; s[i] = s[j]; s[j] = t; }
        var o = new byte[d.length]; int a = 0, b = 0;
        for (int k = 0; k < d.length; k++) { a = (a + 1) & 255; b = (b + s[a]) & 255; int t = s[a]; s[a] = s[b]; s[b] = t; o[k] = (byte) (d[k] ^ s[(s[a] + s[b]) & 255]); }
        return o;
    }
    private static byte[] cbc(byte[] key, byte[] iv, byte[] d, boolean enc, boolean pad) {
        try { var c = Cipher.getInstance(pad ? "AES/CBC/PKCS5Padding" : "AES/CBC/NoPadding"); c.init(enc ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv)); return c.doFinal(d); }
        catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
    private static byte[] sha(String how, byte[]... l) { try { var m = MessageDigest.getInstance(how); for (var x : l) m.update(x); return m.digest(); } catch (GeneralSecurityException e) { throw new IllegalStateException(e); } }
    private static byte[] md5(byte[]... l) { return sha("MD5", l); }
    private static byte[] cut(byte[] b, int a, int z) { return Arrays.copyOfRange(b, a, z); }
    private static boolean same(byte[] a, byte[] b, int n) { return MessageDigest.isEqual(cut(a, 0, n), cut(b, 0, n)); }
    private static byte[] little(int p) { return new byte[]{(byte) p, (byte) (p >> 8), (byte) (p >> 16), (byte) (p >> 24)}; }
    private static byte[] mix(byte[] k, int i) { var o = k.clone(); for (int j = 0; j < o.length; j++) o[j] ^= (byte) i; return o; }

    private static byte[] bytes(Doc doc, Dict e, String k) { return doc.get(e, k) instanceof Str s ? s.b : new byte[0]; }
    private static String method(Doc doc, Dict e, String k) {
        var n = doc.get(e, k) instanceof Name x ? x.v() : "Identity"; if (n.equals("Identity")) return n; var f = doc.d(doc.get(doc.d(doc.get(e, "CF")), n));
        return doc.get(f, "CFM") instanceof Name m ? switch (m.v()) { case "AESV2", "AESV3" -> "AES"; case "None" -> "Identity"; default -> "RC4"; } : "RC4";
    }
    /** The key of the file, or an exception with code "password" when the password is wrong. */
    public static Crypt open(Doc doc, Dict e, byte[] id, String password) {
        if (doc.get(e, "Filter") instanceof Name x && !x.v().equals("Standard")) throw new PdfFail("password", "unknown protection");
        int V = (int) doc.num(e, "V", 0), R = (int) doc.num(e, "R", 0), bits = (int) doc.num(e, "Length", 40); if (bits < 40) bits *= 8;
        byte[] O = bytes(doc, e, "O"), U = bytes(doc, e, "U"); int P = (int) doc.num(e, "P", 0); boolean meta = doc.get(e, "EncryptMetadata") != Boolean.FALSE;
        var c = new Crypt(); c.plainMeta = !meta;
        if (V >= 4) { c.stm = method(doc, e, "StmF"); c.str = method(doc, e, "StrF"); if (V == 4) bits = 128; }
        if (V == 1) bits = 40;
        if (R >= 5) {
            byte[] UE = bytes(doc, e, "UE"), OE = bytes(doc, e, "OE"), none = {}, zero = new byte[16]; if (U.length < 48 || O.length < 48 || UE.length < 32 || OE.length < 32) throw new PdfFail("damaged");
            for (var pw : new byte[][]{utf8(password), utf8(Normalizer.normalize(password, Normalizer.Form.NFKC))}) {
                if (same(hash(R, pw, cut(U, 32, 40), none), U, 32)) { c.key = cbc(hash(R, pw, cut(U, 40, 48), none), zero, cut(UE, 0, 32), false, false); return c; }
                var u = cut(U, 0, 48); if (same(hash(R, pw, cut(O, 32, 40), u), O, 32)) { c.key = cbc(hash(R, pw, cut(O, 40, 48), u), zero, cut(OE, 0, 32), false, false); return c; }
            }
            throw new PdfFail("password");
        }
        c.old = true; if (O.length < 32 || U.length < 16 || R == 2 && U.length < 32) throw new PdfFail("damaged"); int n = Math.min(16, Math.max(5, bits / 8));
        for (var raw : new byte[][]{password.getBytes(StandardCharsets.ISO_8859_1), password.getBytes(StandardCharsets.UTF_8)}) {
            int take = Math.min(32, raw.length); var pw = Bytes.join(cut(raw, 0, take), cut(PAD, 0, 32 - take)); var k = keyOf(pw, O, P, id, R, meta, n); if (good(k, U, id, R)) { c.key = k; return c; }
            var h = md5(pw); if (R >= 3) for (int i = 0; i < 50; i++) h = md5(h); h = cut(h, 0, n); // owner password: it hides the one of the user
            var u = cut(O, 0, 32); if (R == 2) u = rc4(h, u); else for (int i = 19; i >= 0; i--) u = rc4(mix(h, i), u);
            k = keyOf(u, O, P, id, R, meta, n); if (good(k, U, id, R)) { c.key = k; return c; }
        }
        throw new PdfFail("password");
    }
    private static byte[] keyOf(byte[] pw, byte[] O, int P, byte[] id, int R, boolean meta, int n) {
        var k = md5(pw, cut(O, 0, 32), little(P), id, R >= 4 && !meta ? new byte[]{-1, -1, -1, -1} : new byte[0]); if (R >= 3) for (int i = 0; i < 50; i++) k = md5(cut(k, 0, n)); return cut(k, 0, n);
    }
    private static boolean good(byte[] k, byte[] U, byte[] id, int R) {
        if (R == 2) return same(rc4(k, PAD), U, 32); var x = rc4(k, md5(PAD, id)); for (int i = 1; i <= 19; i++) x = rc4(mix(k, i), x); return same(x, U, 16);
    }
    private static byte[] utf8(String s) { var b = s.getBytes(StandardCharsets.UTF_8); return b.length > 127 ? cut(b, 0, 127) : b; }
    private static byte[] hash(int r, byte[] pw, byte[] salt, byte[] u) {
        var k = sha("SHA-256", pw, salt, u); if (r < 6) return k;
        for (int i = 0; ; i++) {
            byte[] one = Bytes.join(pw, k, u), all = new byte[one.length * 64]; for (int j = 0; j < 64; j++) System.arraycopy(one, 0, all, j * one.length, one.length);
            var e = cbc(cut(k, 0, 16), cut(k, 16, 32), all, true, false); int m = 0; for (int j = 0; j < 16; j++) m += e[j] & 255; m %= 3;
            k = sha(m == 0 ? "SHA-256" : m == 1 ? "SHA-384" : "SHA-512", e);
            if (i >= 63 && (e[e.length - 1] & 255) <= i - 31) return cut(k, 0, 32);
        }
    }

    public byte[] decrypt(byte[] d, int num, int gen, boolean text) {
        var how = text ? str : stm; if (how.equals("Identity")) return d; var k = key;
        if (old) k = cut(md5(key, new byte[]{(byte) num, (byte) (num >> 8), (byte) (num >> 16), (byte) gen, (byte) (gen >> 8)}, how.equals("AES") ? Bytes.latin("sAlT") : new byte[0]), 0, Math.min(16, key.length + 5));
        if (how.equals("RC4")) return rc4(k, d);
        if (d.length < 32) return new byte[0]; int len = 16 + (d.length - 16) / 16 * 16; byte[] body = cut(d, 16, len), iv = cut(d, 0, 16);
        try { return cbc(k, iv, body, false, true); } catch (IllegalStateException e) { return cbc(k, iv, body, false, false); }
    }
    public byte[] encrypt(byte[] d) { var iv = Bytes.random(16); return Bytes.join(iv, cbc(key, iv, d, true, true)); }

    /** The protection and the dictionary that goes in the file. */
    public record Made(Crypt c, Dict d) { }
    /** A new AES-256 protection. */
    public static Made create(String open, String owner, boolean print, boolean copy, boolean edit) {
        byte[] key = Bytes.random(32), us = Bytes.random(16), os = Bytes.random(16), up = utf8(Normalizer.normalize(open, Normalizer.Form.NFKC)), op = utf8(Normalizer.normalize(owner, Normalizer.Form.NFKC)), zero = new byte[16], none = {};
        byte[] U = Bytes.join(hash(6, up, cut(us, 0, 8), none), us), UE = cbc(hash(6, up, cut(us, 8, 16), none), zero, key, true, false), O = Bytes.join(hash(6, op, cut(os, 0, 8), U), os), OE = cbc(hash(6, op, cut(os, 8, 16), U), zero, key, true, false);
        int P = -4; if (!print) P &= ~(4 | 2048); if (!copy) P &= ~16; if (!edit) P &= ~(8 | 32 | 256 | 1024); P |= 512; // reading aloud is always allowed
        byte[] perm = Bytes.join(little(P), new byte[]{-1, -1, -1, -1, 'T', 'a', 'd', 'b'}, Bytes.random(4)), perms; try { var c = Cipher.getInstance("AES/ECB/NoPadding"); c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES")); perms = c.doFinal(perm); } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
        var d = new Dict().with("Filter", new Name("Standard")).with("V", 5).with("R", 6).with("Length", 256).with("P", P).with("U", new Str(U)).with("UE", new Str(UE)).with("O", new Str(O)).with("OE", new Str(OE)).with("Perms", new Str(perms))
            .with("CF", new Dict().with("StdCF", new Dict().with("CFM", new Name("AESV3")).with("AuthEvent", new Name("DocOpen")).with("Length", 32))).with("StmF", new Name("StdCF")).with("StrF", new Name("StdCF"));
        var c = new Crypt(); c.key = key; c.stm = c.str = "AES"; return new Made(c, d);
    }
}
