package com.gateglide.game;

import android.app.Activity;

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

    Ads(Activity activity, Store store) {
        this.activity = activity;
        this.store = store;
        consent = UserMessagingPlatform.getConsentInformation(activity);
    }

    void start() {
        if (store.isAdFree()) return;
        consent.requestConsentInfoUpdate(activity, new ConsentRequestParameters.Builder().build(),
                () -> UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity, error -> initialise()),
                error -> initialise());
        initialise();   // uses consent saved from an earlier session
    }

    private void initialise() {
        if (started || !consent.canRequestAds()) return;
        started = true;
        new Thread(() -> MobileAds.initialize(activity, status -> activity.runOnUiThread(this::load))).start();
    }

    private void load() {
        if (!started || loading || ad != null || store.isAdFree()) return;
        loading = true;
        InterstitialAd.load(activity, activity.getString(R.string.admob_interstitial_id), new AdRequest.Builder().build(),
                new InterstitialAdLoadCallback() {
                    @Override public void onAdLoaded(InterstitialAd loaded) { ad = loaded; loading = false; }
                    @Override public void onAdFailedToLoad(LoadAdError error) { ad = null; loading = false; }
                });
    }

    /** Shows an ad if one is ready. {@code done} always runs, so the game never gets stuck. */
    void show(Runnable done) {
        if (store.isAdFree() || ad == null) {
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

    boolean privacyOptionsRequired() {
        return consent.getPrivacyOptionsRequirementStatus() == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED;
    }

    void showPrivacyOptions() {
        UserMessagingPlatform.showPrivacyOptionsForm(activity, error -> { });
    }
}
