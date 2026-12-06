package com.deciphertahiro.app;

import android.app.Activity;
import android.view.View;

/**
 * طبقة الإعلانات المجرّدة — لها تنفيذان، ولكل مسار بناء واحد منهما فقط:
 *
 *   src/google/  →  AdMobEngine  : AdMob + UMP + وساطة Unity و Pangle (Google Play)
 *   src/huawei/  →  UnityEngine  : Unity Ads مباشرة، بلا أي مكتبة من Google (AppGallery)
 *
 * MainActivity لا يعرف أيّ شبكة تعمل تحته: يملك الجسور مع JavaScript وحاوية
 * البانر وحارس تراكم الإعلانات، ويفوّض الباقي لهذه الطبقة. لذلك لا يتغيّر
 * شيء في www/ بين المسارين — الأسماء AndroidAds / AndroidConsent واحدة.
 */
public abstract class AdsEngine {

    /** ما يقدّمه MainActivity للطبقة. */
    public interface Host {
        Activity activity();
        void evalJs(String code);
        /** حارس تراكم الإعلانات المشترك بين كل الصيغ بملء الشاشة. */
        boolean canShowFullScreenAd();
        void onFullScreenAdShown();
        void onFullScreenAdFinished();
        /** هل الويب داخل تحدٍّ حيّ الآن؟ */
        boolean isInChallenge();
    }

    protected final Host host;

    protected AdsEngine(Host host) { this.host = host; }

    /** فحص الموافقة ثم التهيئة. يُستدعى مرّة واحدة من onCreate. */
    public abstract void start();

    /** هل يجوز طلب الإعلانات الآن؟ */
    public abstract boolean isReady();

    /** إعلان مكافأة. النتيجة تُبلَّغ للويب عبر onRewardEarned / onRewardFailed. */
    public abstract void showRewarded(String rewardKey);

    /** إعلان بيني — من شاشة النتائج فقط، لا أثناء اللعب. */
    public abstract void showInterstitial();

    /** ينشئ عرض البانر (دون تحميل). يُستدعى مرّة واحدة. null = لا بانر. */
    public abstract View createBanner(int availableWidthPx);

    /** يحمّل البانر بعد إضافته إلى الشاشة. */
    public abstract void loadBanner();

    public abstract void destroyBanner();

    /** عودة التطبيق إلى الواجهة (ليس أول تشغيل). */
    public void onReturnToForeground() {}

    public abstract boolean isPrivacyOptionsAvailable();

    public abstract void openPrivacyOptions();

    /* ── أدوات مشتركة: نفس الرسائل التي يفهمها www/index.html ── */

    protected static String js(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("'", "\\'");
    }

    protected void rewardEarned(String key) {
        host.evalJs("if(window.onRewardEarned)window.onRewardEarned('" + js(key) + "');");
    }

    protected void rewardFailed(String key, String reason) {
        host.evalJs("if(window.onRewardFailed)window.onRewardFailed('" + js(key) + "','" + js(reason) + "');");
    }

    protected void adsReady() {
        host.evalJs("if(window.onAdsReady)window.onAdsReady();");
    }

    protected void privacyState(boolean available) {
        host.evalJs("window.__umpPrivacyAvailable=" + available + ";"
                  + "if(window.onUmpPrivacyState)window.onUmpPrivacyState(" + available + ");");
    }
}
