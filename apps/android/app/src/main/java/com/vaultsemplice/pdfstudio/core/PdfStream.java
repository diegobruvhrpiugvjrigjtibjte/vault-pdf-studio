package com.vaultsemplice.pdfstudio.core;

import java.util.Arrays;

/** A dictionary followed by data. The data is a part of a bigger array, so that big files are not copied. */
public final class PdfStream {
    public Dict d;
    public byte[] b;
    public int at, len;
    public PdfStream(Dict d, byte[] b) { this(d, b, 0, b.length); }
    public PdfStream(Dict d, byte[] b, int at, int len) { this.d = d; this.b = b; this.at = at; this.len = len; }
    public byte[] raw() { return at == 0 && len == b.length ? b : Arrays.copyOfRange(b, at, at + len); }
    public void set(byte[] x) { b = x; at = 0; len = x.length; }
}
