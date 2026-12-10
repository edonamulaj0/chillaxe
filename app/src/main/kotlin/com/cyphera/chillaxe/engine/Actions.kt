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
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

enum class ExitState { NONE, RUNNING, DONE }

sealed interface PassphraseResult {
    data object Ok : PassphraseResult
    data class Wrong(val waitMs: Long) : PassphraseResult
    data class Locked(val waitMs: Long) : PassphraseResult
}

/** Everything that changes rules. Tightening is instant; loosening only via [applyUnlocked]. */
class Actions(private val g: Graph) {
    private val hasher = PassphraseHasher()

    /**
     * Runs [block] in the application scope and waits for it. If the screen that asked goes
     * away (navigation, configuration change), the caller is cancelled but the work finishes:
     * a rule change, a recorded attempt or a teardown is never left half done.
     */
    private suspend fun <T> detached(block: suspend () -> T): T = g.scope.async { block() }.await()

    /** Applies a tightening change. Refuses anything that isn't tightening. */
    suspend fun tighten(change: Change): Boolean = detached {
        if (Rules.direction(change) != Direction.TIGHTEN) return@detached false
        apply(change)
        g.sweepAsync("tighten")
        true
    }

    /** Checks the passphrase, honouring and updating the stored backoff. */
    suspend fun checkPassphrase(passphrase: String): PassphraseResult = detached {
        val now = System.currentTimeMillis()
        val state = g.settings.backoff.first()
        val left = Backoff.remainingMs(state, now)
        if (left > 0) return@detached PassphraseResult.Locked(left)
        val stored = g.settings.passphraseHash()
        val ok = stored != null && hasher.verify(passphrase, stored)
        // The wait starts once the (deliberately slow) check is done, not before it.
        val checked = System.currentTimeMillis()
        g.db.logs().addAttempt(AttemptEntity(timeMs = checked, success = ok))
        if (ok) {
            g.settings.setBackoff(Backoff.onSuccess())
            PassphraseResult.Ok
        } else {
            val next = Backoff.onFailure(state, checked)
            g.settings.setBackoff(next)
            PassphraseResult.Wrong(Backoff.remainingMs(next, checked))
        }
    }

    /**
     * Applies a loosening change after the full Unlock flow (reason, passphrase, hold) and
     * records it in the Reasons log. [newPassphrase] is only used by [Change.ChangePassphrase].
     */
    suspend fun applyUnlocked(change: Change, reason: String, newPassphrase: String? = null) = detached {
        if (Rules.direction(change) != Direction.LOOSEN) return@detached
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

    suspend fun setPassphrase(passphrase: String) = detached {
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
    suspend fun finishOnboarding(rules: List<AppRule>, sites: List<String>) = detached {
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
    suspend fun exit() {
        _exit.value = ExitState.RUNNING
        detached { g.enforcer.exclusive { teardown() } }
        _exit.value = ExitState.DONE
    }

    private val _exit = MutableStateFlow(ExitState.NONE)

    /** Exit's progress, for the UI: teardown flips "onboarded" first, so it can't go by that. */
    val exitState: StateFlow<ExitState> = _exit.asStateFlow()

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
