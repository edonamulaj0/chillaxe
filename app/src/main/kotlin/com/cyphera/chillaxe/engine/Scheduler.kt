package com.cyphera.chillaxe.engine

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.cyphera.chillaxe.device.DevicePolicy
import com.cyphera.chillaxe.graph
import com.cyphera.chillaxe.policy.DayClock
import java.time.ZoneId
import kotlinx.coroutines.launch

/**
 * Alarms: an inexact 15-minute sweep, a sweep just after local midnight (limits reset),
 * and one when an "Allow update" window closes. None of these need exact-alarm permission.
 */
class Scheduler(private val context: Context) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    fun schedulePeriodic() {
        try {
            alarms.setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME,
                android.os.SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_FIFTEEN_MINUTES,
                AlarmManager.INTERVAL_FIFTEEN_MINUTES,
                pending(REQ_PERIODIC, "periodic"),
            )
            scheduleMidnight()
        } catch (e: Exception) {
            Log.w(DevicePolicy.TAG, "schedule failed: ${e.message}")
        }
    }

    fun scheduleMidnight() {
        val next = DayClock.nextMidnightMs(System.currentTimeMillis(), ZoneId.systemDefault()) + 5_000L
        try {
            alarms.setWindow(AlarmManager.RTC_WAKEUP, next, 60_000L, pending(REQ_MIDNIGHT, "midnight"))
        } catch (e: Exception) {
            Log.w(DevicePolicy.TAG, "midnight alarm failed: ${e.message}")
        }
    }

    fun scheduleAt(timeMs: Long) {
        try {
            alarms.setWindow(AlarmManager.RTC_WAKEUP, timeMs, 60_000L, pending(REQ_ONE_OFF, "window"))
        } catch (e: Exception) {
            Log.w(DevicePolicy.TAG, "one-off alarm failed: ${e.message}")
        }
    }

    fun cancelAll() {
        listOf(REQ_PERIODIC to "periodic", REQ_MIDNIGHT to "midnight", REQ_ONE_OFF to "window").forEach { (r, w) ->
            try {
                alarms.cancel(pending(r, w))
            } catch (_: Exception) {
            }
        }
    }

    private fun pending(req: Int, why: String): PendingIntent = PendingIntent.getBroadcast(
        context, req,
        Intent(context, SweepReceiver::class.java).setPackage(context.packageName).putExtra(EXTRA_WHY, why),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val EXTRA_WHY = "why"
        private const val REQ_PERIODIC = 1
        private const val REQ_MIDNIGHT = 2
        private const val REQ_ONE_OFF = 3
    }
}

/** Alarms, boot and app updates all end in a sweep. */
class SweepReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val g = context.graph
        val why = intent.getStringExtra(Scheduler.EXTRA_WHY) ?: intent.action ?: "alarm"
        if (why == "midnight" || intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            g.scheduler.schedulePeriodic()
        }
        val pending = goAsync()
        g.scope.launch {
            try {
                g.enforcer.sweep(why)
                g.timers.onSweep(g.enforcer.snapshot.value)
            } finally {
                pending.finish()
            }
        }
    }
}
