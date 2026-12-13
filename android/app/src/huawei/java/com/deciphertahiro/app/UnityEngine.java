package com.deciphertahiro.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;

import com.unity3d.ads.IUnityAdsInitializationListener;
import com.unity3d.ads.IUnityAdsLoadListener;
import com.unity3d.ads.IUnityAdsShowListener;
import com.unity3d.ads.UnityAds;
import com.unity3d.ads.UnityAdsLoadOptions;
import com.unity3d.ads.UnityAdsShowOptions;
import com.unity3d.ads.metadata.MetaData;
import com.unity3d.services.banners.BannerErrorInfo;
import com.unity3d.services.banners.BannerView;
import com.unity3d.services.banners.UnityBannerSize;

import java.util.Locale;

/**
 * مسار هواوي / AppGallery — Unity Ads مباشرة، بلا أي مكتبة من Google.
 *
 * أجهزة هواوي الحديثة بلا خدمات Google Play، فلا يعمل عليها AdMob ولا UMP.
 * هذا المسار لا يحمل أيّاً منهما: لا play-services-ads، ولا UMP، ولا Firebase Java.
 *
 * الإعداد في android/app/build.gradle (flavor «huawei»):
 *   UNITY_GAME_ID · UNITY_BANNER · UNITY_INTERSTITIAL · UNITY_REWARDED
 *
 * لماذا الواجهة «القديمة» لـ Unity؟ Unity أطلق في 4.19 واجهة جديدة ما زالت
 * موسومة «تجريبية» (@UnityAdsExperimental)، وأبقى القديمة — الموثّقة
 * والمستقرّة — حتى الإصدار 5.0. الإصدار مثبَّت عند 4.22.0 بالضبط في
 * build.gradle، فلا يتسلّل 5.0 الذي يحذفها.
 *
 * الموافقة: لا UMP هنا، فنسأل المستخدم بأنفسنا مرّة واحدة قبل أي طلب
 * إعلاني. الرفض لا يمنع اللعب ولا الإعلانات — يجعلها غير مخصّصة فقط.
 */
@SuppressWarnings("deprecation")
public class UnityEngine extends AdsEngine {

    private static final String PREFS        = "dt_ads";
    private static final String KEY_CONSENT  = "personalized_consent";   // "granted" | "denied"

    private volatile boolean initialized = false;
    private volatile boolean initStarted = false;
    private volatile boolean interstitialLoaded = false;
    private volatile boolean interstitialLoading = false;
    private volatile boolean consentDialogShowing = false;

    private BannerView bannerView;

    UnityEngine(Host host) { super(host); }

    private Activity act() { return host.activity(); }

    /* ═══════════════════ الموافقة ═══════════════════ */

