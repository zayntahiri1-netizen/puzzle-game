package com.deciphertahiro.app;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Gravity;
import android.widget.FrameLayout;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.getcapacitor.BridgeActivity;

/**
 * Decipher Tahiro — MainActivity (مشترك بين مسارَي google و huawei)
 *
 * يملك:
 *  1) الجسور الثلاثة مع JavaScript بأسمائها الثابتة:
 *       AndroidAds · AndroidConsent · AndroidLinks
 *  2) حاوية البانر وتقصير WebView بمقدار ارتفاعه المقيس.
 *  3) حارس تراكم الإعلانات المشترك بين كل الصيغ بملء الشاشة.
 *
 * ويفوّض كل ما يخصّ الشبكة الإعلانية والموافقة إلى AdsEngine، الذي يختلف
 * تنفيذه حسب مسار البناء (انظر AdsEngine.java).
 */
public class MainActivity extends BridgeActivity implements AdsEngine.Host {

    private AdsEngine ads;

    private boolean firstLaunch = true; // تخطَّ أول onResume (cold start)

    // علامة يضبطها كود الويب لإبلاغ الأصلي بحالة التحدي
    private volatile boolean webSaysInChallenge = false;

    /* ── حارس مشترك لكل الإعلانات بملء الشاشة ──────────────────────────
       لكل صيغة إعلانية رايتها وحدها، فلا شيء يمنع تتابعها. وإعلان فتح
       التطبيق يُعرض في onResume — و onResume يقع أيضاً عند إغلاق إعلان
       مكافأة أو بيني، فيظهر إعلانان متتاليان بملء الشاشة. هذا ما تسمّيه
       Google «تراكم الإعلانات» وتعاقب عليه.

       هذه الراية مشتركة بين كل الصيغ في المسارين، ومعها فترة تهدئة تمنع
       عرض أي إعلان بملء الشاشة قبل مرور 45 ثانية على إغلاق سابقه. */
    private volatile boolean fullScreenAdShowing = false;
    private volatile long    fullScreenAdLastEnd = 0L;
    private static final long FULLSCREEN_COOLDOWN_MS = 45L * 1000L;

    // ── Banner ──
    private FrameLayout bannerContainer;
    private boolean bannerVisible = false;
    /** الارتفاع الفعلي للبانر (مع حشوة شريط التنقّل) بالبكسل. */
    private int bannerHeightPx = 0;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ads = AdsEngineFactory.create(this);
        try {
            WebView webView = getBridge().getWebView();
            if (webView != null) {
                webView.addJavascriptInterface(new ConsentBridge(), "AndroidConsent");
                webView.addJavascriptInterface(new AdsBridge(), "AndroidAds");
                webView.addJavascriptInterface(new LinksBridge(), "AndroidLinks");
            }
        } catch (Exception ignored) {}

