package com.deciphertahiro.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;

import androidx.annotation.NonNull;

import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.RequestConfiguration;
import com.google.android.gms.ads.OnUserEarnedRewardListener;
import com.google.android.gms.ads.appopen.AppOpenAd;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import com.google.android.gms.ads.rewarded.RewardItem;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;
import com.google.android.gms.ads.rewardedinterstitial.RewardedInterstitialAd;
import com.google.android.gms.ads.rewardedinterstitial.RewardedInterstitialAdLoadCallback;

import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.FormError;
import com.google.android.ump.UserMessagingPlatform;

import com.google.ads.mediation.pangle.PangleMediationAdapter;
import com.unity3d.ads.metadata.MetaData;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * مسار Google Play — AdMob + UMP + وساطة Unity Ads و Pangle (In-App Bidding).
 *
 * ⚠️ معرّفات Unity و Pangle لا تُكتب هنا. في الوساطة بالمزايدة يطلب التطبيق
 * وحدات AdMob وحدها، و AdMob يُجري المزاد بين الشبكات خلف الكواليس. معرّفات
 * الشبكتين (Game ID و Placement ID و App ID) تُدخَل في لوحة AdMob:
 *   Mediation → Mediation groups → Bidding ad sources → Unity Ads / Pangle
 * انظر MEDIATION-SETUP.md.
 *
 * الموافقة:
 *  • GDPR: محوّلا Unity (4.19.0.1+) و Pangle (7.9.0.9.0+) يقرآن موافقة UMP
 *    تلقائياً من سلسلة Google Additional Consent. الشرط الوحيد: أن تكون
 *    الشبكتان ضمن قائمة الشركاء في رسالة GDPR في لوحة AdMob.
 *  • الولايات الأمريكية: لا ينقلها أحد تلقائياً، فننقلها نحن (forwardUsPrivacy).
 */
public class AdMobEngine extends AdsEngine {

    // معرّفات الوحدات الإعلانية (من AdMob) — هي وحدها ما يطلبه التطبيق
    /* ── خريطة الوساطة (Bidding) — مرجع فقط، تُدخَل في لوحة AdMob لا هنا ──
       Pangle : App ID 8951251 (الحساب 5047808)
       Unity  : Game ID 800489952 (تحقّق: Android Game ID في لوحة Unity)

       وحدة AdMob        النوع                 Unity                    Pangle
       BANNER_ID         Banner                BP_Banner_Android        983993225
       INTERSTITIAL_ID   Interstitial          BP_Interstitial_Android  983993239
       REWARDED_500/1000/2000  Rewarded        BP_Rewarded_Android      983993224
       APP_OPEN_ID       App open              —                        890208400
       REWARDED_HEART / REWARDED_500_HEART  (Rewarded interstitial)  — بلا مصدر من الاثنين
       Pangle Native 983993229 غير مستعمل: التطبيق لا يعرض إعلانات Native. */
    private static final String REWARDED_500       = "ca-app-pub-1725525147318224/8186294544";
    private static final String REWARDED_HEART      = "ca-app-pub-1725525147318224/6290337489";
    private static final String REWARDED_500_HEART  = "ca-app-pub-1725525147318224/7778110751";
    private static final String REWARDED_1000       = "ca-app-pub-1725525147318224/1934757136";
    private static final String REWARDED_2000       = "ca-app-pub-1725525147318224/8533357446";
    private static final String INTERSTITIAL_ID     = "ca-app-pub-1725525147318224/9515266622";
    private static final String APP_OPEN_ID         = "ca-app-pub-1725525147318224/4776542896";
    private static final String BANNER_ID           = "ca-app-pub-1725525147318224/8202184955";
    // Native لم يُدمج (يحتاج تخطيطاً مخصّصاً داخل WebView). محفوظ للمستقبل:
    // Native: ca-app-pub-1725525147318224/8691737172

    private ConsentInformation consentInformation;
    private volatile boolean privacyOptionsAvailable = false;
    private final AtomicBoolean adsInitialized = new AtomicBoolean(false);

    private InterstitialAd interstitialAd;

    // ── App Open ──
    private AppOpenAd appOpenAd;
    private boolean appOpenLoading = false;
    private boolean appOpenShowing = false;
    private long appOpenLastShown = 0L;
    private static final long APP_OPEN_MIN_GAP_MS = 4L * 60L * 60L * 1000L; // 4 ساعات

