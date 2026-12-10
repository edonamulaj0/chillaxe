package com.cyphera.chillaxe.policy

/**
 * HARD-BANNED APPS.
 *
 * Anything listed here is uninstalled as soon as it appears and can never be
 * allowed from inside Chillaxe. The only way to change this list is to edit this
 * file and build a new version of the app. That is deliberate.
 *
 * Package IDs were checked against Google Play listings in December 2026. Entries
 * marked "regional" are not listed on Play in every country (or are sideloaded),
 * but are known package IDs for the same service.
 */
object HardBans {
    val PACKAGES: Set<String> = setOf(
        // Instagram and Threads
        "com.instagram.android",
        "com.instagram.lite",           // Instagram Lite
        "com.instagram.barcelona",      // Threads
        // TikTok
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",     // regional: TikTok in parts of Asia
        "com.zhiliaoapp.musically.go",  // regional: TikTok Lite
        "com.ss.android.ugc.aweme",     // regional: Douyin (sideloaded)
        // Facebook
        "com.facebook.katana",
        "com.facebook.lite",
        // Snapchat
        "com.snapchat.android",
        // X / Twitter
        "com.twitter.android",
        // Reddit
        "com.reddit.frontpage",
        // Pinterest
        "com.pinterest",
        // Tumblr
        "com.tumblr",
        // BeReal
        "com.bereal.ft",
        // Bluesky
        "xyz.blueskyweb.app",
    )

    fun isHardBanned(pkg: String): Boolean = pkg in PACKAGES
}

/** Packages that get a non-default suggestion during onboarding. */
object KnownApps {
    const val YOUTUBE = "com.google.android.youtube"
    const val BRAVE = "com.brave.browser"

    /** Used alongside the "can open web links" check, in case a browser hides its intent filter. */
    val BROWSERS: Set<String> = setOf(
        BRAVE,
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "org.mozilla.firefox",
        "org.mozilla.firefox_beta",
        "org.mozilla.focus",
        "org.mozilla.fenix",
        "com.opera.browser",
        "com.opera.mini.native",
        "com.opera.gx",
        "com.microsoft.emmx",
        "com.duckduckgo.mobile.android",
        "com.sec.android.app.sbrowser",
        "com.vivaldi.browser",
        "com.kiwibrowser.browser",
        "com.ecosia.android",
        "org.torproject.torbrowser",
        "com.brave.browser_beta",
        "com.brave.browser_nightly",
    )
}
