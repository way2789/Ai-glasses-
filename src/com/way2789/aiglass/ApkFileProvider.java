package com.way2789.aiglass;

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

/**
 * Minimal pure-SDK ContentProvider.
 *
 * v1.2: serves the downloaded update APK to the system package installer (replaces androidx
 *       FileProvider, since this project builds without AndroidX).
 * v1.3: also serves glass photos received over BLE (cacheDir/glass_photos/*.jpg) as
 *       content://com.way2789.aiglass.apkprovider/glass_photo/<name> so the resident Gemini
 *       WebView can attach them without opening the system picker.
 */
public class ApkFileProvider extends ContentProvider {

    public static final String AUTHORITY = "com.way2789.aiglass.apkprovider";
    public static final String UPDATE_DIR = "update";
    public static final String APK_NAME = "AIGlassCompanion.apk";
    public static final String APK_MIME = "application/vnd.android.package-archive";

    public static final String GLASS_PHOTO_DIR = "glass_photos";
    public static final String GLASS_PHOTO_PATH = "glass_photo";
    public static final String JPEG_MIME = "image/jpeg";

    // v1.5: memory export text served to the share sheet (cacheDir/exports/memories.txt)
    public static final String EXPORT_DIR = "exports";
    public static final String EXPORT_PATH = "export";
    public static final String EXPORT_NAME = "memories.txt";
    public static final String TEXT_MIME = "text/plain";

    public static File apkFile(Context context) {
        File dir = new File(context.getCacheDir(), UPDATE_DIR);
        return new File(dir, APK_NAME);
    }

    public static Uri apkUri() {
        return Uri.parse("content://" + AUTHORITY + "/" + APK_NAME);
    }

    public static File glassPhotoDir(Context context) {
        return new File(context.getCacheDir(), GLASS_PHOTO_DIR);
    }

    public static Uri glassPhotoUri(File file) {
        return Uri.parse("content://" + AUTHORITY + "/" + GLASS_PHOTO_PATH + "/" + file.getName());
    }

    public static File exportDir(Context context) {
        return new File(context.getCacheDir(), EXPORT_DIR);
    }

    public static File exportFile(Context context) {
        return new File(exportDir(context), EXPORT_NAME);
    }

    public static Uri exportUri() {
        return Uri.parse("content://" + AUTHORITY + "/" + EXPORT_PATH + "/" + EXPORT_NAME);
    }

    /** Resolve a glass photo content URI back to its cache file, or null for other URI shapes. */
    private static File glassPhotoFor(Context context, Uri uri) {
        if (context == null || uri == null) return null;
        String path = uri.getPath();
        if (path == null) return null;
        String prefix = "/" + GLASS_PHOTO_PATH + "/";
        if (!path.startsWith(prefix)) return null;
        String name = path.substring(prefix.length());
        if (name.isEmpty() || name.contains("/") || name.contains("\\") || name.contains("..")) {
            return null;
        }
        return new File(glassPhotoDir(context), name);
    }

    /** Resolve a memory export content URI back to its cache file, or null for other URI shapes. */
    private static File exportFor(Context context, Uri uri) {
        if (context == null || uri == null) return null;
        String path = uri.getPath();
        if (path == null) return null;
        String prefix = "/" + EXPORT_PATH + "/";
        if (!path.startsWith(prefix)) return null;
        String name = path.substring(prefix.length());
        if (name.isEmpty() || name.contains("/") || name.contains("\\") || name.contains("..")) {
            return null;
        }
        return new File(exportDir(context), name);
    }

    /** Glass photo or memory export file addressed by the URI, or null for the update APK path. */
    private static File servedFile(Context context, Uri uri) {
        if (context == null || uri == null) return null;
        String path = uri.getPath();
        if (path == null) return null;
        if (path.startsWith("/" + GLASS_PHOTO_PATH + "/")) return glassPhotoFor(context, uri);
        if (path.startsWith("/" + EXPORT_PATH + "/")) return exportFor(context, uri);
        return null;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        Context context = getContext();
        if (glassPhotoFor(context, uri) != null) {
            return JPEG_MIME;
        }
        if (exportFor(context, uri) != null) {
            return TEXT_MIME;
        }
        return APK_MIME;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Context context = getContext();
        if (context == null) {
            throw new FileNotFoundException("ApkFileProvider: no context");
        }
        File file;
        if (uri != null && uri.getPath() != null
                && (uri.getPath().startsWith("/" + GLASS_PHOTO_PATH + "/")
                || uri.getPath().startsWith("/" + EXPORT_PATH + "/"))) {
            file = servedFile(context, uri);
            if (file == null) {
                throw new FileNotFoundException("ApkFileProvider: invalid uri " + uri);
            }
        } else {
            file = apkFile(context);
        }
        if (!file.exists()) {
            throw new FileNotFoundException(file.getAbsolutePath());
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File served = servedFile(getContext(), uri);
        if (served == null || !served.exists()) {
            return null;
        }
        String[] cols = projection != null
                ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = served.getName();
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = served.length();
            } else {
                row[i] = null;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
