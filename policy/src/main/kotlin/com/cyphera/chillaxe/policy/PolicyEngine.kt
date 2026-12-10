package com.cyphera.chillaxe.policy

/** One quiet line for the home screen. Lower [priority] wins when there are several. */
sealed class Notice(val priority: Int) {
    data object SiteFilterDown : Notice(0)
    data object UsageAccessMissing : Notice(1)
    data class NewAppPaused(val label: String) : Notice(2)
    data class NewBrowserLimited(val label: String) : Notice(3)
}

data class PolicyInput(
    /** Every installed launchable app (the platform layer excludes Chillaxe itself). */
    val installed: List<AppInfo>,
    /** Stored rules by package. Apps without a rule are new and get classified. */
    val rules: Map<String, AppRule>,
    /** Foreground time today per package, or null when Usage Access is missing. */
    val usageMs: Map<String, Long>?,
    /** Never suspended or uninstalled: Chillaxe, dialer, SMS, keyboards, Settings, Play. */
    val protected: Set<String>,
    /** Packages Chillaxe suspended earlier and hasn't released yet. */
    val previouslySuspended: Set<String>,
    /** False until onboarding is complete: nothing is enforced before that. */
    val enforcing: Boolean,
)

data class PolicyOutput(
    /** The complete set that should be suspended right now (idempotent to re-apply). */
    val suspend: Set<String>,
    /** Suspended earlier by Chillaxe and no longer should be. */
    val unsuspend: Set<String>,
    val uninstall: Set<String>,
    /** Rules for apps seen for the first time; the caller stores them. */
    val newRules: List<AppRule>,
    val notices: List<Notice>,
    /** Time left today for each Limited app, in ms (0 when out of time). */
    val remainingMs: Map<String, Long>,
) {
    companion object {
        val NOTHING = PolicyOutput(emptySet(), emptySet(), emptySet(), emptyList(), emptyList(), emptyMap())
    }
}

/**
 * The pure decision core. Takes the world as it is and returns what to do.
 * No Android types, no I/O, so every rule can be unit-tested.
 */
object PolicyEngine {

    fun evaluate(input: PolicyInput): PolicyOutput {
        if (!input.enforcing) {
            // Before onboarding finishes nothing is enforced, but anything we did suspend is released.
            return PolicyOutput.NOTHING.copy(unsuspend = input.previouslySuspended)
        }
        val suspend = HashSet<String>()
        val uninstall = HashSet<String>()
        val newRules = ArrayList<AppRule>()
        val notices = ArrayList<Notice>()
        val remaining = HashMap<String, Long>()
        val installedPkgs = input.installed.mapTo(HashSet()) { it.pkg }

        if (input.usageMs == null) notices.add(Notice.UsageAccessMissing)

        for (app in input.installed) {
            if (app.pkg in input.protected) continue
            var stored = input.rules[app.pkg]
            if (stored == null) {
                val placement = Classifier.classifyNewInstall(app)
                stored = placement.rule
                newRules.add(stored)
                when (placement.reason) {
                    PlacementReason.SOCIAL -> notices.add(Notice.NewAppPaused(app.label))
                    PlacementReason.BROWSER -> notices.add(Notice.NewBrowserLimited(app.label))
                    else -> Unit
                }
            }
            val rule = Classifier.effective(app.pkg, stored) ?: continue
            when (rule.bucket) {
                Bucket.ALLOWED -> Unit
                Bucket.BANNED -> suspend.add(app.pkg)
                Bucket.HARD_BANNED -> {
                    // Suspend too, so it's unusable even if the uninstall fails or is slow.
                    suspend.add(app.pkg)
                    uninstall.add(app.pkg)
                }
                Bucket.LIMITED -> {
                    val used = input.usageMs?.get(app.pkg)
                    // Fail closed: without usage data every Limited app is out of time.
                    val left = if (input.usageMs == null) 0L else (rule.limitMs - (used ?: 0L)).coerceAtLeast(0L)
                    remaining[app.pkg] = left
                    if (left <= 0L) suspend.add(app.pkg)
                }
            }
        }

        val unsuspend = input.previouslySuspended.filterTo(HashSet()) { it !in suspend && it in installedPkgs }
        // Protected packages that were somehow suspended (e.g. became the default SMS app) are released.
        unsuspend.addAll(input.previouslySuspended.filter { it in input.protected })
        return PolicyOutput(
            suspend = suspend,
            unsuspend = unsuspend,
            uninstall = uninstall,
            newRules = newRules,
            notices = notices.sortedBy { it.priority },
            remainingMs = remaining,
        )
    }
}
