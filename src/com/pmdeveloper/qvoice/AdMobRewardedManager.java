package com.pmdeveloper.qvoice;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.UserMessagingPlatform;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * AdMob Rewarded Video + UMP Consent manager (Zero-ANR background MobileAds init + auto preload).
 */
public final class AdMobRewardedManager {
    public static final String REWARDED_AD_UNIT_ID = "ca-app-pub-9345246520898076/6003114526";

    private final Context appCtx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean sdkInitStarted = new AtomicBoolean(false);
    private volatile boolean loadingAd = false;
    private volatile RewardedAd rewardedAd;

    public AdMobRewardedManager(Activity activity) {
        this.appCtx = activity.getApplicationContext();
        initConsentAndSdk(activity);
    }

    private void initConsentAndSdk(Activity activity) {
        try {
            ConsentInformation ci = UserMessagingPlatform.getConsentInformation(activity);
            if (ci.canRequestAds()) {
                initializeMobileAdsAsync();
            }
            ConsentRequestParameters params = new ConsentRequestParameters.Builder().build();
            ci.requestConsentInfoUpdate(activity, params,
                    () -> {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity, formErr -> {
                            if (ci.canRequestAds()) initializeMobileAdsAsync();
                        });
                    },
                    reqErr -> {
                        if (ci.canRequestAds()) initializeMobileAdsAsync();
                    });
        } catch (Throwable ignored) {}
    }

    private void initializeMobileAdsAsync() {
        if (!sdkInitStarted.compareAndSet(false, true)) {
            main.post(this::preloadIfNeeded);
            return;
        }
        new Thread(() -> {
            try {
                MobileAds.initialize(appCtx, status -> main.post(this::preloadIfNeeded));
            } catch (Throwable ignored) {}
        }, "qvoice-ads-init").start();
    }

    public void preloadIfNeeded() {
        if (rewardedAd != null || loadingAd) return;
        loadingAd = true;
        try {
            RewardedAd.load(appCtx, REWARDED_AD_UNIT_ID, new AdRequest.Builder().build(),
                    new RewardedAdLoadCallback() {
                        @Override
                        public void onAdLoaded(RewardedAd ad) {
                            loadingAd = false;
                            rewardedAd = ad;
                        }

                        @Override
                        public void onAdFailedToLoad(LoadAdError err) {
                            loadingAd = false;
                            rewardedAd = null;
                        }
                    });
        } catch (Throwable t) {
            loadingAd = false;
        }
    }

    public void showRewardedAd(Activity activity, Runnable onRewardEarned, Consumer<String> onUnavailable) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        RewardedAd ad = rewardedAd;
        if (ad == null) {
            initializeMobileAdsAsync();
            if (onUnavailable != null) {
                onUnavailable.accept(AppLang.t(activity, "Ad loading... please try again in a moment"));
            }
            return;
        }
        rewardedAd = null;
        final boolean[] earned = { false };
        ad.setFullScreenContentCallback(new FullScreenContentCallback() {
            @Override
            public void onAdDismissedFullScreenContent() {
                preloadIfNeeded();
                if (earned[0] && onRewardEarned != null && !activity.isFinishing() && !activity.isDestroyed()) {
                    main.post(onRewardEarned);
                }
            }

            @Override
            public void onAdFailedToShowFullScreenContent(AdError adError) {
                preloadIfNeeded();
                if (onUnavailable != null) {
                    main.post(() -> onUnavailable.accept(AppLang.t(activity, "Ad loading... please try again in a moment")));
                }
            }
        });
        ad.show(activity, rewardItem -> earned[0] = true);
    }
}
