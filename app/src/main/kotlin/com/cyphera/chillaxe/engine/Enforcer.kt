package com.cyphera.chillaxe.engine

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.SystemClock
import android.os.UserManager
import android.util.Log
import com.cyphera.chillaxe.BuildConfig
import com.cyphera.chillaxe.data.AppRuleEntity
import com.cyphera.chillaxe.data.ChillaxeDb
import com.cyphera.chillaxe.data.Settings
import com.cyphera.chillaxe.device.DevicePolicy
import com.cyphera.chillaxe.device.Inventory
import com.cyphera.chillaxe.device.RestrictionPlan
import com.cyphera.chillaxe.device.UsageReader
import com.cyphera.chillaxe.policy.AppInfo
import com.cyphera.chillaxe.policy.AppRule
import com.cyphera.chillaxe.policy.Bucket
import com.cyphera.chillaxe.policy.Classifier
import com.cyphera.chillaxe.policy.DayClock
import com.cyphera.chillaxe.policy.Notice
import com.cyphera.chillaxe.policy.PolicyEngine
import com.cyphera.chillaxe.policy.PolicyInput
import com.cyphera.chillaxe.vpn.DnsVpnService
import com.cyphera.chillaxe.vpn.SiteFilter
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What the Home screen shows, refreshed after every sweep. */
data class HomeSnapshot(
    val apps: List<AppInfo> = emptyList(),
    val rules: Map<String, AppRule> = emptyMap(),
    val remainingMs: Map<String, Long> = emptyMap(),
    val usageAccess: Boolean = true,
    val inForeground: Set<String> = emptySet(),
)

/**
 * Runs the policy engine against the real device and applies the result.
 * A sweep is idempotent and runs off the main thread, one at a time.
 */
