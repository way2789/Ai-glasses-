package com.way2789.aiglass;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import com.way2789.aiglass.core.GeminiWebPolicy;

import org.json.JSONObject;

/**
 * v1.2 in-app Gemini bridge.
 *
 * Every Gemini action stays inside the app WebView (gemini.google.com):
 *  - no ACTION_SEND / external Gemini app launch anywhere in the default path;
 *  - non-HTTP(S) schemes (intent://, market://, bard://, ...) are blocked in shouldOverrideUrlLoading;
 *  - prompts are typed into the Gemini web composer and sent with JavaScript;
 *  - a captured photo is auto-attached through onShowFileChooser without opening the system picker.
 */
public final class GeminiBridge {

    public static final String GEMINI_WEB_URL = GeminiWebPolicy.GEMINI_WEB_URL;

    public static final String PROMPT_DESCRIBE = "이 앞에 뭐가 있어? 핵심 상황과 위험 요소를 간결하게 한국어로 설명해 줘.";
    public static final String PROMPT_TRANSLATE = "이 사진 속 글자를 자연스러운 한국어로 번역해 줘. 원문 핵심도 같이 보여 줘.";
    public static final String PROMPT_RECOGNIZE = "이 사진의 글자(OCR)와 주요 사물 이름을 목록으로 정확히 인식해 줘.";

    public static final int REQ_WEB_FILE_CHOOSER = 3001;

    private static final String MOBILE_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36";

    private static final long PENDING_PROMPT_DELAY_MS = 1200L;
    private static final long AUTO_ATTACH_EXPIRE_MS = 20000L;

    private static ValueCallback<Uri[]> pendingFilePathCallback;
    private static Uri pendingAutoAttachUri;
    private static String pendingInAppPrompt;
    private static Uri pendingInAppImageUri;
    private static String currentPageUrl;
    private static boolean geminiPageReady;
    private static boolean autoSendHandled;
    private static Activity hostActivity;

    private GeminiBridge() {
    }

