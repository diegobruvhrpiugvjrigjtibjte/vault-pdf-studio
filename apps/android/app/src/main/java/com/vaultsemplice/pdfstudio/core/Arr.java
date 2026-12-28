package com.vaultsemplice.pdfstudio.core;

import java.util.ArrayList;
import java.util.Collection;

/** A list of values of a PDF. Two lists are the same only when they are the same object. */
public final class Arr extends ArrayList<Object> {
    public Arr() { }
    public Arr(Collection<?> x) { super(x); }
    public static Arr of(Object... l) { var a = new Arr(); for (var v : l) a.add(v instanceof Integer i ? Long.valueOf(i) : v); return a; }
    public static Arr nums(double... n) { var a = new Arr(); for (double v : n) a.add(v); return a; }
    @Override public boolean equals(Object o) { return this == o; }
    @Override public int hashCode() { return System.identityHashCode(this); }
}