class Enforcer(
    private val context: Context,
    private val db: ChillaxeDb,
    private val settings: Settings,
    private val policy: DevicePolicy,
    private val inventory: Inventory,
    private val usage: UsageReader,
) {
    private val mutex = Mutex()
    private val _snapshot = MutableStateFlow(HomeSnapshot())
    val snapshot: StateFlow<HomeSnapshot> = _snapshot.asStateFlow()

    @Volatile private var cachedApps: List<AppInfo>? = null
    @Volatile private var cachedProtected: Set<String>? = null

    /** Runs [block] while no sweep can run (used by Exit, so nothing is re-applied mid-teardown). */
    suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }

    /** Called when packages change, so the next sweep re-reads the app list. */
    fun invalidateInventory() {
        cachedApps = null
        cachedProtected = null
    }

    private fun userUnlocked(): Boolean =
        context.getSystemService(UserManager::class.java)?.isUserUnlocked ?: false

    /**
     * Full sweep: device policies, suspensions, uninstalls, new-app classification.
     * [full] = false is the light timer check, which skips re-reading the app list
     * and re-applying device-wide policies.
     */
    suspend fun sweep(reason: String, full: Boolean = true): HomeSnapshot? = mutex.withLock {
        if (!userUnlocked()) return null // Direct boot: do nothing until the user unlocks.
        val started = SystemClock.elapsedRealtime()
        try {
            val owner = policy.isDeviceOwner()
            val enforcing = owner && settings.isOnboarded()
            if (full) invalidateInventory()
            val apps = cachedApps ?: inventory.launchableApps().also { cachedApps = it }
            val protected = cachedProtected ?: inventory.protectedPackages().also { cachedProtected = it }
            val rules = db.rules().all().mapNotNull { it.toRule() }.associateBy { it.pkg }

            val now = System.currentTimeMillis()
            val zone = ZoneId.systemDefault()
            val limited = apps.filter { Classifier.effective(it.pkg, rules[it.pkg])?.bucket == Bucket.LIMITED }
                .mapTo(HashSet()) { it.pkg }
            val summary = usage.summarize(DayClock.startOfDayMs(now, zone), now, only = limited)

            if (!owner) {
                _snapshot.value = HomeSnapshot(apps, rules, emptyMap(), summary != null)
                return _snapshot.value
            }

            if (enforcing && full) {
                applyDevicePolicies()
            } else if (full) {
                // Owner but not onboarded yet: be the home screen, so Home leads back to setup.
                policy.setHome()
            }

            val previously = settings.suspendedByUs()
            val out = PolicyEngine.evaluate(
                PolicyInput(apps, rules, summary?.foregroundMs, protected, previously, enforcing),
            )

            if (out.newRules.isNotEmpty()) db.rules().upsert(out.newRules.map(AppRuleEntity::of))
            val failedSuspend = policy.setSuspended(out.suspend, true)
            val failedUnsuspend = policy.setSuspended(out.unsuspend, false)
            out.uninstall.forEach(policy::uninstall)
            settings.setSuspendedByUs(
                (previously - out.unsuspend) + failedUnsuspend + (out.suspend - failedSuspend),
            )
            out.notices.firstOrNull { it is Notice.NewAppPaused || it is Notice.NewBrowserLimited }?.let {
                settings.setNotice(noticeText(it), now)
            }

            val allRules = rules + out.newRules.associateBy { it.pkg }
            _snapshot.value = HomeSnapshot(
                apps = apps,
                rules = allRules,
                remainingMs = out.remainingMs,
                usageAccess = summary != null,
                inForeground = summary?.inForeground ?: emptySet(),
            )
            _snapshot.value
        } catch (e: Exception) {
            Log.w(DevicePolicy.TAG, "sweep($reason) failed: ${e.javaClass.simpleName}: ${e.message}")
            null
        } finally {
            Log.d(DevicePolicy.TAG, "sweep($reason, full=$full) took ${SystemClock.elapsedRealtime() - started}ms")
        }
    }

    /** Device-wide policies. Order matters: VPN before DISALLOW_CONFIG_VPN, DNS before its lock. */
    private suspend fun applyDevicePolicies() {
        policy.applyBaseline()
        val vpn = policy.setAlwaysOnVpn(true) && policy.alwaysOnVpnPackage() == context.packageName
        if (!vpn) SiteFilter.markDown()
        if (vpn && !SiteFilter.running.value) startFilter()
        val dns = policy.setPrivateDnsAutomatic()
        val updateOpen = settings.updateWindowUntil() > System.currentTimeMillis()
        policy.applyRestrictions(
            RestrictionPlan.restrictions(
                sdkInt = android.os.Build.VERSION.SDK_INT,
                lockDevFeatures = BuildConfig.LOCK_DEV_FEATURES,
                vpnAlwaysOn = vpn,
                privateDnsSet = dns,
                updateWindowOpen = updateOpen,
            ),
        )
        policy.setBrowserPolicies(CHROMIUM_POLICY_PACKAGES, true)
    }

    /**
     * The system starts the always-on VPN by itself; this only nudges it if it isn't up
     * (for example right after onboarding). Background-start limits can refuse it, which
     * is fine: the system's own always-on restart follows.
     */
    private fun startFilter() {
        try {
            if (VpnService.prepare(context) == null) {
                context.startService(Intent(context, DnsVpnService::class.java))
            }
        } catch (e: Exception) {
            Log.w(DevicePolicy.TAG, "start site filter: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    companion object {
        /** Browsers that read Chromium managed configurations (Brave unverified, see README). */
        val CHROMIUM_POLICY_PACKAGES = listOf(
            "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary", "com.brave.browser",
        )

        fun noticeText(n: Notice): String = when (n) {
            is Notice.NewAppPaused -> "New app paused: ${n.label}. It looks like social media."
            is Notice.NewBrowserLimited -> "New browser limited: ${n.label}. 20 minutes a day."
            Notice.UsageAccessMissing -> "Usage access is off, so limited apps are paused. Tap to turn it on."
            Notice.SiteFilterDown -> "Site filter is restarting."
        }
    }
}
