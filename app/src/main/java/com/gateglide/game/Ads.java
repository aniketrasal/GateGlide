package com.gateglide.game;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.AdListener;
import com.google.android.gms.ads.AdLoader;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.appopen.AppOpenAd;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import com.google.android.gms.ads.nativead.MediaView;
import com.google.android.gms.ads.nativead.NativeAd;
import com.google.android.gms.ads.nativead.NativeAdView;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;
import com.google.android.gms.ads.rewardedinterstitial.RewardedInterstitialAd;
import com.google.android.gms.ads.rewardedinterstitial.RewardedInterstitialAdLoadCallback;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.UserMessagingPlatform;

/**
 * All AdMob formats. Where each one appears:
 *   banner                 under the game, at the bottom of the screen
 *   interstitial           after a level is cleared
 *   rewarded               only when the player taps "Watch ad" (extra moves, time or coins)
 *   rewarded interstitial  bonus offer after every 5th level, with a "No thanks" choice
 *   native                 card on the pause screen, in place of the banner
 *   app open               when the player comes back after 30 seconds or more away
 * "Remove ads" turns all of them off.
 */
class Ads {
    interface Reward { void finished(boolean earned); }

    private static final long AWAY_BEFORE_APP_OPEN = 30_000;
    private static final long APP_OPEN_LIFETIME = 4 * 60 * 60 * 1000;

    private final Activity activity;
    private final Store store;
    private final ConsentInformation consent;
    private final boolean debug;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final FrameLayout bottom;

    private InterstitialAd interstitial;
    private RewardedAd rewarded;
    private RewardedInterstitialAd bonus;
    private AppOpenAd appOpen;
    private NativeAd nativeAd;
    private AdView banner;
    private NativeAdView nativeView;

    private boolean started, ready, destroyed;
    private boolean loadingInterstitial, loadingRewarded, loadingBonus, loadingAppOpen, loadingNative;
    private boolean fullScreenShowing, skipNextAppOpen, nativeWanted;
    private long appOpenLoadedAt, leftAt;

    // read from the web page's thread
    volatile boolean rewardedReady, bonusReady;

    Ads(Activity activity, Store store, FrameLayout bottom) {
        this.activity = activity;
        this.store = store;
        this.bottom = bottom;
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
        initialise();
    }

    private void initialise() {
        // Test builds skip the consent gate so test ads always run. Release builds obey it.
        if (started || !(debug || consent.canRequestAds())) return;
        started = true;
        new Thread(() -> MobileAds.initialize(activity, status -> activity.runOnUiThread(() -> {
            ready = true;
            loadAll();
            showBanner();
        }))).start();
    }

    private boolean allowed() {
        return ready && !destroyed && !store.isAdFree();
    }

    private AdRequest request() {
        return new AdRequest.Builder().build();
    }

    private String id(int resource) {
        return activity.getString(resource);
    }

    private void loadAll() {
        loadInterstitial();
        loadRewarded();
        loadBonus();
        loadAppOpen();
        loadNative();
    }

    private void failed(String what, LoadAdError error, Runnable retry) {
        report(what + " failed, code " + error.getCode() + ": " + error.getMessage());
        handler.postDelayed(retry, 60_000);
    }

    // ---------- banner ----------

