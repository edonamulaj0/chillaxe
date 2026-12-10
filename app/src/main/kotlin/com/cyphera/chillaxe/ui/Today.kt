package com.cyphera.chillaxe.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.cyphera.chillaxe.Graph
import com.cyphera.chillaxe.policy.Bucket
import com.cyphera.chillaxe.policy.DayClock
import com.cyphera.chillaxe.ui.theme.Chillaxe
import com.cyphera.chillaxe.ui.theme.Space
import com.cyphera.chillaxe.vpn.SiteFilter
import java.time.ZoneId
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Today only: no history, no comparisons, no scores. */
@Composable
fun TodayScreen(graph: Graph) {
    val context = LocalContext.current
    val dayStart = remember { DayClock.startOfDayMs(System.currentTimeMillis(), ZoneId.systemDefault()) }
    val today = remember { DayClock.dayKey(System.currentTimeMillis(), ZoneId.systemDefault()) }
    val snap by graph.enforcer.snapshot.collectAsState()
    val attempts by graph.db.logs().observeAttemptsSince(dayStart).collectAsState(initial = 0)
    val blocked by graph.settings.blocked.collectAsState(initial = "" to 0L)
    val reasons by graph.db.logs().observeReasons().collectAsState(initial = emptyList())
    var usage by remember { mutableStateOf<Map<String, Long>?>(null) }
    var noAccess by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val s = withContext(Dispatchers.Default) { graph.usage.summarize(dayStart, System.currentTimeMillis()) }
        noAccess = s == null
        usage = s?.foregroundMs?.filterKeys { it != context.packageName }
    }

    val blockedToday = (if (blocked.first == today) blocked.second else 0L) + SiteFilter.pendingBlocked.get()

    Page {
        Gap(Space.s4)
        Title("Today")
        Gap(Space.s3)
        when {
            noAccess -> Secondary("Screen time needs usage access.")
            usage == null -> Secondary(" ")
            else -> {
                Text(formatDuration(usage!!.values.sum()), style = Chillaxe.type.clock.copy(fontSize = Chillaxe.type.title.fontSize), color = Chillaxe.colors.text)
                Secondary("on screen today")
            }
        }

        val limited = homeApps(snap.apps, snap.rules, snap.remainingMs).filter { it.rule.bucket == Bucket.LIMITED }
        if (limited.isNotEmpty()) {
            SectionLabel("Limited apps")
            for (item in limited) {
                val limitMs = item.rule.limitMs
                val used = (usage?.get(item.info.pkg) ?: (limitMs - (item.remainingMs ?: limitMs))).coerceIn(0L, limitMs)
                val usedMin = used / 60_000L
                val text = "${item.info.label}, $usedMin of ${item.rule.limitMinutes} minutes used"
                Row(Modifier.padding(top = Space.s1).semantics { contentDescription = text }) {
                    Text(item.info.label, style = Chillaxe.type.body, color = Chillaxe.colors.text, modifier = Modifier.weight(1f))
                    Secondary("$usedMin of ${item.rule.limitMinutes} min")
                }
                Box(Modifier.padding(top = 4.dp, bottom = Space.s1).fillMaxWidth().height(2.dp).background(Chillaxe.colors.divider)) {
                    Box(Modifier.fillMaxWidth(if (limitMs > 0) used.toFloat() / limitMs else 0f).fillMaxHeight().background(Chillaxe.colors.secondary))
                }
            }
        }

        SectionLabel("Unlocks and sites")
        Body(if (attempts == 1) "1 unlock attempt" else "$attempts unlock attempts")
        Body("Blocked sites: $blockedToday requests")

        SectionLabel("Reasons log")
        if (reasons.isEmpty()) Secondary("Nothing yet.")
        val dateFmt = remember { DateFormat.getMediumDateFormat(context) }
        val timeFmt = remember { DateFormat.getTimeFormat(context) }
        for (r in reasons) {
            Gap(Space.s1)
            val d = Date(r.timeMs)
            Secondary("${dateFmt.format(d)}, ${timeFmt.format(d)}")
            Body(r.change)
            Body("“${r.reason}”", color = Chillaxe.colors.secondary)
            Gap(Space.s1)
            Hairline()
        }
        Gap(Space.s4)
    }
}

fun formatDuration(ms: Long): String {
    val m = ms / 60_000L
    return if (m < 60) "$m min" else "${m / 60} h ${m % 60} min"
}
