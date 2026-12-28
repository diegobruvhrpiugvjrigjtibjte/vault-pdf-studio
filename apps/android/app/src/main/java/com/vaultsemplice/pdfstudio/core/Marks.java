package com.vaultsemplice.pdfstudio.core;

/** Page numbers, heading and watermark. */
public final class Marks {
    public boolean num, head, water, tile = true;
    public String numStyle = "plain", numPos = "bc", numColor = "#333333", headText = "", headPos = "tl", headColor = "#333333", waterText = "", waterColor = "#1f5eff";
    public double numSize = 10, headSize = 9, waterOp = 0.18;
    public int from = 1, start = 1;
    public Marks copy() { var m = new Marks(); m.num = num; m.head = head; m.water = water; m.tile = tile; m.numStyle = numStyle; m.numPos = numPos; m.numColor = numColor; m.headText = headText; m.headPos = headPos; m.headColor = headColor; m.waterText = waterText; m.waterColor = waterColor; m.numSize = numSize; m.headSize = headSize; m.waterOp = waterOp; m.from = from; m.start = start; return m; }
}
