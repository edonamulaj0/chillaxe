package com.cyphera.chillaxe.policy

/** Why an app got the bucket it got. Drives copy on the review screen and notices. */
enum class PlacementReason { DEFAULT, HARD_BAN, SOCIAL, BROWSER, YOUTUBE }

data class Placement(val rule: AppRule, val reason: PlacementReason)

object Classifier {

    /** Suggested buckets for the onboarding review screen. */
    fun suggestForOnboarding(app: AppInfo): Placement = when {
        HardBans.isHardBanned(app.pkg) -> Placement(AppRule(app.pkg, Bucket.HARD_BANNED), PlacementReason.HARD_BAN)
        app.isSocialCategory -> Placement(AppRule(app.pkg, Bucket.BANNED), PlacementReason.SOCIAL)
        app.pkg == KnownApps.YOUTUBE -> Placement(AppRule(app.pkg, Bucket.BANNED), PlacementReason.YOUTUBE)
        isBrowser(app) -> browser(app)
        else -> Placement(AppRule(app.pkg, Bucket.ALLOWED), PlacementReason.DEFAULT)
    }

    /**
     * Bucket for an app that appears after onboarding. New apps default to Allowed,
     * except hard bans, apps in the social category (Banned), and browsers
     * (Limited, so a new browser can't sidestep the browser time limit).
     */
    fun classifyNewInstall(app: AppInfo): Placement = when {
        HardBans.isHardBanned(app.pkg) -> Placement(AppRule(app.pkg, Bucket.HARD_BANNED), PlacementReason.HARD_BAN)
        app.isSocialCategory -> Placement(AppRule(app.pkg, Bucket.BANNED), PlacementReason.SOCIAL)
        isBrowser(app) -> browser(app)
        else -> Placement(AppRule(app.pkg, Bucket.ALLOWED), PlacementReason.DEFAULT)
    }

    fun isBrowser(app: AppInfo): Boolean = app.isBrowser || app.pkg in KnownApps.BROWSERS

    private fun browser(app: AppInfo) =
        Placement(AppRule(app.pkg, Bucket.LIMITED, Limits.BROWSER_DEFAULT_MINUTES), PlacementReason.BROWSER)

    /**
     * The bucket that is actually enforced. The source-code hard-ban list always wins,
     * whatever is stored. A stored HARD_BANNED for a package that is no longer on the
     * list falls back to Banned, the safe direction.
     */
    fun effective(pkg: String, stored: AppRule?): AppRule? = when {
        HardBans.isHardBanned(pkg) -> AppRule(pkg, Bucket.HARD_BANNED)
        stored?.bucket == Bucket.HARD_BANNED -> AppRule(pkg, Bucket.BANNED)
        else -> stored
    }
}
