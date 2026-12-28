package com.vaultsemplice.pdfstudio.core;

/** Something that went wrong, with a code the interface turns into words. */
public final class PdfFail extends RuntimeException {
    public final String code;
    public PdfFail(String code) { this(code, null); }
    public PdfFail(String code, String detail) { super(detail == null ? code : detail); this.code = code; }
}
