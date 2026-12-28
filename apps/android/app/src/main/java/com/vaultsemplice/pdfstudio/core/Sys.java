package com.vaultsemplice.pdfstudio.core;

/** What the operating system does for the engine: pictures and letters that the standard fonts do not have. */
public interface Sys {
    /** A picture file, turned the right way when asked; null when it cannot be read. */
    Pixels decode(byte[] file, boolean turn);
    byte[] jpeg(Pixels p, double quality);
    /** The text of an item drawn k times bigger. */
    Pixels text(Item it, double k);
}