    // ── Banner ──
    private AdView bannerView;

    AdMobEngine(Host host) { super(host); }

    private Activity act() { return host.activity(); }

    /* ═══════════════════ UMP CONSENT ═══════════════════ */

    @Override
    public void start() {
        try {
            ConsentRequestParameters params = new ConsentRequestParameters.Builder()
                    .setTagForUnderAgeOfConsent(false)
                    .build();
            consentInformation = UserMessagingPlatform.getConsentInformation(act());
            consentInformation.requestConsentInfoUpdate(
                    act(), params,
                    () -> UserMessagingPlatform.loadAndShowConsentFormIfRequired(
                            act(),
                            (FormError loadAndShowError) -> {
                                updatePrivacyButtonState();
                                maybeInitAds();   // ✅ بعد قرار المستخدم
                            }
                    ),
                    (FormError requestError) -> {
                        updatePrivacyButtonState();
                        maybeInitAds();
                    }
            );
        } catch (Exception ignored) {
            maybeInitAds();
        }
    }

    private void updatePrivacyButtonState() {
        try {
            privacyOptionsAvailable = (consentInformation != null
                    && consentInformation.getPrivacyOptionsRequirementStatus()
                       == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED);
            privacyState(privacyOptionsAvailable);
        } catch (Exception ignored) {}
    }

    @Override public boolean isPrivacyOptionsAvailable() { return privacyOptionsAvailable; }

    @Override
    public void openPrivacyOptions() {
        try {
            UserMessagingPlatform.showPrivacyOptionsForm(act(), (FormError error) -> {
                // قد يغيّر المستخدم خياره هنا — أعد نقله إلى الشبكتين
                forwardUsPrivacy();
            });
        } catch (Exception ignored) {}
    }

    /* ═══════════════════ الخصوصية الأمريكية → Unity و Pangle ═══════════════════

       Pangle صريح في توثيقه: «إن لم تُمرَّر القيمة، تُفترض الموافقة». فمن
       رفض البيع/المشاركة يجب أن نبلّغ عنه صراحةً، وإلّا عومل كموافق.

       المصدر: سلسلة IAB «US Privacy» القياسية (IABUSPrivacy_String) التي
       تكتبها منصّات الموافقة في التفضيلات الافتراضية. حرفها الثالث:
         Y = اعترض على البيع   ·   N = لم يعترض   ·   - = لا ينطبق
       بلا إشارة لا نفرض شيئاً، فتبقى إعدادات الشبكتين الافتراضية. */

    /** true = اعترض · false = لم يعترض · null = لا إشارة */
    private Boolean readUsOptOut() {
        try {
            Context c = act();
            SharedPreferences sp = c.getSharedPreferences(
                    c.getPackageName() + "_preferences", Context.MODE_PRIVATE);
            String usp = sp.getString("IABUSPrivacy_String", null);
            if (usp == null || usp.length() < 3) return null;
            char optOut = Character.toUpperCase(usp.charAt(2));
            if (optOut == 'Y') return Boolean.TRUE;
            if (optOut == 'N') return Boolean.FALSE;
        } catch (Exception ignored) {}
        return null;
    }

    // PAGPAConsentType عند Pangle ثابت عددي: 0 = لا موافقة، 1 = موافقة.
    // نمرّره عددياً كي لا نعتمد على مسار حزمة PAGConstant الداخلي.
    @SuppressLint("WrongConstant")
    private void forwardUsPrivacy() {
        Boolean optedOut = readUsOptOut();
        if (optedOut == null) return;
        final boolean consent = !optedOut;
        try {
            MetaData unityPrivacy = new MetaData(act());
            unityPrivacy.set("privacy.consent", consent);
            unityPrivacy.commit();
        } catch (Exception ignored) {}
        try {
            PangleMediationAdapter.setPAConsent(consent ? 1 : 0);
        } catch (Exception ignored) {}
    }

    /* ═══════════════════ ADMOB ═══════════════════ */

