package com.vaultsemplice.kit;

import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Files given by the person or by other apps: always through the system, never through a path. */
public final class Files {
    private Files() { }
    public static final class TooLarge extends IOException { }
    public static String name(Context c, Uri u) {
        String n = null; try (var q = c.getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) { if (q != null && q.moveToFirst()) n = q.getString(0); } catch (RuntimeException e) { /* the other app does not say it */ }
        if (n == null || n.isEmpty()) n = u.getLastPathSegment(); if (n == null) n = "file"; n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\\u202a-\\u202e\\u2066-\\u2069]", ""); if (n.isEmpty()) n = "file"; if (n.indexOf('.') < 0) { String type = null; try { type = c.getContentResolver().getType(u); } catch (RuntimeException e) { /* no type */ } var ext = type == null ? null : android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type); if (ext != null) n += "." + ext; } return n;
    }
    public static byte[] read(Context c, Uri u, long max) throws IOException {
        try (var s = c.getContentResolver().openInputStream(u)) { if (s == null) throw new FileNotFoundException(); var o = new ByteArrayOutputStream(Math.max(1 << 16, s.available())); var b = new byte[1 << 16]; int n; long all = 0; while ((n = s.read(b)) > 0) { all += n; if (all > max) throw new TooLarge(); o.write(b, 0, n); } return o.toByteArray(); } catch (SecurityException e) { throw new IOException(e); }
    }
    /** Writes the whole file; if it cannot, it does not leave half of it. */
    public static void write(Context c, Uri u, byte[] data) throws IOException {
        try (var o = c.getContentResolver().openOutputStream(u, "wt")) { if (o == null) throw new FileNotFoundException(); o.write(data); } catch (IOException | RuntimeException e) { try { DocumentsContract.deleteDocument(c.getContentResolver(), u); } catch (Exception x) { /* it stays empty */ } throw e instanceof IOException i ? i : new IOException(e); }
    }
    /** A new file in a folder chosen by the person: the system changes the name if there is already one like it. */
    public static Uri add(Context c, Uri tree, String name, String type, byte[] data) throws IOException {
        try { var dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)); var u = DocumentsContract.createDocument(c.getContentResolver(), dir, type, name); if (u == null) throw new FileNotFoundException(); write(c, u, data); return u; } catch (RuntimeException e) { throw new IOException(e); }
    }
    /** What another app sent to this one: only files offered by that app, never a path. */
    @SuppressWarnings("deprecation") public static List<Uri> sent(Context c, Intent i) {
        Set<Uri> l = new LinkedHashSet<>(); var act = i == null ? null : i.getAction(); if (act == null || (i.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return new ArrayList<>();
        try { if (act.equals(Intent.ACTION_VIEW)) l.add(i.getData()); else if (act.equals(Intent.ACTION_SEND)) { l.add(i.getParcelableExtra(Intent.EXTRA_STREAM)); clip(i.getClipData(), l); } else if (act.equals(Intent.ACTION_SEND_MULTIPLE)) { ArrayList<Uri> m = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM); if (m != null) l.addAll(m); clip(i.getClipData(), l); } } catch (RuntimeException e) { return new ArrayList<>(); }
        return own(c, l);
    }
    public static void clip(ClipData d, Set<Uri> l) { if (d != null) for (int n = 0; n < d.getItemCount(); n++) l.add(d.getItemAt(n).getUri()); }
    public static List<Uri> own(Context c, Set<Uri> l) { var o = new ArrayList<Uri>(); for (var u : l) if (u != null && ContentResolver.SCHEME_CONTENT.equals(u.getScheme()) && u.getAuthority() != null && !u.getAuthority().startsWith(c.getPackageName()) && o.size() < 500) o.add(u); return o; }
}
