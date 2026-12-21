package com.way2789.aiglass;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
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
 * v1.3 resident in-app Gemini bridge.
 *
 * Every Gemini action stays inside the app WebView (gemini.google.com):
 *  - the WebView is always alive/resident (never GONE) and loads at app start;
 *  - cookies/DOM storage are persisted (CookieManager.flush) so login survives restarts;
 *  - no ACTION_SEND / external Gemini app launch anywhere in the default path;
 *  - non-HTTP(S) schemes (intent://, market://, bard://, ...) are blocked in shouldOverrideUrlLoading;
 *  - prompts are typed into the Gemini web composer and sent with JavaScript;
 *  - a captured photo is auto-attached through onShowFileChooser without opening the system picker;
 *  - new Gemini responses are detected with a MutationObserver and pushed to Android through
 *    @JavascriptInterface("AndroidGeminiBridge") so they can be read aloud with TTS.
 */
public final class GeminiBridge {

    public static final String GEMINI_WEB_URL = GeminiWebPolicy.GEMINI_WEB_URL;

    public static final String PROMPT_DESCRIBE = "이 앞에 뭐가 있어? 핵심 상황과 위험 요소를 간결하게 한국어로 설명해 줘.";
    public static final String PROMPT_TRANSLATE = "이 사진 속 글자를 자연스러운 한국어로 번역해 줘. 원문 핵심도 같이 보여 줘.";
    public static final String PROMPT_RECOGNIZE = "이 사진의 글자(OCR)와 주요 사물 이름을 목록으로 정확히 인식해 줘.";

    public static final int REQ_WEB_FILE_CHOOSER = 3001;

    /** Called on the UI thread whenever a new stable Gemini response is extracted from the WebView. */
    public interface ResponseListener {
        void onGeminiResponse(String text);
    }

    /**
     * v1.7: called on the UI thread after every page finish with whether the top badge should offer
     * the "로그인 필요 → 바로 로그인" shortcut (no Google session cookie or Gemini landing page).
     */
    public interface LoginStateListener {
        void onLoginStateChanged(boolean needsLogin, boolean loggedIn, boolean landingPage, String url);
    }

    private static final long PENDING_PROMPT_DELAY_MS = 1200L;
    private static final long AUTO_ATTACH_EXPIRE_MS = 20000L;
    private static final long OBSERVER_INSTALL_DELAY_MS = 1200L;

    private static ValueCallback<Uri[]> pendingFilePathCallback;
    private static Uri pendingAutoAttachUri;
    private static String pendingInAppPrompt;
    private static Uri pendingInAppImageUri;
    private static String currentPageUrl;
    private static boolean geminiPageReady;
    private static boolean autoSendHandled;
    private static Activity hostActivity;
    private static ResponseListener responseListener;
    private static LoginStateListener loginStateListener;

    private GeminiBridge() {
    }

    public static void setResponseListener(ResponseListener listener) {
        responseListener = listener;
    }

    public static void setLoginStateListener(LoginStateListener listener) {
        loginStateListener = listener;
    }

    /** JS bridge exposed to the Gemini page as window.AndroidGeminiBridge. */
    private static final class ResponseJsBridge {
        @JavascriptInterface
        public void onGeminiResponse(final String text) {
            final ResponseListener listener = responseListener;
            if (listener == null || text == null) return;
            final String trimmed = text.trim();
            if (trimmed.isEmpty()) return;
            Activity activity = hostActivity;
            if (activity != null) {
                activity.runOnUiThread(() -> listener.onGeminiResponse(trimmed));
            } else {
                listener.onGeminiResponse(trimmed);
            }
        }
    }

    /**
     * Send a prompt (and optional photo) to Gemini running inside this app's WebView.
     * Never leaves the app: no external Gemini app, no external browser.
     */
    public static void sendToInAppGemini(Activity activity, WebView webView, Uri imageUri, String prompt) {
        sendToInAppGemini(activity, webView, imageUri, prompt, true);
    }

    /**
     * v1.5: announce=false is the quiet path for real-time continuous translation — no toast and
     * no clipboard overwrite per sentence while still typing/sending the prompt in the WebView.
     */
    public static void sendToInAppGemini(Activity activity, WebView webView, Uri imageUri, String prompt, boolean announce) {
        String safePrompt = prompt == null ? "" : prompt;
        if (activity != null) {
            hostActivity = activity;
            if (announce) copyPromptToClipboard(activity, safePrompt);
        }
        pendingInAppPrompt = safePrompt;
        pendingInAppImageUri = imageUri;
        pendingAutoAttachUri = imageUri; // consumed once by the next onShowFileChooser

        if (activity != null && announce) {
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

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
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
        // v1.7 GeminiWebConfigurator: keep the device's real Chromium version, strip '; wv' and
        // 'Version/x.x', optional desktop UA (X11; Linux x86_64).
        GeminiWebConfigurator.captureDeviceUserAgent(webView);
        boolean desktopUa = false;
        try {
            desktopUa = new com.way2789.aiglass.ai.ApiConfigStore(activity).isDesktopUaEnabled();
        } catch (Exception ignored) {
        }
        GeminiWebConfigurator.applyUserAgent(webView, desktopUa);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(false);
        // v1.3: keep the Gemini web session (login cookies) across app restarts.
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setSaveFormData(true);
        webView.setKeepScreenOn(true);

        GeminiWebConfigurator.enableCookies(webView);

        webView.addJavascriptInterface(new ResponseJsBridge(), "AndroidGeminiBridge");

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
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                currentPageUrl = url;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                currentPageUrl = url;
                // v1.7: the Gemini landing page ('/about' or bare home) is NOT the chat shell.
                geminiPageReady = GeminiWebPolicy.isGeminiWebUrl(url)
                        && !GeminiWebPolicy.isGeminiLandingUrl(url);
                flushCookies();
                notifyLoginState(url);
                if (geminiPageReady) {
                    // Install the response observer once the Gemini app has rendered its shell.
                    view.postDelayed(() -> installResponseObserver(view), OBSERVER_INSTALL_DELAY_MS);
                    if (pendingInAppPrompt != null) {
                        // Gemini's web app renders its composer shortly after onPageFinished.
                        view.postDelayed(() -> {
                            if (pendingInAppPrompt != null && GeminiWebPolicy.isGeminiWebUrl(currentPageUrl)) {
                                dispatchPendingPrompt(view, hostActivity);
                            }
                        }, PENDING_PROMPT_DELAY_MS);
                    }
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

        // v1.3: Gemini loads at app start and stays resident for the whole session.
        webView.loadUrl(GEMINI_WEB_URL);
    }

    /** Persist the Gemini/Google login cookies to disk (call on page finish, onPause and onStop). */
    public static void flushCookies() {
        GeminiWebConfigurator.flushCookies();
    }

    /** v1.7: true when the WebView cookie jar holds SID= / __Secure-1PSID=. */
    public static boolean hasGoogleSessionCookie() {
        return GeminiWebConfigurator.hasGoogleSessionCookie();
    }

    /** v1.7: jump straight to Google's ServiceLogin that returns to gemini.google.com/app. */
    public static void openGoogleLogin(WebView webView) {
        if (webView == null) return;
        pendingInAppPrompt = null;
        pendingInAppImageUri = null;
        pendingAutoAttachUri = null;
        webView.loadUrl(GeminiWebPolicy.LOGIN_URL);
    }

    /** v1.7: reload the Gemini /app chat shell (never the landing page). */
    public static void reloadGemini(WebView webView) {
        if (webView == null) return;
        webView.loadUrl(GEMINI_WEB_URL);
    }

    /** v1.7: switch between sanitized mobile UA and desktop UA (X11; Linux x86_64) and reload /app. */
    public static void applyUserAgent(Activity activity, WebView webView, boolean desktopMode) {
        if (activity != null) hostActivity = activity;
        if (webView == null) return;
        GeminiWebConfigurator.applyUserAgent(webView, desktopMode);
        flushCookies();
        webView.loadUrl(GEMINI_WEB_URL);
    }

    /** Re-evaluate the session cookie / current URL and notify the UI about the login badge. */
    public static void refreshLoginState() {
        notifyLoginState(currentPageUrl);
    }

    private static void notifyLoginState(String url) {
        final LoginStateListener listener = loginStateListener;
        if (listener == null) return;
        final boolean loggedIn = hasGoogleSessionCookie();
        final boolean landing = GeminiWebPolicy.isGeminiLandingUrl(url);
        final boolean onLoginFlow = GeminiWebPolicy.isLoginUrl(url);
        final boolean showBadge = !onLoginFlow && (!loggedIn || landing);
        final String safeUrl = url == null ? "" : url;
        Activity activity = hostActivity;
        Runnable deliver = () -> listener.onLoginStateChanged(showBadge, loggedIn, landing, safeUrl);
        if (activity != null) {
            activity.runOnUiThread(deliver);
        } else {
            deliver.run();
        }
    }

    /**
     * Keep navigation inside the WebView: Google hosts always load in place, http(s) pages load in
     * place (return false), while every non-HTTP(S) external-app scheme (intent://, market://,
     * bard://, ...) is blocked (return true).
     */
    private static boolean handleUrlLoading(String url) {
        if (GeminiWebPolicy.isGoogleHost(url) && GeminiWebPolicy.isAllowedInWebView(url)) return false;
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

        // Make sure the response observer is installed before we send anything.
        installResponseObserver(webView);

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

    private static void installResponseObserver(WebView view) {
        if (view == null) return;
        view.evaluateJavascript(buildObserverScript(), null);
    }

    /**
     * JavaScript: watch the Gemini page for new model responses.
     * When the latest response text stays unchanged for ~1.4s (streaming finished), push it to
     * window.AndroidGeminiBridge.onGeminiResponse(text). Existing history at install time is
     * recorded as the baseline so only newly generated answers are reported.
     */
    private static String buildObserverScript() {
        return "(function(){"
                + "if(window.__aiglassGeminiObserver){return 'already';}"
                + "window.__aiglassGeminiObserver=true;"
                + "var sels=['model-response message-content','model-response .markdown',"
                + "'.model-response-text','message-content.model-response-text',"
                + "'response-container .markdown','model-response','div[data-response-index] .markdown'];"
                + "function visible(el){if(!el){return false;}var r=el.getBoundingClientRect();"
                + "return r.width>0&&r.height>0;}"
                + "function currentText(){"
                + "for(var i=0;i<sels.length;i++){var els=document.querySelectorAll(sels[i]);"
                + "for(var j=els.length-1;j>=0;j--){var el=els[j];if(!visible(el)){continue;}"
                + "var t=(el.innerText||el.textContent||'').trim();if(t.length>0){return t;}}}"
                + "return '';}"
                + "var lastReported=currentText();"
                + "var lastSeen=lastReported;"
                + "var lastChange=Date.now();"
                + "var lastCheck=0;"
                + "function check(){"
                + "var now=Date.now();if(now-lastCheck<400){return;}lastCheck=now;"
                + "var t=currentText();if(!t){return;}"
                + "if(t!==lastSeen){lastSeen=t;lastChange=now;return;}"
                + "if(t===lastReported){return;}"
                + "if(now-lastChange<1400){return;}"
                + "lastReported=t;"
                + "try{if(window.AndroidGeminiBridge&&window.AndroidGeminiBridge.onGeminiResponse){"
                + "window.AndroidGeminiBridge.onGeminiResponse(t);}}catch(e){}"
                + "}"
                + "try{new MutationObserver(function(){check();}).observe(document.body,"
                + "{subtree:true,childList:true,characterData:true});}catch(e){}"
                + "setInterval(check,700);"
                + "return 'observer-installed';"
                + "})()";
    }

    /** JavaScript: type the prompt into Gemini's composer and (for photos) click upload; text-only sends. */
    private static String buildPromptScript(String prompt, boolean hasImage) {
        String quoted = JSONObject.quote(prompt == null ? "" : prompt);
        return "(function(){"
                + "var prompt=" + quoted + ";"
                + "var hasImage=" + (hasImage ? "true" : "false") + ";"
                + "function visible(el){if(!el)return false;var r=el.getBoundingClientRect();return r.width>0&&r.height>0;}"
                + "function findInput(){"
                + "var sels=['rich-textarea .ql-editor','div[contenteditable=\\\"true\\\"]','textarea'];"
                + "for(var i=0;i<sels.length;i++){var els=document.querySelectorAll(sels[i]);"
                + "for(var j=0;j<els.length;j++){if(visible(els[j]))return els[j];}}"
                + "var all=document.querySelectorAll('div[contenteditable=\\\"true\\\"], textarea');"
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
                + "var sels=['button[aria-label*=\\\"보내기\\\"]','button[aria-label*=\\\"Send\\\"]','button.send-button','button[aria-label*=\\\"전송\\\"]'];"
                + "for(var i=0;i<sels.length;i++){var ns=document.querySelectorAll(sels[i]);"
                + "for(var j=0;j<ns.length;j++){var b=ns[j];"
                + "if(visible(b)&&!b.disabled&&b.getAttribute('aria-disabled')!=='true'){b.click();return true;}}}"
                + "return false;}"
                + "function clickUpload(){"
                + "var ins=document.querySelectorAll('input[type=\\\"file\\\"]');"
                + "for(var i=0;i<ins.length;i++){var acc=(ins[i].getAttribute('accept')||'').toLowerCase();"
                + "var lbl=(ins[i].getAttribute('aria-label')||'').toLowerCase();"
                + "if(acc.indexOf('image')>=0||lbl.indexOf('upload')>=0||lbl.indexOf('업로드')>=0||lbl.indexOf('이미지')>=0){ins[i].click();return 'input';}}"
                + "if(ins.length){ins[0].click();return 'input';}"
                + "var sels=['button[aria-label*=\\\"업로드\\\"]','button[aria-label*=\\\"upload\\\"]','button[aria-label*=\\\"Upload\\\"]','button[aria-label*=\\\"추가\\\"]','button[aria-label*=\\\"Add\\\"]','button[aria-label*=\\\"이미지\\\"]','button[aria-label*=\\\"Image\\\"]'];"
                + "for(var k=0;k<sels.length;k++){var b=document.querySelector(sels[k]);"
                + "if(b&&visible(b)){b.click();"
                + "setTimeout(function(){var items=document.querySelectorAll('[role=\\\"menuitem\\\"], button, li');"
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
                + "var ed=document.querySelector('rich-textarea .ql-editor')||document.querySelector('div[contenteditable=\\\"true\\\"]')||document.querySelector('textarea');"
                + "if(!ed)return 'no-input';"
                + "var txt=(ed.tagName==='TEXTAREA'?ed.value:ed.textContent)||'';"
                + "if(!txt.trim())return 'empty';"
                + "var sels=['button[aria-label*=\\\"보내기\\\"]','button[aria-label*=\\\"Send\\\"]','button.send-button','button[aria-label*=\\\"전송\\\"]'];"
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
        responseListener = null;
        loginStateListener = null;
        GeminiWebConfigurator.reset();
    }

    private static void copyPromptToClipboard(Context context, String prompt) {
        ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("Gemini Prompt", prompt));
        }
    }
}
