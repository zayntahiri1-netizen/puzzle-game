package com.deciphertahiro.app;

/** مسار هواوي / AppGallery: Unity Ads مباشرة، بلا أي مكتبة من Google. */
final class AdsEngineFactory {
    private AdsEngineFactory() {}

    static AdsEngine create(AdsEngine.Host host) {
        return new UnityEngine(host);
    }
}
