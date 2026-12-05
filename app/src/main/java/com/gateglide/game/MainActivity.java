package com.gateglide.game;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebViewClient;
import android.window.OnBackInvokedDispatcher;
import org.json.JSONObject;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

public class MainActivity extends Activity {
    private WebView web;
    private Store store;
    private Ads ads;
    private volatile boolean privacyRequired;

    /** What the game page may ask the app to do. */
    private class Bridge {
        @JavascriptInterface public boolean isAdFree() { return store.isAdFree(); }
        @JavascriptInterface public String price() { return store.price(); }
        @JavascriptInterface public boolean isSubscription() { return Store.SUBSCRIPTION; }
        @JavascriptInterface public boolean privacyRequired() { return privacyRequired; }
        @JavascriptInterface public void levelComplete() {
            runOnUiThread(() -> ads.showInterstitial(() -> script("window.onAdClosed()")));
        }
        @JavascriptInterface public boolean rewardedReady() { return ads.rewardedReady; }
        @JavascriptInterface public boolean bonusReady() { return ads.bonusReady; }
        @JavascriptInterface public void showRewarded() {
            runOnUiThread(() -> ads.showRewarded(earned -> script("window.onReward(" + earned + ")")));
        }
        @JavascriptInterface public void showBonus() {
            runOnUiThread(() -> ads.showBonus(earned -> script("window.onReward(" + earned + ")")));
        }
        @JavascriptInterface public void nativeAd(boolean visible) { runOnUiThread(() -> ads.setNativeVisible(visible)); }
        @JavascriptInterface public void buy() { runOnUiThread(() -> { ads.skipNextAppOpen(); store.buy(); }); }
        @JavascriptInterface public void restore() { runOnUiThread(() -> store.refresh(true)); }
        @JavascriptInterface public void privacy() { runOnUiThread(() -> ads.showPrivacyOptions()); }
        @JavascriptInterface public void refreshPrivacy() { runOnUiThread(() -> privacyRequired = ads.privacyOptionsRequired()); }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#071D20"));
        web = new WebView(this);
        web.setBackgroundColor(Color.TRANSPARENT);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setVerticalScrollBarEnabled(false);
        web.setLongClickable(false);
        web.setOnLongClickListener(v -> true);
        web.setHapticFeedbackEnabled(false);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);               // saves progress and coins
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        web.setWebViewClient(new WebViewClient() {   // the bridge is only for the bundled game
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) { return true; }
        });
        store = new Store(this, message -> runOnUiThread(() -> {
            if (ads != null) ads.storeChanged();
            script("window.onStore && window.onStore(" + JSONObject.quote(message) + ")");
        }));
        FrameLayout bottom = new FrameLayout(this);   // banner and native ads live here, below the game
        ads = new Ads(this, store, bottom);
        web.addJavascriptInterface(new Bridge(), "Native");
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        column.addView(bottom, new LinearLayout.LayoutParams(-1, -2));
        root.addView(column);
        // keep the game clear of the status bar, navigation bar and camera cutout
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            });
        } else {
            root.setFitsSystemWindows(true);
        }
        setContentView(root);
        web.loadUrl("file:///android_asset/index.html");
        ads.start();
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBack);
        }
    }

    @Override @SuppressWarnings("deprecation") public void onBackPressed() { handleBack(); }   // Android 12 and older

    private void script(String code) {
        web.post(() -> web.evaluateJavascript(code, null));
    }

    @Override protected void onStart() {
        super.onStart();
        ads.onReturn();
    }

    @Override protected void onStop() {
        ads.onLeave();
        super.onStop();
    }

    private void handleBack() {
        web.evaluateJavascript("window.onAndroidBack ? window.onAndroidBack() : false",
                handled -> { if (!"true".equals(handled)) finish(); });
    }

    @Override protected void onPause() {
        web.evaluateJavascript("typeof pause === 'function' && pause()", null);
        web.onPause();
        ads.pause();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        web.onResume();
        ads.resume();
        store.refresh(false);
        privacyRequired = ads.privacyOptionsRequired();
    }

    @Override protected void onDestroy() { ads.destroy(); store.close(); web.destroy(); super.onDestroy(); }
}
