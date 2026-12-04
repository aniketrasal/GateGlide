package com.gateglide.game;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.UserMessagingPlatform;

/** AdMob interstitial shown between levels, after the consent check Google requires in some regions. */
class Ads {
    private final Activity activity;
    private final Store store;
    private final ConsentInformation consent;
    private InterstitialAd ad;
    private boolean started, loading;
    private final boolean debug;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable retry = this::load;

    Ads(Activity activity, Store store) {
        this.activity = activity;
        this.store = store;
        consent = UserMessagingPlatform.getConsentInformation(activity);
        debug = (activity.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    void start() {
        if (store.isAdFree()) return;
        consent.requestConsentInfoUpdate(activity, new ConsentRequestParameters.Builder().build(),
                () -> UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity, error -> {
                    if (error != null) report("Consent form: " + error.getMessage());
                    initialise();
                }),
                error -> {
                    report("Consent check failed: " + error.getMessage());
                    initialise();
                });
        initialise();   // uses consent saved from an earlier session
    }

    private void initialise() {
        // Test builds skip the consent gate so test ads always run. Release builds obey it.
        if (started || !(debug || consent.canRequestAds())) return;
        started = true;
        new Thread(() -> MobileAds.initialize(activity, status -> activity.runOnUiThread(this::load))).start();
    }

    private void load() {
        if (!started || loading || ad != null || store.isAdFree()) return;
        loading = true;
        InterstitialAd.load(activity, activity.getString(R.string.admob_interstitial_id), new AdRequest.Builder().build(),
                new InterstitialAdLoadCallback() {
                    @Override public void onAdLoaded(InterstitialAd loaded) {
                        ad = loaded;
                        loading = false;
                        report("Ad ready");
                    }
                    @Override public void onAdFailedToLoad(LoadAdError error) {
                        ad = null;
                        loading = false;
                        report("Ad failed, code " + error.getCode() + ": " + error.getMessage());
                        handler.removeCallbacks(retry);
                        handler.postDelayed(retry, 30000);
                    }
                });
    }

    /** Shows an ad if one is ready. {@code done} always runs, so the game never gets stuck. */
    void show(Runnable done) {
        if (store.isAdFree() || ad == null) {
            if (!store.isAdFree()) report(started ? "No ad ready yet" : "Ads not started (consent)");
            load();
            done.run();
            return;
        }
        InterstitialAd current = ad;
        ad = null;
        current.setFullScreenContentCallback(new FullScreenContentCallback() {
            @Override public void onAdDismissedFullScreenContent() { done.run(); load(); }
            @Override public void onAdFailedToShowFullScreenContent(AdError error) { done.run(); load(); }
        });
        current.show(activity);
    }

    /** Writes to Logcat, and shows the reason on screen in test builds only. */
    private void report(String message) {
        Log.i("GateGlideAds", message);
        if (debug) activity.runOnUiThread(() -> Toast.makeText(activity, message, Toast.LENGTH_LONG).show());
    }

    boolean privacyOptionsRequired() {
        return consent.getPrivacyOptionsRequirementStatus() == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED;
    }

    void showPrivacyOptions() {
        UserMessagingPlatform.showPrivacyOptionsForm(activity, error -> { });
    }
}
