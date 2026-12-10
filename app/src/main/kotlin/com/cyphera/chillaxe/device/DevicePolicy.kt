package com.cyphera.chillaxe.device

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import com.cyphera.chillaxe.MainActivity
import com.cyphera.chillaxe.admin.ChillaxeAdminReceiver

/**
 * A thin adapter over DevicePolicyManager. Every call is wrapped: a failing or throwing
 * platform call is logged and skipped, never crashes, and never stops the other calls.
 */
class DevicePolicy(private val context: Context) {
    private val dpm = context.getSystemService(DevicePolicyManager::class.java)
    private val pkg = context.packageName
    val admin = ComponentName(context, ChillaxeAdminReceiver::class.java)

    fun isDeviceOwner(): Boolean = guard("isDeviceOwner", false) { dpm.isDeviceOwnerApp(pkg) }

    /** Adds [wanted] and clears any other Chillaxe restriction that is currently set. */
    fun applyRestrictions(wanted: Set<String>) {
        for (key in RestrictionPlan.ALL) {
            if (key == RestrictionPlan.ADD_PRIVATE_PROFILE && Build.VERSION.SDK_INT < 35) continue
            if (key in wanted) {
                guard("addUserRestriction $key", Unit) { dpm.addUserRestriction(admin, key) }
            } else {
                guard("clearUserRestriction $key", Unit) { dpm.clearUserRestriction(admin, key) }
            }
        }
    }

    fun clearAllRestrictions() = applyRestrictions(emptySet())

    /** Baseline settings that aren't user restrictions. Idempotent. */
    fun applyBaseline() {
        guard("setAutoTimeEnabled", Unit) { dpm.setAutoTimeEnabled(admin, true) }
        guard("setAutoTimeZoneEnabled", Unit) { dpm.setAutoTimeZoneEnabled(admin, true) }
        guard("setShortSupportMessage", Unit) { dpm.setShortSupportMessage(admin, SUPPORT_MESSAGE) }
        guard("setUninstallBlocked", Unit) { dpm.setUninstallBlocked(admin, pkg, true) }
        setHome()
    }

    /** Makes Chillaxe the persistent home activity. */
    fun setHome() = guard("addPersistentPreferredActivity", Unit) {
        val filter = IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        dpm.addPersistentPreferredActivity(admin, filter, ComponentName(context, MainActivity::class.java))
    }

    /** Private DNS to automatic, so a custom DNS-over-TLS host can't bypass the site filter. */
    fun setPrivateDnsAutomatic(): Boolean = guard("setGlobalPrivateDnsModeOpportunistic", false) {
        dpm.setGlobalPrivateDnsModeOpportunistic(admin) == DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR
    }

    /**
     * The site filter as always-on VPN. Lockdown is off on purpose: the filter only routes
     * DNS, and Android's lockdown blocks every connection that isn't routed through the VPN
     * (see README, "Site filter and lockdown").
     */
    fun setAlwaysOnVpn(enabled: Boolean): Boolean = guard("setAlwaysOnVpnPackage", false) {
        dpm.setAlwaysOnVpnPackage(admin, if (enabled) pkg else null, false)
        true
    }

    fun alwaysOnVpnPackage(): String? = guard("getAlwaysOnVpnPackage", null) { dpm.getAlwaysOnVpnPackage(admin) }

    /** Returns the packages that could not be changed. */
    fun setSuspended(pkgs: Collection<String>, suspended: Boolean): Set<String> {
        if (pkgs.isEmpty()) return emptySet()
        val failed = guard("setPackagesSuspended", pkgs.toTypedArray()) {
            dpm.setPackagesSuspended(admin, pkgs.toTypedArray(), suspended)
        }
        if (failed.isNotEmpty()) Log.w(TAG, "setPackagesSuspended($suspended) failed for ${failed.joinToString()}")
        return failed.toSet()
    }

    /**
     * Silent uninstall. A device owner needs no confirmation and no DELETE_PACKAGES or
     * REQUEST_DELETE_PACKAGES permission: PackageInstallerService checks
     * canSilentlyInstallPackage (device owner) and deletes with the system's identity.
     */
    @SuppressLint("MissingPermission")
    fun uninstall(target: String) = guard("uninstall $target", Unit) {
        val intent = Intent(context, UninstallResultReceiver::class.java).setPackage(pkg)
        val pi = PendingIntent.getBroadcast(
            context, target.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        context.packageManager.packageInstaller.uninstall(target, pi.intentSender)
    }

    /** Pushes managed configuration to Chromium browsers that accept it. */
    fun setBrowserPolicies(packages: Collection<String>, enabled: Boolean) {
        for (p in packages) {
            guard("setApplicationRestrictions $p", Unit) {
                val bundle = if (enabled) {
                    Bundle().apply {
                        putString("DnsOverHttpsMode", "off")
                        putInt("IncognitoModeAvailability", 1)
                    }
                } else {
                    Bundle()
                }
                dpm.setApplicationRestrictions(admin, p, bundle)
            }
        }
    }

    /** Undoes everything that isn't a user restriction or a suspension. Used by Exit. */
    fun clearBaseline() {
        guard("clearPackagePersistentPreferredActivities", Unit) { dpm.clearPackagePersistentPreferredActivities(admin, pkg) }
        guard("setUninstallBlocked(false)", Unit) { dpm.setUninstallBlocked(admin, pkg, false) }
        guard("setShortSupportMessage(null)", Unit) { dpm.setShortSupportMessage(admin, null) }
    }

    @Suppress("DEPRECATION") // clearDeviceOwnerApp is deprecated but is the documented way for a DO to step down.
    fun clearDeviceOwner() = guard("clearDeviceOwnerApp", Unit) { dpm.clearDeviceOwnerApp(pkg) }

    fun allInstalledPackages(): List<String> = guard("getInstalledApplications", emptyList()) {
        val pm = context.packageManager
        val apps = if (Build.VERSION.SDK_INT >= 33) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(0)
        }
        apps.map { it.packageName }
    }

    private inline fun <T> guard(what: String, fallback: T, block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        // SecurityException when not device owner, NameNotFoundException when a package
        // disappeared mid-operation, IllegalArgumentException, UnsupportedOperationException…
        Log.w(TAG, "$what failed: ${e.javaClass.simpleName}: ${e.message}")
        fallback
    }

    companion object {
        const val TAG = "Chillaxe"
        const val SUPPORT_MESSAGE = "Paused by Chillaxe."
        const val ADB_COMMAND = "adb shell dpm set-device-owner com.cyphera.chillaxe/.admin.ChillaxeAdminReceiver"
    }
}
