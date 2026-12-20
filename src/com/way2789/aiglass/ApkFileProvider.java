package com.way2789.aiglass;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Minimal pure-SDK ContentProvider that serves the downloaded update APK to the system package
 * installer (replaces androidx FileProvider, since this project builds without AndroidX).
 */
public class ApkFileProvider extends ContentProvider {

    public static final String AUTHORITY = "com.way2789.aiglass.apkprovider";
    public static final String UPDATE_DIR = "update";
    public static final String APK_NAME = "AIGlassCompanion.apk";
    public static final String APK_MIME = "application/vnd.android.package-archive";

    public static File apkFile(Context context) {
        File dir = new File(context.getCacheDir(), UPDATE_DIR);
        return new File(dir, APK_NAME);
    }

    public static Uri apkUri() {
        return Uri.parse("content://" + AUTHORITY + "/" + APK_NAME);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return APK_MIME;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Context context = getContext();
        if (context == null) {
            throw new FileNotFoundException("ApkFileProvider: no context");
        }
        File file = apkFile(context);
        if (!file.exists()) {
            throw new FileNotFoundException(file.getAbsolutePath());
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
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
