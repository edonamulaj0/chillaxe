package com.cyphera.chillaxe.policy

import com.cyphera.chillaxe.dns.DomainMatcher
import com.cyphera.chillaxe.dns.Domains

/**
 * Every rule change the owner can ask for. [Rules.direction] says whether it is
 * tightening (instant), loosening (Unlock flow) or forbidden.
 *
 * v2 note: a laptop key will be another way to authorise a [Direction.LOOSEN]
 * change; nothing here assumes the passphrase is the only way.
 */
sealed interface Change {
    data class MoveApp(
        val pkg: String,
        val label: String,
        val from: Bucket,
        val fromLimit: Int?,
        val to: Bucket,
        val toLimit: Int?,
    ) : Change

    data class AddSite(val domain: String) : Change
    data class RemoveSite(val domain: String) : Change
    data object ChangePassphrase : Change

    /** Temporarily lifts the USB-debugging and unknown-sources restrictions so Chillaxe can be updated. */
    data object AllowUpdate : Change
    data object Exit : Change
}

enum class Direction { TIGHTEN, LOOSEN, FORBIDDEN, NO_CHANGE }

object Rules {

    fun direction(change: Change): Direction = when (change) {
        is Change.MoveApp -> moveDirection(change)
        is Change.AddSite -> when {
            Domains.normalize(change.domain) == null -> Direction.FORBIDDEN
            DomainMatcher.isHardBanned(change.domain) -> Direction.NO_CHANGE
            else -> Direction.TIGHTEN
        }
        is Change.RemoveSite -> if (DomainMatcher.isHardBanned(change.domain)) Direction.FORBIDDEN else Direction.LOOSEN
        Change.ChangePassphrase, Change.AllowUpdate, Change.Exit -> Direction.LOOSEN
    }

    private fun moveDirection(c: Change.MoveApp): Direction {
        // Hard bans live in source code only: nothing moves into or out of them here.
        if (HardBans.isHardBanned(c.pkg)) return Direction.FORBIDDEN
        if (c.from == Bucket.HARD_BANNED || c.to == Bucket.HARD_BANNED) return Direction.FORBIDDEN
        if (c.to == Bucket.LIMITED && !Limits.isValid(c.toLimit)) return Direction.FORBIDDEN
        if (c.to != Bucket.LIMITED && c.toLimit != null) return Direction.FORBIDDEN
        if (c.from == c.to) {
            if (c.to != Bucket.LIMITED) return Direction.NO_CHANGE
            val old = c.fromLimit ?: return Direction.TIGHTEN
            val new = c.toLimit ?: return Direction.FORBIDDEN
            return when {
                new < old -> Direction.TIGHTEN
                new > old -> Direction.LOOSEN
                else -> Direction.NO_CHANGE
            }
        }
        return if (c.to.strictness > c.from.strictness) Direction.TIGHTEN else Direction.LOOSEN
    }

    /** The plain sentence shown on the Unlock summary screen and stored in the Reasons log. */
    fun describe(change: Change): String = when (change) {
        is Change.MoveApp -> {
            val target = if (change.to == Bucket.LIMITED) "Limited, ${change.toLimit} minutes a day" else change.to.label
            if (change.from == change.to) {
                "Change ${change.label}'s limit from ${change.fromLimit} to ${change.toLimit} minutes a day."
            } else {
                "Move ${change.label} from ${change.from.label} to $target."
            }
        }
        is Change.AddSite -> "Block ${change.domain}."
        is Change.RemoveSite -> "Unblock ${change.domain}."
        Change.ChangePassphrase -> "Change the passphrase."
        Change.AllowUpdate -> "Allow installing a Chillaxe update for 15 minutes."
        Change.Exit -> "Exit Chillaxe and remove every restriction."
    }

    /** The rule an applied app move results in. */
    fun ruleAfter(change: Change.MoveApp): AppRule =
        AppRule(change.pkg, change.to, if (change.to == Bucket.LIMITED) change.toLimit else null)

    const val MIN_REASON_CHARS = 50

    fun isReasonLongEnough(reason: String): Boolean = reason.trim().length >= MIN_REASON_CHARS
}
