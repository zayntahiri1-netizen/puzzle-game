package com.deciphertahiro.app;

/** مسار Google Play: AdMob + UMP + وساطة Unity Ads و Pangle. */
final class AdsEngineFactory {
    private AdsEngineFactory() {}

    static AdsEngine create(AdsEngine.Host host) {
        return new AdMobEngine(host);
    }
}
