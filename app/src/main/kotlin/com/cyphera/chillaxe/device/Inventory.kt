package com.cyphera.chillaxe.device

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.util.Log
import android.view.inputmethod.InputMethodManager
import androidx.core.net.toUri
import com.cyphera.chillaxe.policy.AppInfo
import java.util.concurrent.ConcurrentHashMap

/** What's installed, what's a browser, and which packages must never be touched. */
class Inventory(private val context: Context) {
    private val pm = context.packageManager
    private val labelCache = ConcurrentHashMap<String, Pair<Long, String>>()

    /** Every package with a MAIN/LAUNCHER activity, except Chillaxe itself. */
    fun launchableApps(): List<AppInfo> = safe(emptyList()) {
        val browsers = browserPackages()
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        query(launcher)
            .mapNotNull { it.activityInfo?.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != context.packageName }
            .map { ai ->
                AppInfo(
                    pkg = ai.packageName,
                    label = label(ai),
                    isSocialCategory = ai.category == ApplicationInfo.CATEGORY_SOCIAL,
                    isBrowser = ai.packageName in browsers,
                )
            }
    }

    /** Apps that can open any web link (not just their own domain). */
    fun browserPackages(): Set<String> = safe(emptySet()) {
        val view = Intent(Intent.ACTION_VIEW, "https://example.com/".toUri())
            .addCategory(Intent.CATEGORY_BROWSABLE)
        query(view).mapNotNullTo(HashSet()) { it.activityInfo?.packageName }
    }

    /**
     * Never suspended or uninstalled: Chillaxe, the phone and SMS apps, every enabled
     * keyboard, Settings, the Play Store and Play services, and the emergency apps.
     */
    fun protectedPackages(): Set<String> {
        val out = HashSet(ALWAYS_PROTECTED)
        out.add(context.packageName)
        safe(Unit) { context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let(out::add) }
        safe(Unit) { context.getSystemService(TelecomManager::class.java)?.systemDialerPackage?.let(out::add) }
        safe(Unit) { Telephony.Sms.getDefaultSmsPackage(context)?.let(out::add) }
        safe(Unit) {
            context.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.forEach { out.add(it.packageName) }
        }
        safe(Unit) {
            query(Intent(Settings.ACTION_SETTINGS)).forEach { r -> r.activityInfo?.packageName?.let(out::add) }
        }
        return out
    }

    fun label(pkg: String): String = safe(pkg) {
        val ai = if (Build.VERSION.SDK_INT >= 33) {
            pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(pkg, 0)
        }
        label(ai)
    }

    private fun label(ai: ApplicationInfo): String {
        // Labels are slow to load; cache them until the app is updated.
        val stamp = safe(0L) {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageInfo(ai.packageName, PackageManager.PackageInfoFlags.of(0)).lastUpdateTime
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(ai.packageName, 0).lastUpdateTime
            }
        }
        labelCache[ai.packageName]?.let { (s, l) -> if (s == stamp) return l }
        val l = safe(ai.packageName) { ai.loadLabel(pm).toString().ifBlank { ai.packageName } }
        labelCache[ai.packageName] = stamp to l
        return l
    }

    private fun query(intent: Intent): List<ResolveInfo> = if (Build.VERSION.SDK_INT >= 33) {
        pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()))
    } else {
        @Suppress("DEPRECATION")
        pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
    }

    private inline fun <T> safe(fallback: T, block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        Log.w(DevicePolicy.TAG, "Inventory: ${e.javaClass.simpleName}: ${e.message}")
        fallback
    }

    companion object {
        val ALWAYS_PROTECTED: Set<String> = setOf(
            "com.android.settings",
            "com.android.vending",             // Play Store: other apps must keep updating
            "com.google.android.gms",          // Play services
            "com.google.android.gsf",
            "com.android.phone",
            "com.android.server.telecom",
            "com.android.emergency",
            "com.google.android.apps.safetyhub",
            "com.google.android.dialer",
            "com.google.android.apps.messaging",
            "com.android.dialer",
            "com.android.messaging",
            "com.google.android.inputmethod.latin",
        )
    }
}
