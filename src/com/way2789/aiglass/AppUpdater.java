package com.way2789.aiglass;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * In-app update checker/downloader for AI Glass Companion (v1.2+).
 *
 * - Checks dist/version.json on the GitHub main branch in a background thread.
 * - Downloads the new APK into cacheDir/update/AIGlassCompanion.apk (follows 301/302/303/307/308).
 * - Serves it through ApkFileProvider and launches the system package installer, requesting
 *   "install unknown apps" permission first when needed.
 *
 * All callbacks are delivered on the main thread.
 */
public final class AppUpdater {

    public static final String VERSION_CHECK_URL =
            "https://raw.githubusercontent.com/way2789/Ai-glasses-/main/dist/version.json";
    public static final String APK_DOWNLOAD_URL =
            "https://github.com/way2789/Ai-glasses-/raw/main/dist/AIGlassCompanion.apk";

    private static final int MAX_REDIRECTS = 5;
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final int MAX_JSON_BYTES = 64 * 1024;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static final class VersionInfo {
        public final int versionCode;
        public final String versionName;
        public final String apkUrl;
        public final String notes;

        VersionInfo(int versionCode, String versionName, String apkUrl, String notes) {
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.apkUrl = apkUrl;
            this.notes = notes;
        }
    }

    public interface CheckCallback {
        void onResult(VersionInfo latest, int currentVersionCode, String currentVersionName, String error);
    }

    public interface DownloadCallback {
        void onProgress(int percent);
        void onDone(File apkFile);
        void onError(String message);
    }

    private AppUpdater() {
    }

