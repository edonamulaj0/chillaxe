package com.cyphera.chillaxe.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Enforces daily limits within 60 seconds, wherever the app was opened from.
 *
 * Android has no "app came to the foreground" callback, so something has to look.
 * The cheapest way that meets the deadline:
 *  - Only while the screen is on, a light check every 30 seconds reads today's
 *    usage events for Limited apps only (no device-wide policy work). With the
 *    screen off nothing runs, and apps can't be in use anyway.
 *  - When a Limited app is in the foreground, one extra check is scheduled for the
 *    moment its time runs out, so it's suspended within seconds of the limit.
 * The process stays alive because the system keeps the always-on VPN bound, so no
 * extra foreground service or wake lock is needed. A 15-minute alarm is the backstop.
 */
class TimerWatch(
    private val context: Context,
    private val scope: CoroutineScope,
    private val enforcer: Enforcer,
) {
    private var loop: Job? = null
    private var deadline: Job? = null

    fun start() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(
            context,
            object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    if (intent.action == Intent.ACTION_SCREEN_ON) startLoop() else stopLoop()
                }
            },
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        if (context.getSystemService(PowerManager::class.java)?.isInteractive != false) startLoop()
    }

    @Synchronized
    private fun startLoop() {
        if (loop?.isActive == true) return
        loop = scope.launch {
            var day = currentDay()
            while (isActive) {
                delay(TICK_MS)
                val today = currentDay()
                // A new day means limits reset: do a full sweep, otherwise a light one.
                val full = today != day
                day = today
                enforcer.sweep("tick", full = full)
                onSweep(enforcer.snapshot.value)
            }
        }
    }

    /** Stops the timer loop (Exit). */
    fun stop() = stopLoop()

    @Synchronized
    private fun stopLoop() {
        loop?.cancel()
        loop = null
        deadline?.cancel()
        deadline = null
    }

    /** Schedules a check for the moment the foreground Limited app runs out. */
    @Synchronized
    fun onSweep(s: HomeSnapshot) {
        deadline?.cancel()
        val soonest = s.inForeground.mapNotNull { s.remainingMs[it] }.filter { it > 0 }.minOrNull() ?: return
        if (soonest >= TICK_MS) return // the regular tick will get there first
        deadline = scope.launch {
            delay(soonest + 1_000L)
            enforcer.sweep("deadline", full = false)
        }
    }

    private fun currentDay(): Long = System.currentTimeMillis().let {
        com.cyphera.chillaxe.policy.DayClock.startOfDayMs(it, java.time.ZoneId.systemDefault())
    }

    companion object {
        const val TICK_MS = 30_000L
    }
}
