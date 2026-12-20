package com.way2789.aiglass;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

public final class GeminiBridge {

    public static final String GEMINI_APP_PACKAGE = "com.google.android.apps.bard";
    public static final String GEMINI_WEB_URL = "https://gemini.google.com/app";

    public static final String PROMPT_DESCRIBE = "이 앞에 뭐가 있어? 핵심 상황과 위험 요소를 간결하게 한국어로 설명해 줘.";
    public static final String PROMPT_TRANSLATE = "이 사진 속 글자를 자연스러운 한국어로 번역해 줘. 원문 핵심도 같이 보여 줘.";
    public static final String PROMPT_RECOGNIZE = "이 사진의 글자(OCR)와 주요 사물 이름을 목록으로 정확히 인식해 줘.";

    public static final int REQ_WEB_FILE_CHOOSER = 3001;

    private static final String MOBILE_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36";

    private static ValueCallback<Uri[]> pendingFilePathCallback;

    private GeminiBridge() {
    }

    public static boolean sendToGeminiApp(Context context, Uri imageUri, String prompt) {
        copyPromptToClipboard(context, prompt);

        Intent intent = new Intent(Intent.ACTION_SEND);
        if (imageUri != null) {
            intent.setType("image/*");
            intent.putExtra(Intent.EXTRA_STREAM, imageUri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } else {
            intent.setType("text/plain");
        }
        intent.putExtra(Intent.EXTRA_TEXT, prompt);

        boolean hasGemini = isPackageInstalled(context, GEMINI_APP_PACKAGE);
        try {
            if (hasGemini) {
                intent.setPackage(GEMINI_APP_PACKAGE);
                if (!(context instanceof Activity)) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                }
                context.startActivity(intent);
            } else {
                Intent chooser = Intent.createChooser(intent, "Gemini로 보내기");
                if (!(context instanceof Activity)) {
                    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                }
                context.startActivity(chooser);
            }
            Toast.makeText(context, "프롬프트를 클립보드에도 복사했습니다.", Toast.LENGTH_SHORT).show();
            return true;
        } catch (Exception e) {
            Toast.makeText(context, "Gemini 공유 실패: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    public static void setupGeminiWebView(Activity activity, WebView webView) {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        settings.setUserAgentString(MOBILE_CHROME_UA);

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view,
                                             ValueCallback<Uri[]> filePathCallback,
                                             FileChooserParams fileChooserParams) {
                if (pendingFilePathCallback != null) {
                    pendingFilePathCallback.onReceiveValue(null);
                }
                pendingFilePathCallback = filePathCallback;

                Intent chooserIntent;
                try {
                    chooserIntent = fileChooserParams.createIntent();
                } catch (Exception e) {
                    chooserIntent = new Intent(Intent.ACTION_GET_CONTENT);
                    chooserIntent.addCategory(Intent.CATEGORY_OPENABLE);
                    chooserIntent.setType("image/*");
                }

                try {
                    activity.startActivityForResult(chooserIntent, REQ_WEB_FILE_CHOOSER);
                    return true;
                } catch (Exception e) {
                    pendingFilePathCallback = null;
                    Toast.makeText(activity, "파일 선택창을 열 수 없습니다.", Toast.LENGTH_SHORT).show();
                    return false;
                }
            }
        });

        webView.loadUrl(GEMINI_WEB_URL);
    }

    public static void handleFileChooserResult(int resultCode, Intent data) {
        if (pendingFilePathCallback == null) return;
        Uri[] results = null;
        if (resultCode == Activity.RESULT_OK && data != null) {
            if (data.getClipData() != null && data.getClipData().getItemCount() > 0) {
                int count = data.getClipData().getItemCount();
                results = new Uri[count];
                for (int i = 0; i < count; i++) {
                    results[i] = data.getClipData().getItemAt(i).getUri();
                }
            } else if (data.getData() != null) {
                results = new Uri[]{data.getData()};
            }
        }
        pendingFilePathCallback.onReceiveValue(results);
        pendingFilePathCallback = null;
    }

    private static boolean isPackageInstalled(Context context, String packageName) {
        try {
            context.getPackageManager().getPackageInfo(packageName, PackageManager.GET_ACTIVITIES);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static void copyPromptToClipboard(Context context, String prompt) {
        ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("Gemini Prompt", prompt));
        }
    }
}