        ads.start();
    }

    @Override
    public void onResume() {
        super.onResume();
        // أول onResume = أول تشغيل → نتخطّاه. اللاحقة = عودة للتطبيق.
        if (firstLaunch) { firstLaunch = false; return; }
        if (ads != null) ads.onReturnToForeground();
    }

    @Override
    public void onDestroy() {
        try { if (ads != null) ads.destroyBanner(); } catch (Exception ignored) {}
        super.onDestroy();
    }

    /* ═══════════════════ AdsEngine.Host ═══════════════════ */

    @Override public Activity activity() { return this; }

    @Override
    public void evalJs(final String code) {
        try {
            WebView webView = getBridge().getWebView();
            if (webView != null) webView.post(() -> webView.evaluateJavascript(code, null));
        } catch (Exception ignored) {}
    }

    @Override
    public boolean canShowFullScreenAd() {
        if (fullScreenAdShowing) return false;
        return System.currentTimeMillis() - fullScreenAdLastEnd >= FULLSCREEN_COOLDOWN_MS;
    }

    @Override public void onFullScreenAdShown() { fullScreenAdShowing = true; }

    @Override
    public void onFullScreenAdFinished() {
        fullScreenAdShowing = false;
        fullScreenAdLastEnd = System.currentTimeMillis();
    }

    @Override public boolean isInChallenge() { return webSaysInChallenge; }

    /* ═══════════════════ BANNER (مخفي افتراضياً) ═══════════════════

       البانر عنصر أصلي يُرسم «فوق» WebView لا «تحته». لذلك:
         ① نرفعه فوق شريط التنقّل (Android 15/16 يفرض edge-to-edge).
         ② نقيس ارتفاعه الفعلي بعد التحميل، لا نقدّره.
         ③ نُقصّر WebView نفسه بذلك المقدار، فلا يقع أي جزء من الصفحة —
            ولا أي نافذة منبثقة — تحت الإعلان، مهما كان حجم الشاشة.
       ═══════════════════════════════════════════════════════════════ */

    /** يُقصّر WebView بمقدار البانر الظاهر، أو يعيده كاملاً إن أُخفي. */
    private void applyWebViewBottomInset() {
        try {
            WebView wv = getBridge().getWebView();
            if (wv == null) return;
            int target = (bannerVisible && bannerContainer != null
                          && bannerContainer.getVisibility() == View.VISIBLE) ? bannerHeightPx : 0;
            ViewGroup.LayoutParams p = wv.getLayoutParams();
            if (p instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams mp = (ViewGroup.MarginLayoutParams) p;
                if (mp.bottomMargin != target) {
                    mp.bottomMargin = target;
                    wv.setLayoutParams(mp);
                }
            } else if (wv.getParent() instanceof View) {
                // احتياط: إن لم تقبل الحاوية الهوامش، نحشو الحاوية نفسها
                View parent = (View) wv.getParent();
                if (parent.getPaddingBottom() != target) {
                    parent.setPadding(parent.getPaddingLeft(), parent.getPaddingTop(),
                                      parent.getPaddingRight(), target);
                }
            }
        } catch (Exception ignored) {}
    }

    /** عرض نافذة المحتوى الفعلي بالبكسل (لحساب حجم البانر). */
    private int availableWidthPx() {
        int widthPx = getResources().getDisplayMetrics().widthPixels;
        try {
            View content = findViewById(android.R.id.content);
            if (content != null && content.getWidth() > 0) widthPx = content.getWidth();
        } catch (Exception ignored) {}
        return widthPx;
    }

    private void showBanner() {
        if (ads == null || !ads.isReady()) return;
        runOnUiThread(() -> {
            try {
                if (bannerContainer == null) {
                    View adView = ads.createBanner(availableWidthPx());
                    if (adView == null) return;

                    bannerContainer = new FrameLayout(this);
                    // لون اللعبة خلف البانر وخلف شريط التنقّل، بدل شفافية تُظهر ما تحتها
                    bannerContainer.setBackgroundColor(0xFF1A0D2E);
                    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.gravity = Gravity.BOTTOM;
                    FrameLayout.LayoutParams adLp = new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    adLp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
                    bannerContainer.addView(adView, adLp);

                    // ① فوق شريط التنقّل. لا نستهلك الـ insets كي تصل كما هي إلى WebView.
                    ViewCompat.setOnApplyWindowInsetsListener(bannerContainer, (v, insets) -> {
                        Insets bars = insets.getInsets(
                                WindowInsetsCompat.Type.systemBars()
                              | WindowInsetsCompat.Type.displayCutout());
                        v.setPadding(bars.left, 0, bars.right, bars.bottom);
                        return insets;
                    });

                    // ② كلما تغيّر الارتفاع الفعلي أعد قياس WebView — القياس لا التقدير.
                    bannerContainer.addOnLayoutChangeListener(
                            (v, l, t, r, b, ol, ot, orr, ob) -> {
                                int h = b - t;
                                if (h != bannerHeightPx) {
                                    bannerHeightPx = h;
                                    v.post(this::applyWebViewBottomInset);
                                }
                            });

                    addContentView(bannerContainer, lp);
                    ViewCompat.requestApplyInsets(bannerContainer);
                    ads.loadBanner();
                }
                bannerContainer.setVisibility(View.VISIBLE);
                bannerVisible = true;
                bannerContainer.post(this::applyWebViewBottomInset);
            } catch (Exception ignored) {}
        });
    }

    private void hideBanner() {
        runOnUiThread(() -> {
            try { if (bannerContainer != null) bannerContainer.setVisibility(View.GONE); } catch (Exception ignored) {}
            bannerVisible = false;
            // أعد WebView إلى ارتفاعه الكامل — أثناء اللعب تُستعمل الشاشة كلها
            applyWebViewBottomInset();
        });
    }

    /* ═══════════════════ JS BRIDGES — الأسماء ثابتة في المسارين ═══════════════════ */

    /** جسر الموافقة (لزر الخصوصية). */
    private class ConsentBridge {
        @JavascriptInterface public void openPrivacyOptions() { runOnUiThread(() -> ads.openPrivacyOptions()); }
        @JavascriptInterface public boolean isPrivacyOptionsAvailable() { return ads != null && ads.isPrivacyOptionsAvailable(); }
    }

    /**
     * فتح الروابط القانونية (الخصوصية، البنود، حذف البيانات) في متصفّح
     * الجهاز خارج التطبيق. نقبل https فقط حتى لا يُستغلّ الجسر لإطلاق نوايا أخرى.
     */
    private class LinksBridge {
        @JavascriptInterface public void openExternal(String url) {
            if (url == null) return;
            final String u = url.trim();
            if (!u.startsWith("https://")) return;
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(u));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    i.addCategory(Intent.CATEGORY_BROWSABLE);
                    startActivity(i);
                } catch (Exception ignored) {}
            });
        }
    }

    /** جسر الإعلانات (لأزرار اكسب العملات + شاشة النتائج + البانر). */
    private class AdsBridge {
        @JavascriptInterface public void showRewarded(String rewardKey) { runOnUiThread(() -> ads.showRewarded(rewardKey)); }
        @JavascriptInterface public void showInterstitial() { runOnUiThread(() -> ads.showInterstitial()); }
        @JavascriptInterface public boolean isReady() { return ads != null && ads.isReady(); }
        @JavascriptInterface public void showBanner() { MainActivity.this.showBanner(); }
        @JavascriptInterface public void hideBanner() { MainActivity.this.hideBanner(); }
        // إبلاغ الأصلي بحالة التحدي (لمنع App Open أثناء اللعب)
        @JavascriptInterface public void setInChallenge(boolean v) { webSaysInChallenge = v; }
    }
}
