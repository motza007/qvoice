package com.pmdeveloper.qvoice;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.Locale;

/**
 * Zero-dependency ContentProvider for sharing Meeting Minutes PNGs and Markdown exports.
 */
public class VoiceShareProvider extends ContentProvider {
    public static final String AUTHORITY = "com.pmdeveloper.qvoice.share";
    public static final String SHARED_SUBDIR = "shared";

    public static File getSharedDir(Context ctx) {
        File dir = new File(ctx.getCacheDir(), SHARED_SUBDIR);
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static Uri getUriForFile(File file) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(file.getName()).build();
    }

    @Override public boolean onCreate() { return true; }

    private File resolveFile(Uri uri) throws FileNotFoundException {
        Context ctx = getContext();
        if (ctx == null || uri == null) throw new FileNotFoundException("Invalid URI");
        String last = uri.getLastPathSegment();
        if (last == null || last.isEmpty() || last.contains("..") || last.contains("/") || last.contains("\\")) {
            throw new FileNotFoundException("Invalid file name");
        }
        File sharedDir = getSharedDir(ctx);
        File target = new File(sharedDir, new File(last).getName());
        try {
            if (!target.getCanonicalPath().startsWith(sharedDir.getCanonicalPath() + File.separator)) {
                throw new FileNotFoundException("Access denied");
            }
        } catch (IOException e) {
            throw new FileNotFoundException("Path check failed");
        }
        return target;
    }

    @Override
    public String getType(Uri uri) {
        String name = uri != null ? uri.getLastPathSegment() : "";
        String lower = name != null ? name.toLowerCase(Locale.US) : "";
        if (lower.endsWith(".docx")) return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
        if (lower.endsWith(".md")) return "text/markdown";
        if (lower.endsWith(".txt")) return "text/plain";
        if (lower.endsWith(".png")) return "image/png";
        return "application/octet-stream";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(resolveFile(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String s, String[] sa, String so) {
        String[] cols = projection != null ? projection : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor mc = new MatrixCursor(cols, 1);
        try {
            File f = resolveFile(uri);
            Object[] row = new Object[cols.length];
            for (int i = 0; i < cols.length; i++) {
                if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = f.getName();
                else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = f.length();
            }
            mc.addRow(row);
        } catch (FileNotFoundException ignored) {}
        return mc;
    }

    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] sa) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] sa) { return 0; }
}
