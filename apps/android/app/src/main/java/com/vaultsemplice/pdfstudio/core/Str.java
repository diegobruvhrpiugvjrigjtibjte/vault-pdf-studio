package com.vaultsemplice.pdfstudio.core;

import java.nio.charset.StandardCharsets;

/** A string of a PDF: bytes, with their meaning as text. */
public final class Str {
    public byte[] b;
    public Str(byte[] b) { this.b = b; }
    private static final String HIGH = "•†‡…—–ƒ⁄‹›−‰„“”‘’‚™ﬁﬂŁŒŠŸŽıłœšž\ufffd€", LOW = "˘ˇˆ˙˝˛˚˜";

    /** UTF-16, UTF-8 or the encoding of PDF documents. */
    public String text() {
        int n = b.length;
        if (n >= 2 && b[0] == (byte) 0xFE && b[1] == (byte) 0xFF) return new String(b, 2, n - 2, StandardCharsets.UTF_16BE);
        if (n >= 2 && b[0] == (byte) 0xFF && b[1] == (byte) 0xFE) return new String(b, 2, n - 2, StandardCharsets.UTF_16LE);
        if (n >= 3 && b[0] == (byte) 0xEF && b[1] == (byte) 0xBB && b[2] == (byte) 0xBF) return new String(b, 3, n - 3, StandardCharsets.UTF_8);
        var s = new StringBuilder(n);
        for (byte x : b) { int c = x & 255; s.append(c >= 0x80 && c <= 0xA0 ? HIGH.charAt(c - 0x80) : c >= 0x18 && c <= 0x1F ? LOW.charAt(c - 0x18) : (char) c); }
        return s.toString();
    }
    public static Str of(String s) {
        boolean plain = true; for (int i = 0; i < s.length(); i++) if (s.charAt(i) >= 127) plain = false;
        return new Str(plain ? s.getBytes(StandardCharsets.ISO_8859_1) : Bytes.join(new byte[]{(byte) 0xFE, (byte) 0xFF}, s.getBytes(StandardCharsets.UTF_16BE)));
    }
}
