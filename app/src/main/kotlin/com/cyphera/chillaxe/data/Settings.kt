package com.cyphera.chillaxe.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cyphera.chillaxe.policy.BackoffState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.store: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Small settings kept in DataStore. Everything stays in the app's private storage. */
class Settings(context: Context) {
    private val store = context.applicationContext.store

    private object K {
        val ONBOARDED = booleanPreferencesKey("onboarding_complete")
        val PASSPHRASE = stringPreferencesKey("passphrase_hash")
        val FAILURES = intPreferencesKey("backoff_failures")
        val LOCKED_UNTIL = longPreferencesKey("backoff_locked_until")
        val SUSPENDED = stringSetPreferencesKey("suspended_by_us")
        val NOTICE = stringPreferencesKey("notice_text")
        val NOTICE_AT = longPreferencesKey("notice_at")
        val BLOCKED_DAY = stringPreferencesKey("blocked_day")
        val BLOCKED_COUNT = longPreferencesKey("blocked_count")
        val UPDATE_UNTIL = longPreferencesKey("update_window_until")
    }

    val onboarded: Flow<Boolean> = store.data.map { it[K.ONBOARDED] ?: false }
    suspend fun isOnboarded(): Boolean = onboarded.first()
    suspend fun setOnboarded(value: Boolean) = store.edit { it[K.ONBOARDED] = value }

    suspend fun passphraseHash(): String? = store.data.first()[K.PASSPHRASE]
    suspend fun setPassphraseHash(hash: String) = store.edit { it[K.PASSPHRASE] = hash }

    val backoff: Flow<BackoffState> = store.data.map { BackoffState(it[K.FAILURES] ?: 0, it[K.LOCKED_UNTIL] ?: 0L) }
    suspend fun setBackoff(state: BackoffState) = store.edit {
        it[K.FAILURES] = state.failures
        it[K.LOCKED_UNTIL] = state.lockedUntilMs
    }

    /** Packages Chillaxe suspended and hasn't released yet. */
    suspend fun suspendedByUs(): Set<String> = store.data.first()[K.SUSPENDED] ?: emptySet()
    suspend fun setSuspendedByUs(pkgs: Set<String>) = store.edit { it[K.SUSPENDED] = pkgs }

    /** The latest one-off notice (e.g. "New app paused: …") and when it was raised. */
    val notice: Flow<Pair<String, Long>?> = store.data.map { p ->
        p[K.NOTICE]?.let { it to (p[K.NOTICE_AT] ?: 0L) }
    }
    suspend fun setNotice(text: String?, atMs: Long) = store.edit {
        if (text == null) {
            it.remove(K.NOTICE)
            it.remove(K.NOTICE_AT)
        } else {
            it[K.NOTICE] = text
            it[K.NOTICE_AT] = atMs
        }
    }

    /** How many site requests were blocked on [day]. Only a count, never names. */
    val blocked: Flow<Pair<String, Long>> = store.data.map { (it[K.BLOCKED_DAY] ?: "") to (it[K.BLOCKED_COUNT] ?: 0L) }
    suspend fun addBlocked(day: String, count: Long) = store.edit {
        val same = it[K.BLOCKED_DAY] == day
        it[K.BLOCKED_DAY] = day
        it[K.BLOCKED_COUNT] = (if (same) it[K.BLOCKED_COUNT] ?: 0L else 0L) + count
    }

    suspend fun updateWindowUntil(): Long = store.data.first()[K.UPDATE_UNTIL] ?: 0L
    suspend fun setUpdateWindowUntil(ms: Long) = store.edit { it[K.UPDATE_UNTIL] = ms }

    suspend fun wipe() = store.edit { it.clear() }
}
