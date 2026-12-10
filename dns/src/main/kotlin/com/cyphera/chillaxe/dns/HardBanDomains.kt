package com.cyphera.chillaxe.dns

/**
 * HARD-BANNED SITES.
 *
 * Every domain here, and every subdomain of it, is blocked in every browser and
 * app on the phone. They cannot be removed from inside Chillaxe: only by changing
 * this file and building a new version.
 *
 * The list covers the main site, short-link domains and the CDN domains that
 * serve each service's images and video, so embeds and in-app browsers fail too.
 */
object HardBanDomains {
    val DOMAINS: Set<String> = setOf(
        // Instagram and Threads
        "instagram.com", "cdninstagram.com", "instagr.am", "ig.me",
        "threads.net", "threads.com",
        // Facebook and Messenger
        "facebook.com", "facebook.net", "fb.com", "fb.me", "fb.watch", "fbcdn.net", "fbsbx.com",
        "messenger.com", "m.me",
        // TikTok
        "tiktok.com", "tiktokv.com", "tiktokv.us", "tiktokcdn.com", "tiktokcdn-us.com",
        "tiktokw.us", "ttwstatic.com", "musical.ly",
        // Snapchat
        "snapchat.com", "snap.com", "sc-cdn.net", "snapads.com",
        // X / Twitter
        "x.com", "twitter.com", "twimg.com", "t.co", "twttr.com",
        // Reddit
        "reddit.com", "redd.it", "redditmedia.com", "redditstatic.com",
        // Pinterest
        "pinterest.com", "pinimg.com", "pin.it",
        // Tumblr
        "tumblr.com",
        // Bluesky
        "bsky.app", "bsky.social", "bsky.network",
        // BeReal
        "bereal.com", "bere.al",
    )
}

/**
 * Always allowed, even if a block rule matches. These win over everything so
 * messaging keeps working. If a Meta hostname turns out to be essential for
 * WhatsApp, add that exact hostname here (never a whole Meta domain) and
 * document it in the README.
 */
object AlwaysAllowedDomains {
    val DOMAINS: Set<String> = setOf(
        "whatsapp.com", "whatsapp.net", "wa.me", "whatsapp.biz",
        "viber.com", "viber.io",
    )
}

/**
 * Known DNS-over-HTTPS / DNS-over-TLS resolver hostnames. Answering these with
 * 0.0.0.0 makes browsers fall back to the system resolver (which is ours).
 */
object DohDomains {
    val DOMAINS: Set<String> = setOf(
        "cloudflare-dns.com", "one.one.one.one",
        "dns.google", "dns.google.com",
        "dns.quad9.net", "dns9.quad9.net", "dns10.quad9.net", "dns11.quad9.net",
        "doh.opendns.com", "doh.familyshield.opendns.com",
        "dns.nextdns.io",
        "doh.cleanbrowsing.org",
        "dns.adguard-dns.com", "unfiltered.adguard-dns.com", "family.adguard-dns.com", "dns.adguard.com",
        "doh.mullvad.net", "dns.mullvad.net",
        "dns.controld.com", "freedns.controld.com",
        "doh.dns.sb", "dns0.eu", "doh.libredns.gr", "dns.switch.ch",
    )

    /**
     * IP-literal resolvers. Routed into the tunnel: plain DNS (port 53) to them is
     * filtered like any other query, everything else (DoH on 443, DoT on 853) is refused.
     */
    val IPV4: List<String> = listOf(
        "1.1.1.1", "1.0.0.1", "1.1.1.2", "1.0.0.2", "1.1.1.3", "1.0.0.3",
        "8.8.8.8", "8.8.4.4",
        "9.9.9.9", "149.112.112.112", "9.9.9.10", "149.112.112.10", "9.9.9.11", "149.112.112.11",
        "208.67.222.222", "208.67.220.220",
        "94.140.14.14", "94.140.15.15",
    )
    val IPV6: List<String> = listOf(
        "2606:4700:4700::1111", "2606:4700:4700::1001",
        "2001:4860:4860::8888", "2001:4860:4860::8844",
        "2620:fe::fe", "2620:fe::9",
        "2620:119:35::35", "2620:119:53::53",
        "2a10:50c0::ad1:ff", "2a10:50c0::ad2:ff",
    )
}
