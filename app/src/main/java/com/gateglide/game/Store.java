package com.gateglide.game;

import android.app.Activity;
import android.content.SharedPreferences;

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

/** "Remove ads" through Google Play Billing. The price is whatever you set in Play Console. */
class Store {
    // false = pay once, ads gone forever. true = recurring subscription.
    static final boolean SUBSCRIPTION = false;
    static final String PRODUCT_ID = "remove_ads";

    interface Listener { void changed(String message); }

    private final Activity activity;
    private final Listener listener;
    private final SharedPreferences prefs;
    private final BillingClient client;
    private volatile ProductDetails product;
    private volatile boolean adFree;
    private volatile String price = "";

    Store(Activity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
        prefs = activity.getSharedPreferences("store", Activity.MODE_PRIVATE);
        adFree = prefs.getBoolean("adFree", false);   // keeps ads off when offline
        client = BillingClient.newBuilder(activity)
                .setListener((result, purchases) -> {
                    int code = result.getResponseCode();
                    if (code == BillingClient.BillingResponseCode.OK && purchases != null) {
                        for (Purchase p : purchases) handle(p);
                    } else if (code == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
                        refresh(false);
                    } else if (code != BillingClient.BillingResponseCode.USER_CANCELED) {
                        listener.changed("The purchase did not go through. Please try again.");
                    }
                })
                .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
                .enableAutoServiceReconnection()
                .build();
        client.startConnection(new BillingClientStateListener() {
            @Override public void onBillingSetupFinished(BillingResult result) {
                if (result.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                    loadProduct();
                    refresh(false);
                }
            }
            @Override public void onBillingServiceDisconnected() { }
        });
    }

    boolean isAdFree() { return adFree; }
    String price() { return price; }

    private static String type() {
        return SUBSCRIPTION ? BillingClient.ProductType.SUBS : BillingClient.ProductType.INAPP;
    }

    private void loadProduct() {
        QueryProductDetailsParams params = QueryProductDetailsParams.newBuilder()
                .setProductList(Collections.singletonList(QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(PRODUCT_ID).setProductType(type()).build()))
                .build();
        client.queryProductDetailsAsync(params, (result, found) -> {
            List<ProductDetails> list = found.getProductDetailsList();
            if (result.getResponseCode() != BillingClient.BillingResponseCode.OK || list.isEmpty()) return;
            product = list.get(0);
            if (SUBSCRIPTION && product.getSubscriptionOfferDetails() != null) {
                List<ProductDetails.PricingPhase> phases = product.getSubscriptionOfferDetails().get(0)
                        .getPricingPhases().getPricingPhaseList();
                price = phases.get(phases.size() - 1).getFormattedPrice();
            } else if (product.getOneTimePurchaseOfferDetails() != null) {
                price = product.getOneTimePurchaseOfferDetails().getFormattedPrice();
            }
            listener.changed("");
        });
    }

    /** Re-reads what the player owns. Also covers reinstalls, refunds and ended subscriptions. */
    void refresh(boolean tellPlayer) {
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type()).build(), (result, purchases) -> {
            if (result.getResponseCode() != BillingClient.BillingResponseCode.OK) {
                if (tellPlayer) listener.changed("Could not reach Google Play. Check your connection.");
                return;
            }
            boolean owned = false;
            for (Purchase p : purchases) {
                if (p.getProducts().contains(PRODUCT_ID) && p.getPurchaseState() == Purchase.PurchaseState.PURCHASED) {
                    owned = true;
                    handle(p);
                }
            }
            if (!owned) setAdFree(false);
            if (tellPlayer) listener.changed(owned ? "Purchase restored. Ads are off." : "No purchase found for this account.");
        });
    }

    private void handle(Purchase p) {
        if (!p.getProducts().contains(PRODUCT_ID)) return;
        if (p.getPurchaseState() == Purchase.PurchaseState.PENDING) {
            listener.changed("Payment pending. Ads turn off once it completes.");
            return;
        }
        if (p.getPurchaseState() != Purchase.PurchaseState.PURCHASED) return;
        setAdFree(true);
        if (!p.isAcknowledged()) {   // Play refunds purchases that are never acknowledged
            client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder()
                    .setPurchaseToken(p.getPurchaseToken()).build(), r -> { });
        }
    }

    private void setAdFree(boolean value) {
        if (adFree == value) return;
        adFree = value;
        prefs.edit().putBoolean("adFree", value).apply();
        listener.changed(value ? "Ads removed. Thank you!" : "");
    }

    void buy() {
        ProductDetails details = product;
        if (details == null) {
            loadProduct();
            listener.changed("The store is not ready yet. Try again in a moment.");
            return;
        }
        BillingFlowParams.ProductDetailsParams.Builder item =
                BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details);
        if (SUBSCRIPTION) {
            if (details.getSubscriptionOfferDetails() == null) return;
            item.setOfferToken(details.getSubscriptionOfferDetails().get(0).getOfferToken());
        } else if (details.getOneTimePurchaseOfferDetails() != null) {
            String token = details.getOneTimePurchaseOfferDetails().getOfferToken();
            if (token != null && !token.isEmpty()) item.setOfferToken(token);
        }
        client.launchBillingFlow(activity, BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(Collections.singletonList(item.build())).build());
    }

    void close() { client.endConnection(); }
}