    /** يهيّئ Mobile Ads مرة واحدة فقط، فقط إذا سمح UMP بطلب الإعلانات. */
    private void maybeInitAds() {
        try {
            if (consentInformation != null && !consentInformation.canRequestAds()) return;
        } catch (Exception ignored) {}
        if (adsInitialized.getAndSet(true)) return;
        try {
            // الخصوصية تُنقل قبل التهيئة — هكذا يشترط توثيق الشبكتين
            forwardUsPrivacy();

            // التطبيق ليس موجّهاً للأطفال (متّسق مع تصنيف Play: لعبة/ألغاز 13+)
            MobileAds.setRequestConfiguration(
                new RequestConfiguration.Builder()
                    .setTagForChildDirectedTreatment(
                        RequestConfiguration.TAG_FOR_CHILD_DIRECTED_TREATMENT_FALSE)
                    .setTagForUnderAgeOfConsent(
                        RequestConfiguration.TAG_FOR_UNDER_AGE_OF_CONSENT_FALSE)
                    .setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_T)
                    .build());

            // التهيئة في خيط خلفي: توصية Google منذ الإصدار 24، وهي أهمّ الآن
            // لأنّ التهيئة تشمل محوّلَي Unity و Pangle — فلا تُجمَّد الواجهة (ANR).
            final Activity a = act();
            new Thread(() -> {
                try {
                    MobileAds.initialize(a, status -> a.runOnUiThread(() -> {
                        loadInterstitial();
                        loadAppOpen();   // يُحمَّل مسبقاً ولا يُعرض الآن
                        adsReady();
                    }));
                } catch (Exception ignored) {}
            }, "ads-init").start();
        } catch (Exception ignored) {}
    }

    @Override public boolean isReady() { return adsInitialized.get(); }

    private String rewardedUnitFor(String key) {
        if (key == null) return REWARDED_500;
        switch (key) {
            case "heart":     return REWARDED_HEART;
            case "g500heart": return REWARDED_500_HEART;
            case "g1000":     return REWARDED_1000;
            case "g2000":     return REWARDED_2000;
            case "g500":
            default:          return REWARDED_500;
        }
    }

    /** هل هذا المفتاح من نوع Rewarded Interstitial؟ */
    private boolean isRewardedInterstitial(String key) {
        return "g500".equals(key) || "heart".equals(key);
    }

    @Override
    public void showRewarded(final String rewardKey) {
        if (!adsInitialized.get()) { rewardFailed(rewardKey, "not_ready"); return; }
        final String unitId = rewardedUnitFor(rewardKey);

        if (isRewardedInterstitial(rewardKey)) {
            RewardedInterstitialAd.load(act(), unitId, new AdRequest.Builder().build(),
                    new RewardedInterstitialAdLoadCallback() {
                        @Override
                        public void onAdFailedToLoad(@NonNull LoadAdError adError) {
                            rewardFailed(rewardKey, "no_fill");
                        }
                        @Override
                        public void onAdLoaded(@NonNull RewardedInterstitialAd ad) {
                            ad.setFullScreenContentCallback(fullScreenCallback(rewardKey));
                            ad.show(act(), rewardItem -> rewardEarned(rewardKey));
                        }
                    });
            return;
        }

        RewardedAd.load(act(), unitId, new AdRequest.Builder().build(),
                new RewardedAdLoadCallback() {
                    @Override
                    public void onAdFailedToLoad(@NonNull LoadAdError adError) {
                        rewardFailed(rewardKey, "no_fill");
                    }
                    @Override
                    public void onAdLoaded(@NonNull RewardedAd ad) {
                        ad.setFullScreenContentCallback(fullScreenCallback(rewardKey));
                        ad.show(act(), new OnUserEarnedRewardListener() {
                            @Override public void onUserEarnedReward(@NonNull RewardItem rewardItem) {
                                rewardEarned(rewardKey);
                            }
                        });
                    }
                });
    }

    private FullScreenContentCallback fullScreenCallback(final String rewardKey) {
        return new FullScreenContentCallback() {
            @Override public void onAdShowedFullScreenContent() { host.onFullScreenAdShown(); }
            @Override public void onAdDismissedFullScreenContent() { host.onFullScreenAdFinished(); }
            @Override public void onAdFailedToShowFullScreenContent(@NonNull AdError e) {
                host.onFullScreenAdFinished();
                rewardFailed(rewardKey, "show_failed");
            }
        };
    }

    private void loadInterstitial() {
        if (!adsInitialized.get()) return;
        try {
            InterstitialAd.load(act(), INTERSTITIAL_ID, new AdRequest.Builder().build(),
                    new InterstitialAdLoadCallback() {
                        @Override public void onAdLoaded(@NonNull InterstitialAd ad) { interstitialAd = ad; }
                        @Override public void onAdFailedToLoad(@NonNull LoadAdError e) { interstitialAd = null; }
                    });
        } catch (Exception ignored) {}
    }

    @Override
    public void showInterstitial() {
        if (interstitialAd == null) { loadInterstitial(); return; }
        if (!host.canShowFullScreenAd()) return;   // لا تُكدّس فوق إعلان آخر
        interstitialAd.setFullScreenContentCallback(new FullScreenContentCallback() {
            @Override public void onAdShowedFullScreenContent() { host.onFullScreenAdShown(); }
            @Override public void onAdDismissedFullScreenContent() {
                host.onFullScreenAdFinished(); interstitialAd = null; loadInterstitial();
            }
            @Override public void onAdFailedToShowFullScreenContent(@NonNull AdError e) {
                host.onFullScreenAdFinished(); interstitialAd = null; loadInterstitial();
            }
        });
        interstitialAd.show(act());
    }

    /* ═══════════════════ APP OPEN (بحذر شديد) ═══════════════════ */

    private void loadAppOpen() {
        if (!adsInitialized.get() || appOpenLoading || appOpenAd != null) return;
        appOpenLoading = true;
        try {
            AppOpenAd.load(act(), APP_OPEN_ID, new AdRequest.Builder().build(),
                    new AppOpenAd.AppOpenAdLoadCallback() {
                        @Override public void onAdLoaded(@NonNull AppOpenAd ad) {
                            appOpenAd = ad; appOpenLoading = false;
                        }
                        @Override public void onAdFailedToLoad(@NonNull LoadAdError e) {
                            appOpenAd = null; appOpenLoading = false;
                        }
                    });
        } catch (Exception ignored) { appOpenLoading = false; }
    }

    @Override
    public void onReturnToForeground() {
        if (!adsInitialized.get() || appOpenAd == null || appOpenShowing) { loadAppOpen(); return; }
        if (System.currentTimeMillis() - appOpenLastShown < APP_OPEN_MIN_GAP_MS) return;
        if (host.isInChallenge()) return;          // لا أثناء تحدٍّ حيّ
        if (!host.canShowFullScreenAd()) return;   // لا تُكدّس فوق إعلان أُغلق للتوّ

        try {
            appOpenAd.setFullScreenContentCallback(new FullScreenContentCallback() {
                @Override public void onAdShowedFullScreenContent() {
                    appOpenShowing = true; host.onFullScreenAdShown();
                }
                @Override public void onAdDismissedFullScreenContent() {
                    appOpenShowing = false; appOpenAd = null; appOpenLastShown = System.currentTimeMillis();
                    host.onFullScreenAdFinished();
                    loadAppOpen();
                }
                @Override public void onAdFailedToShowFullScreenContent(@NonNull AdError e) {
                    appOpenShowing = false; appOpenAd = null;
                    host.onFullScreenAdFinished();
                    loadAppOpen();
                }
            });
            appOpenAd.show(act());
        } catch (Exception ignored) {
            appOpenShowing = false; appOpenAd = null; host.onFullScreenAdFinished();
        }
    }

    /* ═══════════════════ BANNER ═══════════════════ */

    @Override
    public View createBanner(int availableWidthPx) {
        if (!adsInitialized.get()) return null;
        bannerView = new AdView(act());
        bannerView.setAdSize(adaptiveSize(availableWidthPx));
        bannerView.setAdUnitId(BANNER_ID);
        return bannerView;
    }

    @Override
    public void loadBanner() {
        try { if (bannerView != null) bannerView.loadAd(new AdRequest.Builder().build()); } catch (Exception ignored) {}
    }

    @Override
    public void destroyBanner() {
        try { if (bannerView != null) bannerView.destroy(); } catch (Exception ignored) {}
    }

    /** حجم بانر متكيّف حسب عرض الشاشة (هاتف صغير → تابلت كبير). */
    @SuppressWarnings("deprecation")
    private AdSize adaptiveSize(int widthPx) {
        try {
            float density = act().getResources().getDisplayMetrics().density;
            int adWidthDp = (int) (widthPx / density);
            if (adWidthDp <= 0) adWidthDp = 320;
            // «مهجورة» منذ الإصدار 25 لا «محذوفة». بديلها getLargeAnchored… يعطي بانراً
            // أكبر يأكل من مساحة اللعبة، فنُبقي الحجم المعتاد عمداً.
            return AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(act(), adWidthDp);
        } catch (Exception e) {
            return AdSize.BANNER;
        }
    }
}
