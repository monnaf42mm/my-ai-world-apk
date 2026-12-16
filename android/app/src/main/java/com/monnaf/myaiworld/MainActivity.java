package com.monnaf.myaiworld;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebView;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(FloatingPlugin.class);
        registerPlugin(MediaScanPlugin.class);
        registerPlugin(AzanPlugin.class);
        registerPlugin(WellbeingPlugin.class);
        super.onCreate(savedInstanceState);
        // v4.7: Gemini TTS audio arrives after async fetch, long after the tap.
        // Without this, WebView blocks play() and voice silently fell back to device TTS.
        try {
            WebView webView = getBridge().getWebView();
            if (webView != null) {
                webView.getSettings().setMediaPlaybackRequiresUserGesture(false);
            }
        } catch (Exception ignored) {
        }
        handleTalkIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleTalkIntent(intent);
    }

    // v5.0: floating bubble opens the app with maw_talk=true -> start listening at once.
    private void handleTalkIntent(Intent intent) {
        if (intent == null || !intent.getBooleanExtra("maw_talk", false)) return;
        intent.removeExtra("maw_talk");
        FloatingPlugin.requestTalk();
        // Also poke JS directly (retried, in case the page is still loading).
        // JS debounces, and consumeTalkRequest is the reliable fallback path.
        Handler handler = new Handler(Looper.getMainLooper());
        for (int delay : new int[] {300, 1200, 2500}) {
            handler.postDelayed(() -> {
                try {
                    WebView webView = getBridge().getWebView();
                    if (webView != null) {
                        webView.evaluateJavascript(
                            "window.__mawFloatingTalk&&window.__mawFloatingTalk()", null);
                    }
                } catch (Exception ignored) {
                }
            }, delay);
        }
    }
}
