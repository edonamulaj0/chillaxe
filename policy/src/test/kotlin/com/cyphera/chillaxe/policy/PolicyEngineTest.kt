package com.cyphera.chillaxe.policy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyEngineTest {

    private val notes = AppInfo("com.example.notes", "Notes")
    private val anki = AppInfo("com.ichi2.anki", "Anki")
    private val games = AppInfo("com.example.games", "Games")
    private val instagram = AppInfo("com.instagram.android", "Instagram", isSocialCategory = true)
    private val newSocial = AppInfo("com.example.chirp", "Chirp", isSocialCategory = true)
    private val dialer = AppInfo("com.google.android.dialer", "Phone")
    private val keyboard = AppInfo("com.google.android.inputmethod.latin", "Gboard")

    private val protected = setOf(dialer.pkg, keyboard.pkg, "com.android.settings", "com.android.vending")

    private fun input(
        installed: List<AppInfo>,
        rules: List<AppRule>,
        usage: Map<String, Long>? = emptyMap(),
        previouslySuspended: Set<String> = emptySet(),
        enforcing: Boolean = true,
    ) = PolicyInput(
        installed = installed,
        rules = rules.associateBy { it.pkg },
        usageMs = usage,
        protected = protected,
        previouslySuspended = previouslySuspended,
        enforcing = enforcing,
    )

    // --- Classification of new apps ---

    @Test fun newAppDefaultsToAllowed() {
        val out = PolicyEngine.evaluate(input(listOf(notes), emptyList()))
        assertEquals(listOf(AppRule(notes.pkg, Bucket.ALLOWED)), out.newRules)
        assertTrue(out.suspend.isEmpty())
        assertTrue(out.notices.isEmpty())
    }

    @Test fun newHardBannedAppIsUninstalledAndSuspended() {
        val out = PolicyEngine.evaluate(input(listOf(instagram), emptyList()))
        assertEquals(setOf(instagram.pkg), out.uninstall)
        assertTrue(instagram.pkg in out.suspend)
        assertEquals(Bucket.HARD_BANNED, out.newRules.single().bucket)
        // Hard bans are not announced as "looks like social media".
        assertTrue(out.notices.none { it is Notice.NewAppPaused })
    }

    @Test fun newSocialAppIsBannedWithNotice() {
        val out = PolicyEngine.evaluate(input(listOf(newSocial), emptyList()))
        assertEquals(AppRule(newSocial.pkg, Bucket.BANNED), out.newRules.single())
        assertTrue(newSocial.pkg in out.suspend)
        assertTrue(out.uninstall.isEmpty())
        assertEquals(listOf(Notice.NewAppPaused("Chirp")), out.notices)
    }

    @Test fun newBrowserIsLimitedToTwentyMinutes() {
        val firefox = AppInfo("org.mozilla.firefox", "Firefox", isBrowser = true)
        val out = PolicyEngine.evaluate(input(listOf(firefox), emptyList()))
        assertEquals(AppRule(firefox.pkg, Bucket.LIMITED, 20), out.newRules.single())
        assertEquals(listOf(Notice.NewBrowserLimited("Firefox")), out.notices)
    }

    @Test fun onboardingSuggestions() {
        assertEquals(Bucket.HARD_BANNED, Classifier.suggestForOnboarding(instagram).rule.bucket)
        assertEquals(Bucket.BANNED, Classifier.suggestForOnboarding(newSocial).rule.bucket)
        assertEquals(Bucket.BANNED, Classifier.suggestForOnboarding(AppInfo(KnownApps.YOUTUBE, "YouTube")).rule.bucket)
        assertEquals(
            AppRule(KnownApps.BRAVE, Bucket.LIMITED, 20),
            Classifier.suggestForOnboarding(AppInfo(KnownApps.BRAVE, "Brave")).rule,
        )
        assertEquals(
            AppRule("com.android.chrome", Bucket.LIMITED, 20),
            Classifier.suggestForOnboarding(AppInfo("com.android.chrome", "Chrome", isBrowser = true)).rule,
        )
        assertEquals(Bucket.ALLOWED, Classifier.suggestForOnboarding(notes).rule.bucket)
    }

    @Test fun storedRuleWinsOverClassification() {
        val out = PolicyEngine.evaluate(input(listOf(newSocial), listOf(AppRule(newSocial.pkg, Bucket.ALLOWED))))
        assertTrue(out.newRules.isEmpty())
        assertTrue(out.suspend.isEmpty())
    }

    @Test fun hardBanOverridesAStoredAllowedRule() {
        val out = PolicyEngine.evaluate(input(listOf(instagram), listOf(AppRule(instagram.pkg, Bucket.ALLOWED))))
        assertEquals(setOf(instagram.pkg), out.uninstall)
    }

    @Test fun storedHardBanNoLongerInSourceFallsBackToBanned() {
        val out = PolicyEngine.evaluate(input(listOf(games), listOf(AppRule(games.pkg, Bucket.HARD_BANNED))))
        assertTrue(games.pkg in out.suspend)
        assertTrue(out.uninstall.isEmpty())
    }

    // --- Buckets and suspension ---

    @Test fun bannedIsSuspendedAndAllowedIsNot() {
        val out = PolicyEngine.evaluate(
            input(listOf(notes, games), listOf(AppRule(notes.pkg, Bucket.ALLOWED), AppRule(games.pkg, Bucket.BANNED))),
        )
        assertEquals(setOf(games.pkg), out.suspend)
    }

    @Test fun nothingIsEnforcedBeforeOnboarding() {
        val out = PolicyEngine.evaluate(
            input(listOf(instagram, games), listOf(AppRule(games.pkg, Bucket.BANNED)), enforcing = false),
        )
        assertTrue(out.suspend.isEmpty())
        assertTrue(out.uninstall.isEmpty())
        assertTrue(out.newRules.isEmpty())
    }

    @Test fun movingOutOfBannedUnsuspends() {
        val out = PolicyEngine.evaluate(
            input(listOf(games), listOf(AppRule(games.pkg, Bucket.ALLOWED)), previouslySuspended = setOf(games.pkg)),
        )
        assertEquals(setOf(games.pkg), out.unsuspend)
    }

    @Test fun unsuspendSkipsPackagesThatAreGone() {
        val out = PolicyEngine.evaluate(input(listOf(notes), emptyList(), previouslySuspended = setOf("gone.pkg")))
        assertFalse("gone.pkg" in out.unsuspend)
    }

    // --- Protected apps ---

    @Test fun protectedAppsAreNeverSuspendedOrUninstalled() {
        val rules = listOf(AppRule(dialer.pkg, Bucket.BANNED), AppRule(keyboard.pkg, Bucket.LIMITED, 5))
        val out = PolicyEngine.evaluate(input(listOf(dialer, keyboard), rules, usage = null))
        assertTrue(out.suspend.isEmpty())
        assertTrue(out.uninstall.isEmpty())
    }

    @Test fun protectedHardBannedPackageIsLeftAlone() {
        // If a hard-banned package were somehow the SMS app, it still must not be touched.
        val out = PolicyEngine.evaluate(
            input(listOf(instagram), emptyList()).copy(protected = setOf(instagram.pkg)),
        )
        assertTrue(out.suspend.isEmpty())
        assertTrue(out.uninstall.isEmpty())
    }

    @Test fun protectedAppSuspendedEarlierIsReleased() {
        val out = PolicyEngine.evaluate(input(listOf(dialer), emptyList(), previouslySuspended = setOf(dialer.pkg)))
        assertTrue(dialer.pkg in out.unsuspend)
    }

    // --- Timers ---

    @Test fun limitedAppWithTimeLeftStaysUsable() {
        val out = PolicyEngine.evaluate(
            input(listOf(anki), listOf(AppRule(anki.pkg, Bucket.LIMITED, 20)), usage = mapOf(anki.pkg to 2 * 60_000L)),
        )
        assertTrue(out.suspend.isEmpty())
        assertEquals(18 * 60_000L, out.remainingMs[anki.pkg])
    }

    @Test fun limitedAppIsSuspendedWhenTimeRunsOut() {
        val out = PolicyEngine.evaluate(
            input(listOf(anki), listOf(AppRule(anki.pkg, Bucket.LIMITED, 20)), usage = mapOf(anki.pkg to 20 * 60_000L)),
        )
        assertEquals(setOf(anki.pkg), out.suspend)
        assertEquals(0L, out.remainingMs[anki.pkg])
    }

    @Test fun newDayReleasesAnExhaustedApp() {
        // After midnight usage starts from zero again; the app suspended yesterday is released.
        val out = PolicyEngine.evaluate(
            input(
                listOf(anki),
                listOf(AppRule(anki.pkg, Bucket.LIMITED, 20)),
                usage = emptyMap(),
                previouslySuspended = setOf(anki.pkg),
            ),
        )
        assertEquals(setOf(anki.pkg), out.unsuspend)
        assertEquals(20 * 60_000L, out.remainingMs[anki.pkg])
    }

    @Test fun missingUsageAccessFailsClosed() {
        val out = PolicyEngine.evaluate(
            input(
                listOf(anki, notes),
                listOf(AppRule(anki.pkg, Bucket.LIMITED, 90), AppRule(notes.pkg, Bucket.ALLOWED)),
                usage = null,
            ),
        )
        assertEquals(setOf(anki.pkg), out.suspend)
        assertEquals(Notice.UsageAccessMissing, out.notices.first())
    }

    @Test fun noticesAreOrderedByPriority() {
        val out = PolicyEngine.evaluate(input(listOf(newSocial), emptyList(), usage = null))
        assertEquals(listOf(Notice.UsageAccessMissing, Notice.NewAppPaused("Chirp")), out.notices)
    }
}
