package com.cyphera.chillaxe.policy

/**
 * The four buckets every launchable app sits in. [strictness] orders them:
 * a move to a higher number is tightening, a move to a lower one is loosening.
 */
enum class Bucket(val label: String, val strictness: Int) {
    ALLOWED("Allowed", 0),
    LIMITED("Limited", 1),
    BANNED("Banned", 2),
    HARD_BANNED("Hard banned", 3),
}

object Limits {
    /** The only daily limits the owner can pick, in minutes. */
    val CHOICES: List<Int> = listOf(5, 10, 15, 20, 30, 45, 60, 90)

    /** Browsers start here, Brave included. */
    const val BROWSER_DEFAULT_MINUTES = 20

    fun isValid(minutes: Int?): Boolean = minutes != null && minutes in CHOICES
}

/** One stored rule. [limitMinutes] is set only for [Bucket.LIMITED]. */
data class AppRule(
    val pkg: String,
    val bucket: Bucket,
    val limitMinutes: Int? = null,
) {
    init {
        require(bucket != Bucket.LIMITED || Limits.isValid(limitMinutes)) { "Limited needs a valid limit" }
        require(bucket == Bucket.LIMITED || limitMinutes == null) { "Only Limited has a limit" }
    }

    val limitMs: Long get() = (limitMinutes ?: 0) * 60_000L
}

/** What the platform tells us about an installed launchable app. */
data class AppInfo(
    val pkg: String,
    val label: String,
    val isSocialCategory: Boolean = false,
    val isBrowser: Boolean = false,
)
