package com.cyphera.chillaxe.device

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import android.util.Log
import com.cyphera.chillaxe.policy.UsageCalculator
import com.cyphera.chillaxe.policy.UsageEvent
import com.cyphera.chillaxe.policy.UsageSummary

/** Reads foreground time from UsageStatsManager. Nothing is stored: it's computed on demand. */
class UsageReader(private val context: Context) {
    private val usm = context.getSystemService(UsageStatsManager::class.java)
    private val appOps = context.getSystemService(AppOpsManager::class.java)

    fun hasAccess(): Boolean = try {
        appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) ==
            AppOpsManager.MODE_ALLOWED
    } catch (e: Exception) {
        Log.w(DevicePolicy.TAG, "usage access check failed: ${e.message}")
        false
    }

    /**
     * Foreground time per package since [dayStartMs]. Returns null when Usage Access is
     * missing, which the policy engine treats as "out of time" (fail closed).
     * [only] narrows the result to the packages we need, which keeps it fast.
     */
    fun summarize(dayStartMs: Long, nowMs: Long, only: Set<String>? = null): UsageSummary? {
        if (!hasAccess()) return null
        return try {
            val events = ArrayList<UsageEvent>()
            val e = UsageEvents.Event()
            val it = usm.queryEvents(dayStartMs, nowMs) ?: return null
            while (it.hasNextEvent()) {
                it.getNextEvent(e)
                val pkg = e.packageName ?: continue
                if (only != null && pkg !in only) continue
                val type = when (e.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> UsageEvent.Type.RESUMED
                    UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> UsageEvent.Type.PAUSED
                    else -> continue
                }
                events.add(UsageEvent(pkg, e.className ?: "", e.timeStamp, type))
            }
            UsageCalculator.summarize(events, dayStartMs, nowMs)
        } catch (ex: Exception) {
            Log.w(DevicePolicy.TAG, "queryEvents failed: ${ex.message}")
            null
        }
    }
}