    private SharedPreferences prefs() {
        return act().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** null = لم يقرّر بعد */
    private Boolean storedConsent() {
        String v = prefs().getString(KEY_CONSENT, null);
        if ("granted".equals(v)) return Boolean.TRUE;
        if ("denied".equals(v))  return Boolean.FALSE;
        return null;
    }

    /**
     * ينقل القرار إلى Unity. يُستدعى قبل التهيئة (كما يشترط Unity)، وبعد كل
     * تغيير من زرّ الخصوصية فيسري على الطلبات التالية.
     *   gdpr.consent    — أوروبا (GDPR)
     *   privacy.consent — الولايات الأمريكية (CCPA وأمثاله)
     */
    private void applyConsent(boolean granted) {
        try {
            MetaData gdpr = new MetaData(act());
            gdpr.set("gdpr.consent", granted);
            gdpr.commit();
            MetaData us = new MetaData(act());
            us.set("privacy.consent", granted);
            us.commit();
        } catch (Exception ignored) {}
    }

    @Override
    public void start() {
        Boolean c = storedConsent();
        if (c == null) {
            showConsentDialog(true);
        } else {
            applyConsent(c);
            privacyState(true);
            initUnity();
        }
    }

    @Override public boolean isPrivacyOptionsAvailable() { return storedConsent() != null; }

    @Override public void openPrivacyOptions() { showConsentDialog(false); }

    private void showConsentDialog(final boolean initAfter) {
        if (consentDialogShowing) return;
        final String[] t = consentTexts();
        try {
            consentDialogShowing = true;
            new AlertDialog.Builder(act())
                    .setTitle(t[0])
                    .setMessage(t[1])
                    .setCancelable(false)
                    .setPositiveButton(t[2], (d, w) -> decide(true, initAfter))
                    .setNegativeButton(t[3], (d, w) -> decide(false, initAfter))
                    .show();
        } catch (Exception e) {
            // تعذّر عرض النافذة: الأسلم إعلانات غير مخصّصة، دون حفظ قرار لم يُتّخذ
            consentDialogShowing = false;
            applyConsent(false);
            if (initAfter) initUnity();
        }
    }

    private void decide(boolean granted, boolean initAfter) {
        consentDialogShowing = false;
        try { prefs().edit().putString(KEY_CONSENT, granted ? "granted" : "denied").apply(); } catch (Exception ignored) {}
        applyConsent(granted);
        privacyState(true);
        if (initAfter) initUnity();
    }

    /** العنوان، النصّ، زرّ الموافقة، زرّ الرفض — بلغة الجهاز (7 لغات كاللعبة). */
    private static String[] consentTexts() {
        String lang = Locale.getDefault().getLanguage();
        switch (lang) {
            case "ar": return new String[]{
                "خصوصية الإعلانات",
                "تعرض اللعبة إعلانات من Unity Ads لتبقى مجانية.\n\n"
              + "هل تسمح باستعمال بيانات جهازك لعرض إعلانات تناسب اهتماماتك؟\n\n"
              + "إن رفضت فستظهر إعلانات غير مخصّصة، ولن يتأثّر اللعب. "
              + "يمكنك تغيير اختيارك في أي وقت من زرّ «خيارات الخصوصية».",
                "أوافق", "إعلانات غير مخصّصة"};
            case "fr": return new String[]{
                "Confidentialité des publicités",
                "Le jeu affiche des publicités Unity Ads pour rester gratuit.\n\n"
              + "Autorisez-vous l’utilisation des données de votre appareil pour des publicités personnalisées ?\n\n"
              + "Si vous refusez, les publicités seront non personnalisées et le jeu ne change pas. "
              + "Vous pouvez modifier ce choix à tout moment via « Options de confidentialité ».",
                "J’accepte", "Publicités non personnalisées"};
            case "es": return new String[]{
                "Privacidad de los anuncios",
                "El juego muestra anuncios de Unity Ads para seguir siendo gratuito.\n\n"
              + "¿Permites usar los datos de tu dispositivo para mostrar anuncios personalizados?\n\n"
              + "Si lo rechazas, los anuncios no serán personalizados y el juego no cambia. "
              + "Puedes cambiarlo en cualquier momento en «Opciones de privacidad».",
                "Acepto", "Anuncios no personalizados"};
            case "tr": return new String[]{
                "Reklam gizliliği",
                "Oyun, ücretsiz kalmak için Unity Ads reklamları gösterir.\n\n"
              + "Kişiselleştirilmiş reklamlar için cihaz verilerinizin kullanılmasına izin veriyor musunuz?\n\n"
              + "Reddederseniz reklamlar kişiselleştirilmez ve oyun etkilenmez. "
              + "Seçiminizi istediğiniz zaman «Gizlilik seçenekleri» düğmesinden değiştirebilirsiniz.",
                "Kabul ediyorum", "Kişiselleştirilmemiş reklamlar"};
            case "zh": return new String[]{
                "广告隐私",
                "本游戏展示 Unity Ads 广告以保持免费。\n\n"
              + "您是否允许使用设备数据来展示个性化广告？\n\n"
              + "若拒绝，将展示非个性化广告，游戏不受影响。您可随时通过“隐私选项”更改。",
                "同意", "非个性化广告"};
            case "de": return new String[]{
                "Werbe-Datenschutz",
                "Das Spiel zeigt Unity-Ads-Werbung, um kostenlos zu bleiben.\n\n"
              + "Erlauben Sie die Nutzung Ihrer Gerätedaten für personalisierte Werbung?\n\n"
              + "Wenn Sie ablehnen, erscheint nicht personalisierte Werbung; das Spiel bleibt gleich. "
              + "Sie können Ihre Wahl jederzeit unter „Datenschutzoptionen“ ändern.",
                "Zustimmen", "Nicht personalisierte Werbung"};
            default: return new String[]{
                "Ad privacy",
                "This game shows Unity Ads to stay free.\n\n"
              + "Do you allow your device data to be used to show personalized ads?\n\n"
              + "If you decline, ads will be non-personalized and the game is not affected. "
              + "You can change this at any time from “Privacy options”.",
                "I agree", "Non-personalized ads"};
        }
    }

    /* ═══════════════════ التهيئة ═══════════════════ */

    private void initUnity() {
        if (initStarted) return;
        initStarted = true;
        try {
            UnityAds.initialize(act().getApplicationContext(), BuildConfig.UNITY_GAME_ID,
                    BuildConfig.DEBUG,   // وضع الاختبار في نسخ debug فقط
                    new IUnityAdsInitializationListener() {
                        public void onInitializationComplete() {
                            initialized = true;
                            act().runOnUiThread(() -> {
                                loadInterstitial();
                                adsReady();
                            });
                        }
                        public void onInitializationFailed(UnityAds.UnityAdsInitializationError error,
                                                           String message) {
                            initialized = false;
                            initStarted = false;   // يُسمح بمحاولة لاحقة
                        }
                    });
        } catch (Exception e) {
            initStarted = false;
        }
    }

    @Override public boolean isReady() { return initialized; }

    /* ═══════════════════ المكافأة ═══════════════════ */

    @Override
    public void showRewarded(final String rewardKey) {
        if (!initialized) { rewardFailed(rewardKey, "not_ready"); return; }
        // Unity لا يملك صيغة «Rewarded Interstitial»: كل المفاتيح → وحدة المكافأة الواحدة
        final String placement = BuildConfig.UNITY_REWARDED;
        UnityAds.load(placement, new UnityAdsLoadOptions(), new IUnityAdsLoadListener() {
            public void onUnityAdsAdLoaded(String placementId) {
                act().runOnUiThread(() -> UnityAds.show(act(), placementId, new UnityAdsShowOptions(),
                        new IUnityAdsShowListener() {
                            public void onUnityAdsShowStart(String id) { host.onFullScreenAdShown(); }
                            public void onUnityAdsShowClick(String id) {}
                            public void onUnityAdsShowFailure(String id, UnityAds.UnityAdsShowError error,
                                                              String message) {
                                host.onFullScreenAdFinished();
                                rewardFailed(rewardKey, "show_failed");
                            }
                            public void onUnityAdsShowComplete(String id,
                                                               UnityAds.UnityAdsShowCompletionState state) {
                                host.onFullScreenAdFinished();
                                if (state == UnityAds.UnityAdsShowCompletionState.COMPLETED) {
                                    rewardEarned(rewardKey);
                                } else {
                                    rewardFailed(rewardKey, "skipped");   // لا مكافأة لإعلان لم يكتمل
                                }
                            }
                        }));
            }
            public void onUnityAdsFailedToLoad(String placementId, UnityAds.UnityAdsLoadError error,
                                               String message) {
                rewardFailed(rewardKey, "no_fill");
            }
        });
    }

    /* ═══════════════════ البيني ═══════════════════ */

    private void loadInterstitial() {
        if (!initialized || interstitialLoaded || interstitialLoading) return;
        interstitialLoading = true;
        try {
            UnityAds.load(BuildConfig.UNITY_INTERSTITIAL, new UnityAdsLoadOptions(), new IUnityAdsLoadListener() {
                public void onUnityAdsAdLoaded(String placementId) {
                    interstitialLoading = false; interstitialLoaded = true;
                }
                public void onUnityAdsFailedToLoad(String placementId, UnityAds.UnityAdsLoadError error,
                                                   String message) {
                    interstitialLoading = false; interstitialLoaded = false;
                }
            });
        } catch (Exception e) { interstitialLoading = false; }
    }

    @Override
    public void showInterstitial() {
        if (!interstitialLoaded) { loadInterstitial(); return; }
        if (!host.canShowFullScreenAd()) return;   // لا تُكدّس فوق إعلان آخر
        interstitialLoaded = false;
        UnityAds.show(act(), BuildConfig.UNITY_INTERSTITIAL, new UnityAdsShowOptions(),
                new IUnityAdsShowListener() {
                    public void onUnityAdsShowStart(String id) { host.onFullScreenAdShown(); }
                    public void onUnityAdsShowClick(String id) {}
                    public void onUnityAdsShowFailure(String id, UnityAds.UnityAdsShowError error,
                                                      String message) {
                        host.onFullScreenAdFinished(); loadInterstitial();
                    }
                    public void onUnityAdsShowComplete(String id,
                                                       UnityAds.UnityAdsShowCompletionState state) {
                        host.onFullScreenAdFinished(); loadInterstitial();
                    }
                });
    }

    // لا App Open في Unity Ads — onReturnToForeground يبقى على سلوكه الافتراضي (لا شيء).

    /* ═══════════════════ البانر ═══════════════════ */

    @Override
    public View createBanner(int availableWidthPx) {
        if (!initialized) return null;
        float density = act().getResources().getDisplayMetrics().density;
        int widthDp = (int) (availableWidthPx / density);
        // مقاسا Unity القياسيان: 320×50 للهاتف، و 728×90 للتابلت
        UnityBannerSize size = widthDp >= 728 ? new UnityBannerSize(728, 90)
                                              : new UnityBannerSize(320, 50);
        bannerView = new BannerView(act(), BuildConfig.UNITY_BANNER, size);
        bannerView.setListener(new BannerView.IListener() {
            public void onBannerLoaded(BannerView v) {}
            public void onBannerShown(BannerView v) {}
            public void onBannerClick(BannerView v) {}
            public void onBannerFailedToLoad(BannerView v, BannerErrorInfo info) {}
            public void onBannerLeftApplication(BannerView v) {}
        });
        return bannerView;
    }

    @Override
    public void loadBanner() {
        try { if (bannerView != null) bannerView.load(); } catch (Exception ignored) {}
    }

    @Override
    public void destroyBanner() {
        try { if (bannerView != null) bannerView.destroy(); } catch (Exception ignored) {}
    }
}