    private void showBanner() {
        if (!allowed() || nativeWanted && nativeAd != null) return;
        if (banner == null) {
            float density = activity.getResources().getDisplayMetrics().density;
            int widthPx = bottom.getWidth() > 0 ? bottom.getWidth() : activity.getResources().getDisplayMetrics().widthPixels;
            banner = new AdView(activity);
            banner.setAdUnitId(id(R.string.admob_banner_id));
            banner.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity, (int) (widthPx / density)));
            banner.setAdListener(new AdListener() {
                @Override public void onAdFailedToLoad(LoadAdError error) {
                    report("Banner failed, code " + error.getCode() + ": " + error.getMessage());
                }
            });
            banner.loadAd(request());
        }
        bottom.removeAllViews();
        bottom.addView(banner, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
    }

    // ---------- interstitial ----------

    private void loadInterstitial() {
        if (!allowed() || loadingInterstitial || interstitial != null) return;
        loadingInterstitial = true;
        InterstitialAd.load(activity, id(R.string.admob_interstitial_id), request(), new InterstitialAdLoadCallback() {
            @Override public void onAdLoaded(InterstitialAd ad) {
                interstitial = ad;
                loadingInterstitial = false;
                report("Interstitial ready");
            }
            @Override public void onAdFailedToLoad(LoadAdError error) {
                loadingInterstitial = false;
                failed("Interstitial", error, Ads.this::loadInterstitial);
            }
        });
    }

    /** {@code done} always runs, so the game never gets stuck. */
    void showInterstitial(Runnable done) {
        if (!allowed() || interstitial == null || fullScreenShowing) {
            loadInterstitial();
            done.run();
            return;
        }
        InterstitialAd ad = interstitial;
        interstitial = null;
        ad.setFullScreenContentCallback(whenClosed(() -> {
            done.run();
            loadInterstitial();
        }));
        fullScreenShowing = true;
        ad.show(activity);
    }

    private FullScreenContentCallback whenClosed(Runnable after) {
        return new FullScreenContentCallback() {
            @Override public void onAdDismissedFullScreenContent() {
                fullScreenShowing = false;
                after.run();
            }
            @Override public void onAdFailedToShowFullScreenContent(AdError error) {
                fullScreenShowing = false;
                report("Could not show ad: " + error.getMessage());
                after.run();
            }
        };
    }

    // ---------- rewarded and rewarded interstitial ----------

    private void loadRewarded() {
        if (!allowed() || loadingRewarded || rewarded != null) return;
        loadingRewarded = true;
        RewardedAd.load(activity, id(R.string.admob_rewarded_id), request(), new RewardedAdLoadCallback() {
            @Override public void onAdLoaded(RewardedAd ad) {
                rewarded = ad;
                rewardedReady = true;
                loadingRewarded = false;
            }
            @Override public void onAdFailedToLoad(LoadAdError error) {
                loadingRewarded = false;
                failed("Rewarded", error, Ads.this::loadRewarded);
            }
        });
    }

    void showRewarded(Reward reward) {
        if (!allowed() || rewarded == null || fullScreenShowing) {
            loadRewarded();
            reward.finished(false);
            return;
        }
        RewardedAd ad = rewarded;
        rewarded = null;
        rewardedReady = false;
        final boolean[] earned = {false};
        ad.setFullScreenContentCallback(whenClosed(() -> {
            reward.finished(earned[0]);
            loadRewarded();
        }));
        fullScreenShowing = true;
        ad.show(activity, item -> earned[0] = true);
    }

    private void loadBonus() {
        if (!allowed() || loadingBonus || bonus != null) return;
        loadingBonus = true;
        RewardedInterstitialAd.load(activity, id(R.string.admob_rewarded_interstitial_id), request(),
                new RewardedInterstitialAdLoadCallback() {
                    @Override public void onAdLoaded(RewardedInterstitialAd ad) {
                        bonus = ad;
                        bonusReady = true;
                        loadingBonus = false;
                    }
                    @Override public void onAdFailedToLoad(LoadAdError error) {
                        loadingBonus = false;
                        failed("Rewarded interstitial", error, Ads.this::loadBonus);
                    }
                });
    }

    void showBonus(Reward reward) {
        if (!allowed() || bonus == null || fullScreenShowing) {
            loadBonus();
            reward.finished(false);
            return;
        }
        RewardedInterstitialAd ad = bonus;
        bonus = null;
        bonusReady = false;
        final boolean[] earned = {false};
        ad.setFullScreenContentCallback(whenClosed(() -> {
            reward.finished(earned[0]);
            loadBonus();
        }));
        fullScreenShowing = true;
        ad.show(activity, item -> earned[0] = true);
    }

    // ---------- app open ----------

    private void loadAppOpen() {
        if (!allowed() || loadingAppOpen || appOpen != null) return;
        loadingAppOpen = true;
        AppOpenAd.load(activity, id(R.string.admob_app_open_id), request(), new AppOpenAd.AppOpenAdLoadCallback() {
            @Override public void onAdLoaded(AppOpenAd ad) {
                appOpen = ad;
                appOpenLoadedAt = SystemClock.elapsedRealtime();
                loadingAppOpen = false;
            }
            @Override public void onAdFailedToLoad(LoadAdError error) {
                loadingAppOpen = false;
                failed("App open", error, Ads.this::loadAppOpen);
            }
        });
    }

    /** Call before opening Google Play, so no ad greets the player on the way back. */
    void skipNextAppOpen() {
        skipNextAppOpen = true;
    }

    void onLeave() {
        leftAt = fullScreenShowing ? 0 : SystemClock.elapsedRealtime();
    }

    void onReturn() {
        long now = SystemClock.elapsedRealtime();
        boolean skip = skipNextAppOpen;
        skipNextAppOpen = false;
        if (leftAt == 0 || now - leftAt < AWAY_BEFORE_APP_OPEN || skip) return;
        leftAt = 0;
        if (appOpen != null && now - appOpenLoadedAt > APP_OPEN_LIFETIME) appOpen = null;
        if (!allowed() || appOpen == null || fullScreenShowing) {
            loadAppOpen();
            return;
        }
        AppOpenAd ad = appOpen;
        appOpen = null;
        ad.setFullScreenContentCallback(whenClosed(this::loadAppOpen));
        fullScreenShowing = true;
        ad.show(activity);
    }

    // ---------- native ----------

    private void loadNative() {
        if (!allowed() || loadingNative || nativeAd != null) return;
        loadingNative = true;
        new AdLoader.Builder(activity, id(R.string.admob_native_advanced_id))
                .forNativeAd(ad -> {
                    loadingNative = false;
                    if (destroyed) {
                        ad.destroy();
                        return;
                    }
                    nativeAd = ad;
                })
                .withAdListener(new AdListener() {
                    @Override public void onAdFailedToLoad(LoadAdError error) {
                        loadingNative = false;
                        failed("Native", error, Ads.this::loadNative);
                    }
                })
                .build()
                .loadAd(request());
    }

    /** The pause screen asks for the native card; every other screen gets the banner back. */
    void setNativeVisible(boolean visible) {
        // small phones keep the banner: the card would crowd the pause menu
        if (activity.getResources().getConfiguration().screenHeightDp < 620) visible = false;
        if (visible == nativeWanted) return;
        nativeWanted = visible;
        if (!allowed()) return;
        if (visible) {
            if (nativeAd == null) {
                loadNative();
                return;
            }
            nativeView = buildNativeView(nativeAd);
            bottom.removeAllViews();
            bottom.addView(nativeView);
        } else {
            if (nativeView != null) {
                bottom.removeView(nativeView);
                nativeView.destroy();
                nativeView = null;
                nativeAd.destroy();
                nativeAd = null;
                loadNative();
            }
            showBanner();
        }
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private NativeAdView buildNativeView(NativeAd ad) {
        NativeAdView view = new NativeAdView(activity);
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.parseColor("#2D2872"));
        background.setCornerRadius(dp(16));
        card.setBackground(background);

        TextView badge = text("Ad", 11, "#3A2600");
        badge.setBackgroundColor(Color.parseColor("#FFC83D"));
        badge.setPadding(dp(5), 0, dp(5), 0);
        card.addView(badge, new LinearLayout.LayoutParams(-2, -2));

        MediaView media = new MediaView(activity);
        card.addView(media, new LinearLayout.LayoutParams(-1, dp(130)));

        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, 0);
        ImageView icon = new ImageView(activity);
        row.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout words = new LinearLayout(activity);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(dp(8), 0, dp(8), 0);
        TextView headline = text(ad.getHeadline(), 15, "#FFFFFF");
        headline.setMaxLines(1);
        TextView body = text(ad.getBody(), 12, "#C9C6FF");
        body.setMaxLines(2);
        words.addView(headline);
        words.addView(body);
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        Button action = new Button(activity);
        action.setText(ad.getCallToAction());
        action.setAllCaps(false);
        row.addView(action, new LinearLayout.LayoutParams(-2, -2));
        card.addView(row);
        view.addView(card);

        view.setMediaView(media);
        view.setHeadlineView(headline);
        view.setBodyView(body);
        view.setCallToActionView(action);
        view.setIconView(icon);
        if (ad.getIcon() != null) icon.setImageDrawable(ad.getIcon().getDrawable());
        else icon.setVisibility(View.GONE);
        if (ad.getMediaContent() != null) media.setMediaContent(ad.getMediaContent());
        view.setNativeAd(ad);
        return view;
    }

    private TextView text(String value, int size, String color) {
        TextView t = new TextView(activity);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(Color.parseColor(color));
        return t;
    }

    // ---------- shared ----------

    /** After "Remove ads": clear what is on screen. After a refund: bring ads back. */
    void storeChanged() {
        if (destroyed) return;
        if (store.isAdFree()) {
            bottom.removeAllViews();
        } else if (!started) {
            start();
        } else if (ready) {
            loadAll();
            showBanner();
        }
    }

    void pause() { if (banner != null) banner.pause(); }

    void resume() { if (banner != null) banner.resume(); }

    void destroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        if (banner != null) banner.destroy();
        if (nativeView != null) nativeView.destroy();
        if (nativeAd != null) nativeAd.destroy();
    }

    /** Writes to Logcat, and shows the reason on screen in test builds only. */
    private void report(String message) {
        Log.i("GateGlideAds", message);
        if (debug) activity.runOnUiThread(() -> Toast.makeText(activity, message, Toast.LENGTH_SHORT).show());
    }

    boolean privacyOptionsRequired() {
        return consent.getPrivacyOptionsRequirementStatus() == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED;
    }

    void showPrivacyOptions() {
        UserMessagingPlatform.showPrivacyOptionsForm(activity, error -> { });
    }
}
