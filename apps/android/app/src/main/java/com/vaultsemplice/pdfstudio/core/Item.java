package com.vaultsemplice.pdfstudio.core;

import java.util.ArrayList;
import java.util.List;

/** Something added to a page. x, y: its centre, from the top left corner of the page before it is turned. */
public final class Item implements Cloneable {
    public String id = Core.uid(), t = "text", text = "", color = "#000000", font = "sans", align = "left", img = "", url = "";
    public double x, y, w, h, a, size = 12, op = 1, line = 2;
    public boolean bold;
    public List<double[]> pts;
    public Item() { }
    public Item(String t) { this.t = t; }
    public Item copy(boolean fresh) { try { var n = (Item) clone(); if (pts != null) n.pts = new ArrayList<>(pts); if (fresh) n.id = Core.uid(); return n; } catch (CloneNotSupportedException e) { throw new AssertionError(e); } }
    public Item at(double x, double y, double w, double h) { this.x = x; this.y = y; this.w = w; this.h = h; return this; }
}
