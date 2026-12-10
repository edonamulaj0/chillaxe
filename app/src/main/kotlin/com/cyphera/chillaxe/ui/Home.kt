package com.cyphera.chillaxe.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.net.toUri
import com.cyphera.chillaxe.Graph
import com.cyphera.chillaxe.engine.Enforcer
import com.cyphera.chillaxe.policy.AppInfo
import com.cyphera.chillaxe.policy.AppRule
import com.cyphera.chillaxe.policy.Bucket
import com.cyphera.chillaxe.policy.Change
import com.cyphera.chillaxe.policy.Classifier
import com.cyphera.chillaxe.policy.Limits
import com.cyphera.chillaxe.policy.Notice
import com.cyphera.chillaxe.ui.theme.Chillaxe
import com.cyphera.chillaxe.ui.theme.Space
import com.cyphera.chillaxe.vpn.SiteFilter
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class HomeApp(val info: AppInfo, val rule: AppRule, val remainingMs: Long?)

/** Effective rules joined with app info, for Home and Rules. */
fun homeApps(apps: List<AppInfo>, rules: Map<String, AppRule>, remaining: Map<String, Long>): List<HomeApp> =
    apps.mapNotNull { a ->
        val r = Classifier.effective(a.pkg, rules[a.pkg]) ?: return@mapNotNull null
        HomeApp(a, r, remaining[a.pkg])
    }.sortedBy { it.info.label.lowercase(Locale.getDefault()) }

/** The launcher. Time, a list of usable apps, at most one notice, and "rules". */
@Composable
fun HomeScreen(graph: Graph, openRules: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snap by graph.enforcer.snapshot.collectAsState()
    val filterUp by SiteFilter.running.collectAsState()
    val stored by graph.settings.notice.collectAsState(initial = null)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf<String?>(null) }

    // Only mention the site filter if it stays down for a few seconds (it starts with the process).
    var filterDown by remember { mutableStateOf(false) }
    LaunchedEffect(filterUp) {
        filterDown = false
        if (!filterUp) {
            delay(5_000L)
            filterDown = true
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - now % 60_000L + 50)
        }
    }

    val items = homeApps(snap.apps, snap.rules, snap.remainingMs)
    val notice: Pair<String, (() -> Unit)?>? = when {
        filterDown -> Enforcer.noticeText(Notice.SiteFilterDown) to null
        !snap.usageAccess -> Enforcer.noticeText(Notice.UsageAccessMissing) to {
            openUsageAccess(context)
        }
        stored != null && now - stored!!.second < 24 * 3600_000L -> stored!!.first to {
            // Tapping a one-off notice dismisses it.
            scope.launch { graph.settings.setNotice(null, 0) }.let { }
        }
        else -> null
    }

    Page(scroll = false) {
        Gap(Space.s6)
        val date = Date(now)
        Text(DateFormat.getTimeFormat(context).format(date), style = Chillaxe.type.clock, color = Chillaxe.colors.text)
        Text(
            DateFormat.format(DateFormat.getBestDateTimePattern(LocalConfiguration.current.locales[0], "EEEEdMMMM"), date).toString(),
            style = Chillaxe.type.secondary, color = Chillaxe.colors.secondary,
        )
        Gap(Space.s6)

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        for (item in items.filter { it.rule.bucket == Bucket.ALLOWED }) {
            AppLine(item, context, menuFor == item.info.pkg, onMenu = { menuFor = if (menuFor == item.info.pkg) null else item.info.pkg })
            if (menuFor == item.info.pkg) {
                TighteningMenu(item, picking == item.info.pkg, onPick = { picking = it }, apply = { change ->
                    scope.launch { graph.actions.tighten(change) }
                    menuFor = null
                    picking = null
                })
            }
        }
        val limited = items.filter { it.rule.bucket == Bucket.LIMITED }
        if (limited.isNotEmpty()) Gap(Space.s2)
        for (item in limited) {
            AppLine(item, context, menuFor == item.info.pkg, onMenu = { menuFor = if (menuFor == item.info.pkg) null else item.info.pkg })
            if (menuFor == item.info.pkg) {
                TighteningMenu(item, picking == item.info.pkg, onPick = { picking = it }, apply = { change ->
                    scope.launch { graph.actions.tighten(change) }
                    menuFor = null
                    picking = null
                })
            }
        }

        }
        Gap(Space.s2)
        notice?.let { (text, action) ->
            if (action != null) {
                TextAction(text, onClick = action, style = Chillaxe.type.secondary, color = Chillaxe.colors.secondary)
            } else {
                Secondary(text)
            }
            Gap(Space.s1)
        }
        TextAction("rules", onClick = openRules, style = Chillaxe.type.secondary, color = Chillaxe.colors.secondary, description = "Rules")
    }
}

@Composable
private fun AppLine(item: HomeApp, context: Context, menuOpen: Boolean, onMenu: () -> Unit) {
    val left = item.remainingMs
    val out = item.rule.bucket == Bucket.LIMITED && (left == null || left <= 0)
    val suffix = when {
        item.rule.bucket != Bucket.LIMITED -> null
        out -> "until midnight"
        else -> "${minutesLeft(left!!)} min left"
    }
    Row48(
        onClick = { if (!out) launch(context, item.info.pkg) },
        onLongClick = onMenu,
        longClickLabel = if (menuOpen) "Close options" else "Options",
        modifier = Modifier.semantics {
            contentDescription = item.info.label + (suffix?.let { ", $it" } ?: "")
        },
    ) {
        Row(Modifier.fillMaxWidth()) {
            Text(
                item.info.label,
                style = Chillaxe.type.item,
                color = if (out) Chillaxe.colors.secondary else Chillaxe.colors.text,
            )
            if (suffix != null) {
                Text(
                    " · $suffix", style = Chillaxe.type.item,
                    color = Chillaxe.colors.secondary,
                )
            }
        }
    }
}

/** Long-press actions on Home: tightening only, so they apply instantly. */
@Composable
private fun TighteningMenu(item: HomeApp, picking: Boolean, onPick: (String?) -> Unit, apply: (Change) -> Unit) {
    val r = item.rule
    Column(Modifier.padding(start = Space.s2, bottom = Space.s1)) {
        Row {
            TextAction("Ban", onClick = {
                apply(Change.MoveApp(item.info.pkg, item.info.label, r.bucket, r.limitMinutes, Bucket.BANNED, null))
            }, modifier = Modifier.padding(end = Space.s3))
            TextAction(
                if (r.bucket == Bucket.LIMITED) "Lower limit…" else "Limit…",
                onClick = { onPick(if (picking) null else item.info.pkg) },
            )
        }
        if (picking) {
            val choices = if (r.bucket == Bucket.LIMITED) Limits.CHOICES.filter { it < (r.limitMinutes ?: 0) } else Limits.CHOICES
            if (choices.isEmpty()) {
                Secondary("This is already the lowest limit.")
            } else {
                Secondary("Minutes a day")
                MinutePicker(selected = null, choices = choices) { m ->
                    apply(Change.MoveApp(item.info.pkg, item.info.label, r.bucket, r.limitMinutes, Bucket.LIMITED, m))
                }
            }
        }
    }
}

fun minutesLeft(ms: Long): Long = (ms + 59_999L) / 60_000L

private fun launch(context: Context, pkg: String) {
    try {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
    } catch (_: Exception) {
        // The app vanished or can't start; nothing to do.
    }
}

fun openUsageAccess(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, "package:${context.packageName}".toUri())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (_: Exception) {
        try {
            context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }
}
