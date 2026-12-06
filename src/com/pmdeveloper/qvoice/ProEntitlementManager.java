package com.pmdeveloper.qvoice;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.android.billingclient.api.AcknowledgePurchaseParams;
import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.android.billingclient.api.QueryPurchasesParams;

import java.util.Collections;
import java.util.List;

/**
 * Play Billing 8.0.0+ manager for qvoice_pro_lifetime with offline cache & Restore Purchase.
 */
public class ProEntitlementManager {
    public static final String PRODUCT_ID = "qvoice_pro_lifetime";
    public static final String FALLBACK_PRICE_TH = "฿199";
    public static final String FALLBACK_PRICE_EN = "$5.99";

    private static final String PREFS = "qvoice_pro_prefs";
    private static final String KEY_IS_PRO = "is_pro";
    private static final String KEY_PRICE = "localized_price";

    public interface Listener {
        void onProStateChanged(boolean isPro);
        void onBillingMessage(String msg);
    }

    private final Activity activity;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private BillingClient billingClient;
    private ProductDetails cachedDetails;

    public ProEntitlementManager(Activity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
        initClient();
    }

    public static boolean isPro(Context ctx) {
        return ctx != null && ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_IS_PRO, false);
    }

    public static String getDisplayPrice(Context ctx) {
        if (ctx != null) {
            String p = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PRICE, "");
            if (p != null && !p.isEmpty()) return p;
        }
        return AppLang.isThai(ctx) ? FALLBACK_PRICE_TH : FALLBACK_PRICE_EN;
    }

    private void setProCached(boolean active) {
        activity.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_IS_PRO, active).apply();
        main.post(() -> { if (listener != null) listener.onProStateChanged(active); });
    }

    private void saveLocalizedPrice(ProductDetails pd) {
        if (pd == null || pd.getOneTimePurchaseOfferDetails() == null) return;
        String price = pd.getOneTimePurchaseOfferDetails().getFormattedPrice();
        if (price != null && !price.isEmpty()) {
            activity.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_PRICE, price).apply();
        }
    }

    private void initClient() {
        billingClient = BillingClient.newBuilder(activity)
                .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
                .setListener((br, purchases) -> {
                    if (br.getResponseCode() == BillingClient.BillingResponseCode.OK && purchases != null) {
                        boolean owned = handlePurchases(purchases, true);
                        if (owned) {
                            setProCached(true);
                            if (listener != null) {
                                main.post(() -> listener.onBillingMessage(AppLang.t(activity, "QVoice Pro unlocked!")));
                            }
                        }
                    }
                })
                .build();
        connectAndRun(() -> { queryProductDetails(null); queryPurchases(false); }, false);
    }

    public void restorePurchases() {
        if (listener != null) listener.onBillingMessage(AppLang.t(activity, "Checking Play Store..."));
        connectAndRun(() -> queryPurchases(true), true);
    }

    public void launchPurchase() {
        if (listener != null) listener.onBillingMessage(AppLang.t(activity, "Checking Play Store..."));
        connectAndRun(() -> {
            if (cachedDetails != null) launchFlow(cachedDetails);
            else queryProductDetails(() -> {
                if (cachedDetails != null) launchFlow(cachedDetails);
                else if (listener != null) main.post(() -> listener.onBillingMessage(
                        AppLang.t(activity, "Play Store unavailable offline — check connection to buy or restore")));
            });
        }, true);
    }

    private void launchFlow(ProductDetails pd) {
        BillingFlowParams flow = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(Collections.singletonList(
                        BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(pd).build()))
                .build();
        main.post(() -> billingClient.launchBillingFlow(activity, flow));
    }

    private void connectAndRun(Runnable action, boolean notifyOnFail) {
        if (billingClient == null) return;
        if (billingClient.isReady()) { action.run(); return; }
        billingClient.startConnection(new BillingClientStateListener() {
            @Override
            public void onBillingSetupFinished(BillingResult br) {
                if (br.getResponseCode() == BillingClient.BillingResponseCode.OK) action.run();
                else if (notifyOnFail && listener != null) main.post(() -> listener.onBillingMessage(
                        AppLang.t(activity, "Play Store unavailable offline — check connection to buy or restore")));
            }
            @Override public void onBillingServiceDisconnected() {}
        });
    }

    private void queryProductDetails(Runnable onDone) {
        QueryProductDetailsParams params = QueryProductDetailsParams.newBuilder()
                .setProductList(Collections.singletonList(
                        QueryProductDetailsParams.Product.newBuilder()
                                .setProductId(PRODUCT_ID).setProductType(BillingClient.ProductType.INAPP).build()))
                .build();
        billingClient.queryProductDetailsAsync(params, (br, result) -> {
            if (br.getResponseCode() == BillingClient.BillingResponseCode.OK && result != null) {
                List<ProductDetails> list = result.getProductDetailsList();
                if (list != null && !list.isEmpty()) {
                    cachedDetails = list.get(0);
                    saveLocalizedPrice(cachedDetails);
                }
            }
            if (onDone != null) onDone.run();
        });
    }

    private void queryPurchases(boolean userInitiated) {
        billingClient.queryPurchasesAsync(
                QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build(),
                (br, purchases) -> {
                    if (br.getResponseCode() == BillingClient.BillingResponseCode.OK && purchases != null) {
                        boolean owned = handlePurchases(purchases, userInitiated);
                        setProCached(owned);
                        if (userInitiated && listener != null) {
                            main.post(() -> listener.onBillingMessage(AppLang.t(activity,
                                    owned ? "Pro license restored!" : "No previous purchase found for this Google account")));
                        }
                    }
                });
    }

    private boolean handlePurchases(List<Purchase> purchases, boolean notifyNew) {
        boolean owned = false;
        for (Purchase p : purchases) {
            if (p.getPurchaseState() == Purchase.PurchaseState.PURCHASED && p.getProducts().contains(PRODUCT_ID)) {
                owned = true;
                if (!p.isAcknowledged()) {
                    billingClient.acknowledgePurchase(
                            AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.getPurchaseToken()).build(),
                            br -> {});
                }
            }
        }
        return owned;
    }

    public void destroy() {
        try { if (billingClient != null) billingClient.endConnection(); } catch (Throwable ignored) {}
    }
}