    public static int currentVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return (int) info.getLongVersionCode();
            }
            return info.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    public static String currentVersionName(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return info.versionName == null ? "" : info.versionName;
        } catch (Exception e) {
            return "";
        }
    }

    /** Fetch version.json off the main thread and compare with the installed versionCode. */
    public static void checkLatestAsync(Context context, CheckCallback callback) {
        final int currentCode = currentVersionCode(context);
        final String currentName = currentVersionName(context);
        final Context appContext = context.getApplicationContext();
        new Thread(() -> {
            try {
                VersionInfo latest = fetchLatest();
                MAIN.post(() -> callback.onResult(latest, currentCode, currentName, null));
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.toString();
                MAIN.post(() -> callback.onResult(null, currentCode, currentName, msg));
            }
        }, "aiglass-update-check").start();
    }

    static VersionInfo fetchLatest() throws Exception {
        String json = httpGetString(VERSION_CHECK_URL);
        JSONObject obj = new JSONObject(json);
        int code = obj.getInt("versionCode");
        String name = obj.optString("versionName", "");
        String url = obj.optString("apkUrl", APK_DOWNLOAD_URL);
        if (url == null || url.trim().isEmpty()) url = APK_DOWNLOAD_URL;
        String notes = obj.optString("notes", "");
        return new VersionInfo(code, name, url.trim(), notes);
    }

    /** Download the APK off the main thread into cacheDir/update/AIGlassCompanion.apk. */
    public static void downloadApkAsync(Context context, String apkUrl, DownloadCallback callback) {
        final Context appContext = context.getApplicationContext();
        new Thread(() -> {
            HttpURLConnection conn = null;
            File tmp = null;
            try {
                File out = ApkFileProvider.apkFile(appContext);
                File dir = out.getParentFile();
                if (dir != null && !dir.exists() && !dir.mkdirs()) {
                    throw new IOException("업데이트 폴더를 만들 수 없습니다.");
                }
                tmp = new File(dir, out.getName() + ".part");

                String currentUrl = (apkUrl == null || apkUrl.trim().isEmpty()) ? APK_DOWNLOAD_URL : apkUrl.trim();
                for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
                    conn = (HttpURLConnection) new URL(currentUrl).openConnection();
                    conn.setInstanceFollowRedirects(true);
                    conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                    conn.setReadTimeout(READ_TIMEOUT_MS);
                    conn.setRequestProperty("User-Agent", "AIGlassCompanion-Updater");
                    conn.setRequestProperty("Accept", "application/octet-stream, */*");

                    int code = conn.getResponseCode();
                    if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                        String location = conn.getHeaderField("Location");
                        conn.disconnect();
                        conn = null;
                        if (location == null || location.trim().isEmpty()) {
                            throw new IOException("리다이렉트 주소가 없습니다.");
                        }
                        currentUrl = new URL(new URL(currentUrl), location.trim()).toString();
                        continue;
                    }
                    if (code != HttpURLConnection.HTTP_OK) {
                        throw new IOException("다운로드 실패 (HTTP " + code + ")");
                    }

                    int total = conn.getContentLength();
                    long downloaded = 0;
                    int lastPercent = -2;
                    long lastReport = 0;
                    byte[] buffer = new byte[16 * 1024];
                    try (InputStream in = conn.getInputStream();
                         FileOutputStream fos = new FileOutputStream(tmp)) {
                        int read;
                        while ((read = in.read(buffer)) > 0) {
                            fos.write(buffer, 0, read);
                            downloaded += read;
                            long now = System.currentTimeMillis();
                            if (now - lastReport >= 150) {
                                lastReport = now;
                                int percent = total > 0 ? (int) Math.min(100, downloaded * 100 / total) : -1;
                                if (percent != lastPercent) {
                                    lastPercent = percent;
                                    final int report = percent;
                                    MAIN.post(() -> callback.onProgress(report));
                                }
                            }
                        }
                    }
                    if (downloaded <= 0) {
                        throw new IOException("다운로드된 파일이 비어 있습니다.");
                    }
                    if (out.exists() && !out.delete()) {
                        throw new IOException("이전 업데이트 파일을 지울 수 없습니다.");
                    }
                    if (!tmp.renameTo(out)) {
                        throw new IOException("APK 저장에 실패했습니다.");
                    }
                    tmp = null;
                    File result = out;
                    MAIN.post(() -> callback.onDone(result));
                    return;
                }
                throw new IOException("리다이렉트가 너무 많습니다.");
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.toString();
                MAIN.post(() -> callback.onError(msg));
            } finally {
                if (conn != null) conn.disconnect();
                if (tmp != null && tmp.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                }
            }
        }, "aiglass-update-download").start();
    }

    private static String httpGetString(String url) throws IOException {
        HttpURLConnection conn = null;
        String currentUrl = url;
        try {
            for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
                conn = (HttpURLConnection) new URL(currentUrl).openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                conn.setReadTimeout(READ_TIMEOUT_MS);
                conn.setRequestProperty("User-Agent", "AIGlassCompanion-Updater");
                conn.setRequestProperty("Cache-Control", "no-cache");
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String location = conn.getHeaderField("Location");
                    conn.disconnect();
                    conn = null;
                    if (location == null || location.trim().isEmpty()) {
                        throw new IOException("리다이렉트 주소가 없습니다.");
                    }
                    currentUrl = new URL(new URL(currentUrl), location.trim()).toString();
                    continue;
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new IOException("버전 확인 실패 (HTTP " + code + ")");
                }
                try (InputStream in = conn.getInputStream()) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        bos.write(buf, 0, n);
                        if (bos.size() > MAX_JSON_BYTES) {
                            throw new IOException("version.json이 너무 큽니다.");
                        }
                    }
                    return bos.toString("UTF-8");
                }
            }
            throw new IOException("리다이렉트가 너무 많습니다.");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static boolean canRequestPackageInstalls(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return context.getPackageManager().canRequestPackageInstalls();
        }
        return true;
    }

    public static void openUnknownAppSourcesSettings(Activity activity) {
        Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + activity.getPackageName()));
        try {
            activity.startActivity(intent);
        } catch (Exception e) {
            // Fallback: app details settings screen
            try {
                activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + activity.getPackageName())));
            } catch (Exception ignored) {
            }
        }
    }

    /** Launch the system package installer for the downloaded APK via ApkFileProvider. */
    public static void installApk(Activity activity, File apkFile) {
        // content:// URI served by ApkFileProvider so the installer can read it with a grant.
        Uri uri = ApkFileProvider.apkUri();
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, ApkFileProvider.APK_MIME);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        activity.startActivity(intent);
    }
}
