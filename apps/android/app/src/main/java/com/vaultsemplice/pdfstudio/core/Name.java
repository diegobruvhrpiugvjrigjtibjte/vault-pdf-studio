package com.vaultsemplice.pdfstudio.core;

/** A name of a PDF, like /Page. */
public record Name(String v) { @Override public String toString() { return v; } }
