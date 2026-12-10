package com.cyphera.chillaxe.engine

import android.content.Intent
import android.util.Log
import com.cyphera.chillaxe.Graph
import com.cyphera.chillaxe.data.AppRuleEntity
import com.cyphera.chillaxe.data.AttemptEntity
import com.cyphera.chillaxe.data.BannedSiteEntity
import com.cyphera.chillaxe.data.ReasonEntity
import com.cyphera.chillaxe.device.DevicePolicy
import com.cyphera.chillaxe.dns.Domains
import com.cyphera.chillaxe.policy.AppRule
import com.cyphera.chillaxe.policy.Backoff
import com.cyphera.chillaxe.policy.Change
import com.cyphera.chillaxe.policy.Direction
import com.cyphera.chillaxe.policy.PassphraseHasher
import com.cyphera.chillaxe.policy.Rules
import com.cyphera.chillaxe.vpn.DnsVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

sealed interface PassphraseResult {
    data object Ok : PassphraseResult
    data class Wrong(val waitMs: Long) : PassphraseResult
    data class Locked(val waitMs: Long) : PassphraseResult
}

/** Everything that changes rules. Tightening is instant; loosening only via [applyUnlocked]. */
class Actions(private val g: Graph) {
    private val hasher = PassphraseHasher()

    /** Applies a tightening change. Refuses anything that isn't tightening. */
    suspend fun tighten(change: Change): Boolean {
        if (Rules.direction(change) != Direction.TIGHTEN) return false
        apply(change)
        g.sweepAsync("tighten")
        return true
    }

    /** Checks the passphrase, honouring and updating the stored backoff. */
    suspend fun checkPassphrase(passphrase: String): PassphraseResult = withContext(Dispatchers.Default) {
        val now = System.currentTimeMillis()
        val state = g.settings.backoff.first()
        val left = Backoff.remainingMs(state, now)
        if (left > 0) return@withContext PassphraseResult.Locked(left)
        val stored = g.settings.passphraseHash()
        val ok = stored != null && hasher.verify(passphrase, stored)
        g.db.logs().addAttempt(AttemptEntity(timeMs = now, success = ok))
        if (ok) {
            g.settings.setBackoff(Backoff.onSuccess())
            PassphraseResult.Ok
        } else {
            val next = Backoff.onFailure(state, now)
            g.settings.setBackoff(next)
            PassphraseResult.Wrong(Backoff.remainingMs(next, now))
        }
    }

    /**
     * Applies a loosening change after the full Unlock flow (reason, passphrase, hold) and
     * records it in the Reasons log. [newPassphrase] is only used by [Change.ChangePassphrase].
     */
    suspend fun applyUnlocked(change: Change, reason: String, newPassphrase: String? = null) {
        if (Rules.direction(change) != Direction.LOOSEN) return
        require(Rules.isReasonLongEnough(reason))
        g.db.logs().addReason(ReasonEntity(timeMs = System.currentTimeMillis(), change = Rules.describe(change), reason = reason.trim()))
        when (change) {
            Change.ChangePassphrase -> setPassphrase(requireNotNull(newPassphrase))
            Change.Exit -> exit()
            Change.AllowUpdate -> {
                val until = System.currentTimeMillis() + UPDATE_WINDOW_MS
                g.settings.setUpdateWindowUntil(until)
                g.scheduler.scheduleAt(until + 1_000L)
                g.enforcer.sweep("allow update")
            }
            else -> {
                apply(change)
                g.enforcer.sweep("loosen")
            }
        }
    }

    suspend fun setPassphrase(passphrase: String) = withContext(Dispatchers.Default) {
        g.settings.setPassphraseHash(hasher.hash(passphrase))
        g.settings.setBackoff(Backoff.onSuccess())
    }

    private suspend fun apply(change: Change) {
        when (change) {
            is Change.MoveApp -> g.db.rules().upsert(listOf(AppRuleEntity.of(Rules.ruleAfter(change))))
            is Change.AddSite -> Domains.fromUserInput(change.domain)?.let {
                g.db.sites().insert(BannedSiteEntity(it, System.currentTimeMillis()))
            }
            is Change.RemoveSite -> g.db.sites().delete(change.domain)
            else -> Unit
        }
    }

    /** Onboarding's final step: store the confirmed rules and sites, then start enforcing. */
    suspend fun finishOnboarding(rules: List<AppRule>, sites: List<String>) {
        g.db.rules().upsert(rules.map(AppRuleEntity::of))
        val now = System.currentTimeMillis()
        sites.mapNotNull(Domains::fromUserInput).forEach { g.db.sites().insert(BannedSiteEntity(it, now)) }
        g.settings.setOnboarded(true)
        g.enforcer.sweep("onboarding complete")
        g.timers.onSweep(g.enforcer.snapshot.value)
    }

    /**
     * Exit: undo everything, wipe Chillaxe's data and give up device owner.
     * Afterwards the phone is unrestricted and Chillaxe can be uninstalled normally.
     */
    suspend fun exit() = withContext(Dispatchers.Default) { g.enforcer.exclusive { teardown() } }

    private suspend fun teardown() {
        val p = g.policy
        g.settings.setOnboarded(false) // stops any concurrent sweep from re-applying rules
        g.timers.stop()
        g.scheduler.cancelAll()
        p.clearAllRestrictions()
        p.setAlwaysOnVpn(false)
        try {
            g.app.stopService(Intent(g.app, DnsVpnService::class.java))
        } catch (e: Exception) {
            Log.w(DevicePolicy.TAG, "stop VPN: ${e.message}")
        }
        DnsVpnService.stopRunning()
        p.setSuspended(p.allInstalledPackages(), false)
        p.setBrowserPolicies(Enforcer.CHROMIUM_POLICY_PACKAGES, false)
        p.clearBaseline()
        g.db.clearAllTables()
        g.settings.wipe()
        p.clearDeviceOwner()
        g.enforcer.invalidateInventory()
    }

    companion object {
        const val UPDATE_WINDOW_MS = 15 * 60_000L
    }
}
