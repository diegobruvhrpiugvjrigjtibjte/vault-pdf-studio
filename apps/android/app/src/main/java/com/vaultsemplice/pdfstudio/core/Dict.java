package com.vaultsemplice.pdfstudio.core;

import java.util.LinkedHashMap;

/** A dictionary of a PDF. Two dictionaries are the same only when they are the same object. */
public final class Dict extends LinkedHashMap<String, Object> {
    public Dict() { }
    public Dict(Dict d) { super(d); }
    public Object raw(String k) { return get(k); }
    public boolean has(String k) { return containsKey(k); }
    /** Puts a value and gives the dictionary back, to write several in a row. */
    public Dict with(String k, Object v) { put(k, v instanceof Integer i ? Long.valueOf(i) : v); return this; }
    @Override public boolean equals(Object o) { return this == o; }
    @Override public int hashCode() { return System.identityHashCode(this); }
}
