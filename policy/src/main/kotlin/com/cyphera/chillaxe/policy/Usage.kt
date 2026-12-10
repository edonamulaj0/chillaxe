package com.cyphera.chillaxe.policy

import java.time.Instant
import java.time.ZoneId

/** A foreground/background transition of one activity, as UsageStatsManager reports it. */
data class UsageEvent(
    val pkg: String,
    val activity: String,
    val timeMs: Long,
    val type: Type,
) {
    enum class Type { RESUMED, PAUSED }
}

data class UsageSummary(
    /** Foreground time per package since the start of the day. */
    val foregroundMs: Map<String, Long>,
    /** Packages with an activity in the foreground at [nowMs]. */
    val inForeground: Set<String>,
)

object UsageCalculator {
    /**
     * Sums foreground time per package between [dayStartMs] and [nowMs] from a time-ordered
     * event list covering that window. An activity whose first event is PAUSED was already in
     * the foreground at the start of the window, so it counts from [dayStartMs]. An activity
     * still resumed at the end counts until [nowMs]. Overlapping activities of one package
     * (split screen, transitions) are counted once.
     */
    fun summarize(events: List<UsageEvent>, dayStartMs: Long, nowMs: Long): UsageSummary {
        val resumed = HashMap<String, MutableSet<String>>()   // pkg -> resumed activities
        val since = HashMap<String, Long>()                     // pkg -> foreground since
        val seen = HashSet<Pair<String, String>>()
        val total = HashMap<String, Long>()

        fun add(pkg: String, from: Long, to: Long) {
            val a = from.coerceAtLeast(dayStartMs)
            val b = to.coerceAtMost(nowMs)
            if (b > a) total[pkg] = (total[pkg] ?: 0L) + (b - a)
        }

        for (e in events.sortedBy { it.timeMs }) {
            if (e.timeMs > nowMs) break
            val key = e.pkg to e.activity
            val set = resumed.getOrPut(e.pkg) { HashSet() }
            when (e.type) {
                UsageEvent.Type.RESUMED -> {
                    if (set.isEmpty()) since[e.pkg] = e.timeMs.coerceAtLeast(dayStartMs)
                    set.add(e.activity)
                }
                UsageEvent.Type.PAUSED -> {
                    if (key !in seen && e.activity !in set) {
                        // This activity was resumed before the window started.
                        if (set.isEmpty()) add(e.pkg, dayStartMs, e.timeMs) else since[e.pkg] = dayStartMs
                    } else if (set.remove(e.activity) && set.isEmpty()) {
                        add(e.pkg, since.remove(e.pkg) ?: dayStartMs, e.timeMs)
                    }
                }
            }
            seen.add(key)
        }
        val inForeground = HashSet<String>()
        for ((pkg, set) in resumed) {
            if (set.isNotEmpty()) {
                add(pkg, since[pkg] ?: dayStartMs, nowMs)
                inForeground.add(pkg)
            }
        }
        return UsageSummary(total, inForeground)
    }
}

/** Local-day arithmetic. Limits reset at local midnight. */
object DayClock {
    fun startOfDayMs(nowMs: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()

    fun nextMidnightMs(nowMs: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    /** A stable key for "today", e.g. 2026-12-10. */
    fun dayKey(nowMs: Long, zone: ZoneId): String = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().toString()
}
