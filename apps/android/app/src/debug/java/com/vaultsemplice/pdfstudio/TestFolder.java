package com.vaultsemplice.pdfstudio;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** Files of the tests: content://test.pdfstudio.folder/tree/x/document/x is a folder, …/document/x%2Fname a file. Only in the debug build. */
public final class TestFolder extends ContentProvider {
    @Override public boolean onCreate() { return true; }
    private File base() { return new File(getContext().getFilesDir(), "t"); }
    private File file(Uri u) throws FileNotFoundException { var id = u.getLastPathSegment(); if (id == null || id.contains("..")) throw new FileNotFoundException(); return new File(base(), id); }
    private static void wipe(File f) { var l = f.listFiles(); if (l != null) for (var x : l) wipe(x); f.delete(); }
    @Override public Bundle call(String method, String arg, Bundle in) {
        var out = new Bundle(); if (method.equals("wipe")) { wipe(base()); return out; } if (method.equals("list")) { var l = new File(base(), arg).list(); out.putStringArray("l", l == null ? new String[0] : l); return out; }
        try { Uri u = in.getParcelable("uri"); if (method.equals("android:createDocument")) { var dir = file(u); dir.mkdirs(); var n = in.getString("_display_name"); int dot = n.lastIndexOf('.'); var f = new File(dir, n); for (int i = 1; !f.createNewFile(); i++) f = new File(dir, n.substring(0, dot) + " (" + i + ")" + n.substring(dot)); out.putParcelable("uri", DocumentsContract.buildDocumentUriUsingTree(u, DocumentsContract.getDocumentId(u) + "/" + f.getName())); return out; } if (method.equals("android:deleteDocument")) { file(u).delete(); return out; } } catch (IOException e) { throw new IllegalStateException(e); } return null;
    }
    @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException { var f = file(u); if (mode.contains("w")) f.getParentFile().mkdirs(); return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode)); }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { var c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME}); try { c.addRow(new Object[]{file(u).getName()}); } catch (FileNotFoundException e) { /* empty */ } return c; }
    @Override public String getType(Uri u) { return null; } @Override public Uri insert(Uri u, ContentValues v) { return null; } @Override public int delete(Uri u, String s, String[] a) { return 0; } @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
