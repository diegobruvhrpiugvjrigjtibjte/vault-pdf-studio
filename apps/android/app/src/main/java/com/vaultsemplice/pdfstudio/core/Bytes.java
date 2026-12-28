package com.vaultsemplice.pdfstudio.core;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/** Small work on bytes. */
public final class Bytes {
    private Bytes() { }
    private static final SecureRandom RND = new SecureRandom();
    public static byte[] random(int n) { var b = new byte[n]; RND.nextBytes(b); return b; }
    public static byte[] join(byte[]... l) { int n = 0; for (var x : l) n += x.length; var o = new byte[n]; n = 0; for (var x : l) { System.arraycopy(x, 0, o, n, x.length); n += x.length; } return o; }
    public static String hex(byte[] b) { return hex(b, b.length); }
    public static String hex(byte[] b, int n) { var s = new StringBuilder(n * 2); for (int i = 0; i < n; i++) { s.append(Character.forDigit((b[i] >> 4) & 15, 16)).append(Character.forDigit(b[i] & 15, 16)); } return s.toString(); }
    public static byte[] unhex(String s) { var b = new byte[s.length() / 2]; for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16); return b; }
    public static byte[] latin(String s) { return s.getBytes(StandardCharsets.ISO_8859_1); }
    public static String latin(byte[] b) { return new String(b, StandardCharsets.ISO_8859_1); }
    public static String latin(byte[] b, int at, int n) { return new String(b, at, n, StandardCharsets.ISO_8859_1); }
    public static String times(String s, int n) { var o = new StringBuilder(); for (int i = 0; i < n; i++) o.append(s); return o.toString(); }

    /** Bytes that grow, without copies when they are written or read. */
    public static final class Out extends ByteArrayOutputStream {
        public Out() { super(1024); }
        public Out(int n) { super(n); }
        public Out put(byte[] b) { write(b, 0, b.length); return this; }
        public Out put(String s) { for (int i = 0; i < s.length(); i++) write(s.charAt(i)); return this; }
        public Out u2(int... l) { for (int v : l) { write(v >> 8); write(v); } return this; }
        public Out u4(long... l) { for (long v : l) { write((int) (v >> 24)); write((int) (v >> 16)); write((int) (v >> 8)); write((int) v); } return this; }
        public byte at(int i) { return buf[i]; }
    }
}