    /**
     * Send a prompt (and optional photo) to Gemini running inside this app's WebView.
     * Never leaves the app: no external Gemini app, no external browser.
     */
    public static void sendToInAppGemini(Activity activity, WebView webView, Uri imageUri, String prompt) {
        String safePrompt = prompt == null ? "" : prompt;
        if (activity != null) {
            hostActivity = activity;
            copyPromptToClipboard(activity, safePrompt);
        }
        pendingInAppPrompt = safePrompt;
        pendingInAppImageUri = imageUri;
        pendingAutoAttachUri = imageUri; // consumed once by the next onShowFileChooser

        if (activity != null) {
            Toast.makeText(activity, "인앱 Gemini로 전달 중… (프롬프트 클립보드 복사됨)", Toast.LENGTH_SHORT).show();
        }
        if (webView == null) return;

        if (geminiPageReady && GeminiWebPolicy.isGeminiWebUrl(currentPageUrl)) {
            webView.post(() -> {
                if (pendingInAppPrompt != null && GeminiWebPolicy.isGeminiWebUrl(currentPageUrl)) {
                    dispatchPendingPrompt(webView, activity != null ? activity : hostActivity);
                }
            });
        } else {
            // Page still loading or on a login redirect: onPageFinished will dispatch the pending prompt.
            String current = webView.getUrl();
            if (current == null || current.isEmpty()) {
                webView.loadUrl(GEMINI_WEB_URL);
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    public static void setupGeminiWebView(Activity activity, WebView webView) {
        hostActivity = activity;
        geminiPageReady = false;
        currentPageUrl = null;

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
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request != null ? request.getUrl() : null;
                return handleUrlLoading(uri != null ? uri.toString() : null);
            }

            @Override
            @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrlLoading(url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                currentPageUrl = url;
                geminiPageReady = GeminiWebPolicy.isGeminiWebUrl(url);
                if (geminiPageReady && pendingInAppPrompt != null) {
                    // Gemini's web app renders its composer shortly after onPageFinished.
                    view.postDelayed(() -> {
                        if (pendingInAppPrompt != null && GeminiWebPolicy.isGeminiWebUrl(currentPageUrl)) {
                            dispatchPendingPrompt(view, hostActivity);
                        }
                    }, PENDING_PROMPT_DELAY_MS);
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view,
                                             ValueCallback<Uri[]> filePathCallback,
                                             FileChooserParams fileChooserParams) {
                if (pendingFilePathCallback != null) {
                    pendingFilePathCallback.onReceiveValue(null);
                    pendingFilePathCallback = null;
                }

                // One-shot auto attach: hand the captured photo straight to the Gemini upload input.
                Uri autoUri = pendingAutoAttachUri;
                if (autoUri != null) {
                    pendingAutoAttachUri = null;
                    filePathCallback.onReceiveValue(new Uri[]{autoUri});
                    scheduleAutoSend(view, 2500L, 4500L, 6500L, 9000L);
                    return true;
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

    /**
     * Keep navigation inside the WebView: http(s) pages load in place (return false), while every
     * non-HTTP(S) external-app scheme (intent://, market://, bard://, ...) is blocked (return true).
     */
    private static boolean handleUrlLoading(String url) {
        return !GeminiWebPolicy.isAllowedInWebView(url);
    }

    private static void dispatchPendingPrompt(WebView webView, Activity activity) {
        String prompt = pendingInAppPrompt;
        Uri imageUri = pendingInAppImageUri;
        pendingInAppPrompt = null;
        pendingInAppImageUri = null;
        if (prompt == null) return;

        boolean hasImage = imageUri != null;
        if (hasImage) {
            pendingAutoAttachUri = imageUri;
            // If the upload click never triggers onShowFileChooser, drop the stale auto-attach photo.
            webView.postDelayed(() -> {
                if (pendingAutoAttachUri == imageUri) {
                    pendingAutoAttachUri = null;
                }
            }, AUTO_ATTACH_EXPIRE_MS);
        }

        webView.evaluateJavascript(buildPromptScript(prompt, hasImage), value -> {
            if (value != null && value.contains("no-input") && activity != null) {
                Toast.makeText(activity,
                        "Gemini 입력창을 찾지 못했어요. 프롬프트를 클립보드에 복사했으니 붙여넣어 주세요.",
                        Toast.LENGTH_LONG).show();
            }
        });

        if (!hasImage) {
            scheduleAutoSend(webView, 900L, 2000L, 3500L);
        }
    }

    private static void scheduleAutoSend(WebView view, long... delays) {
        if (view == null) return;
        autoSendHandled = false;
        for (long delay : delays) {
            view.postDelayed(() -> {
                if (autoSendHandled) return;
                view.evaluateJavascript(buildSendScript(), value -> {
                    if (value != null && value.contains("sent")) {
                        autoSendHandled = true;
                    }
                });
            }, delay);
        }
    }

    /** JavaScript: type the prompt into Gemini's composer and (for photos) click upload; text-only sends. */
    private static String buildPromptScript(String prompt, boolean hasImage) {
        String quoted = JSONObject.quote(prompt == null ? "" : prompt);
        return "(function(){"
                + "var prompt=" + quoted + ";"
                + "var hasImage=" + (hasImage ? "true" : "false") + ";"
                + "function visible(el){if(!el)return false;var r=el.getBoundingClientRect();return r.width>0&&r.height>0;}"
                + "function findInput(){"
                + "var sels=['rich-textarea .ql-editor','div[contenteditable=\"true\"]','textarea'];"
                + "for(var i=0;i<sels.length;i++){var els=document.querySelectorAll(sels[i]);"
                + "for(var j=0;j<els.length;j++){if(visible(els[j]))return els[j];}}"
                + "var all=document.querySelectorAll('div[contenteditable=\"true\"], textarea');"
                + "return all.length?all[all.length-1]:null;}"
                + "function typePrompt(el,text){"
                + "el.focus();"
                + "if(el.tagName==='TEXTAREA'||el.tagName==='INPUT'){"
                + "var proto=el.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;"
                + "var desc=Object.getOwnPropertyDescriptor(proto,'value');"
                + "if(desc&&desc.set)desc.set.call(el,text);else el.value=text;"
                + "el.dispatchEvent(new Event('input',{bubbles:true}));"
                + "el.dispatchEvent(new Event('change',{bubbles:true}));return;}"
                + "var ok=false;try{ok=document.execCommand('insertText',false,text);}catch(e){ok=false;}"
                + "var probe=text.slice(0,Math.min(8,text.length));"
                + "if(!ok||(el.textContent||'').indexOf(probe)<0){"
                + "el.textContent=text;"
                + "try{el.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:text}));}"
                + "catch(e){el.dispatchEvent(new Event('input',{bubbles:true}));}}"
                + "el.dispatchEvent(new KeyboardEvent('keyup',{bubbles:true}));}"
                + "function clickSend(){"
                + "var sels=['button[aria-label*=\"보내기\"]','button[aria-label*=\"Send\"]','button.send-button','button[aria-label*=\"전송\"]'];"
                + "for(var i=0;i<sels.length;i++){var ns=document.querySelectorAll(sels[i]);"
                + "for(var j=0;j<ns.length;j++){var b=ns[j];"
                + "if(visible(b)&&!b.disabled&&b.getAttribute('aria-disabled')!=='true'){b.click();return true;}}}"
                + "return false;}"
                + "function clickUpload(){"
                + "var ins=document.querySelectorAll('input[type=\"file\"]');"
                + "for(var i=0;i<ins.length;i++){var acc=(ins[i].getAttribute('accept')||'').toLowerCase();"
                + "var lbl=(ins[i].getAttribute('aria-label')||'').toLowerCase();"
                + "if(acc.indexOf('image')>=0||lbl.indexOf('upload')>=0||lbl.indexOf('업로드')>=0||lbl.indexOf('이미지')>=0){ins[i].click();return 'input';}}"
                + "if(ins.length){ins[0].click();return 'input';}"
                + "var sels=['button[aria-label*=\"업로드\"]','button[aria-label*=\"upload\"]','button[aria-label*=\"Upload\"]','button[aria-label*=\"추가\"]','button[aria-label*=\"Add\"]','button[aria-label*=\"이미지\"]','button[aria-label*=\"Image\"]'];"
                + "for(var k=0;k<sels.length;k++){var b=document.querySelector(sels[k]);"
                + "if(b&&visible(b)){b.click();"
                + "setTimeout(function(){var items=document.querySelectorAll('[role=\"menuitem\"], button, li');"
                + "for(var m=0;m<items.length;m++){var t=((items[m].textContent||'')+' '+(items[m].getAttribute('aria-label')||'')).toLowerCase();"
                + "if(t.indexOf('업로드')>=0||t.indexOf('upload')>=0){items[m].click();return;}}},600);"
                + "return 'button';}}"
                + "return 'none';}"
                + "var el=findInput();"
                + "if(!el){return 'no-input';}"
                + "typePrompt(el,prompt);"
                + "if(hasImage){setTimeout(clickUpload,250);return 'image';}"
                + "setTimeout(clickSend,450);"
                + "return 'text';"
                + "})()";
    }

    /** JavaScript: click Gemini's send button if the composer has text and the button is enabled. */
    private static String buildSendScript() {
        return "(function(){"
                + "var ed=document.querySelector('rich-textarea .ql-editor')||document.querySelector('div[contenteditable=\"true\"]')||document.querySelector('textarea');"
                + "if(!ed)return 'no-input';"
                + "var txt=(ed.tagName==='TEXTAREA'?ed.value:ed.textContent)||'';"
                + "if(!txt.trim())return 'empty';"
                + "var sels=['button[aria-label*=\"보내기\"]','button[aria-label*=\"Send\"]','button.send-button','button[aria-label*=\"전송\"]'];"
                + "for(var i=0;i<sels.length;i++){var ns=document.querySelectorAll(sels[i]);"
                + "for(var j=0;j<ns.length;j++){var b=ns[j];var r=b.getBoundingClientRect();"
                + "if(r.width>0&&r.height>0&&!b.disabled&&b.getAttribute('aria-disabled')!=='true'){b.click();return 'sent';}}}"
                + "return 'not-ready';})()";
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

    /** Clear static state when the activity goes away. */
    public static void release() {
        if (pendingFilePathCallback != null) {
            try {
                pendingFilePathCallback.onReceiveValue(null);
            } catch (Exception ignored) {
            }
            pendingFilePathCallback = null;
        }
        pendingAutoAttachUri = null;
        pendingInAppPrompt = null;
        pendingInAppImageUri = null;
        currentPageUrl = null;
        geminiPageReady = false;
        hostActivity = null;
    }

    private static void copyPromptToClipboard(Context context, String prompt) {
        ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("Gemini Prompt", prompt));
        }
    }
}
