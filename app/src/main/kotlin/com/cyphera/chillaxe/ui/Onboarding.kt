package com.cyphera.chillaxe.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.cyphera.chillaxe.Graph
import com.cyphera.chillaxe.dns.HardBanDomains
import com.cyphera.chillaxe.policy.AppInfo
import com.cyphera.chillaxe.policy.AppRule
import com.cyphera.chillaxe.policy.Bucket
import com.cyphera.chillaxe.policy.Classifier
import com.cyphera.chillaxe.policy.PassphraseGenerator
import com.cyphera.chillaxe.ui.theme.Chillaxe
import com.cyphera.chillaxe.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Step { USAGE, PASS_CHOICE, PASS_SHOW, PASS_CONFIRM, PASS_CUSTOM, BUCKETS, SITES, SUMMARY }

/** YouTube's domains, offered during onboarding, unchecked by default. */
val YOUTUBE_DOMAINS = listOf("youtube.com", "youtu.be", "googlevideo.com", "youtube-nocookie.com", "ytimg.com")

/** First run, as device owner. One idea per screen. Nothing is enforced until "Start Chillaxe". */
@Composable
fun Onboarding(graph: Graph, resumes: Int) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var step by remember { mutableStateOf(Step.USAGE) }
    var words by remember { mutableStateOf<List<String>>(emptyList()) }
    var passphraseSaved by remember { mutableStateOf(false) }
    val apps = remember { mutableStateListOf<AppInfo>() }
    val rules = remember { mutableStateMapOf<String, AppRule>() }
    var blockYouTube by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }

    val generator = remember {
        val text = context.assets.open("eff_large_wordlist.txt").bufferedReader().use { it.readText() }
        PassphraseGenerator(PassphraseGenerator.parseEffList(text))
    }

    // Re-read whenever the sweep sees a different set of apps (one installed or removed
    // mid-onboarding), keeping any choice already made for apps that are still there.
    val installed by graph.enforcer.snapshot.collectAsState()
    val installedPkgs = installed.apps.mapTo(HashSet()) { it.pkg }
    LaunchedEffect(installedPkgs) {
        val found = withContext(Dispatchers.Default) { graph.inventory.launchableApps() }
        val protected = withContext(Dispatchers.Default) { graph.inventory.protectedPackages() }
        val usable = found.filter { it.pkg !in protected }
        apps.clear()
        apps.addAll(usable.sortedBy { it.label.lowercase() })
        val keep = usable.mapTo(HashSet()) { it.pkg }
        rules.keys.retainAll(keep)
        usable.forEach { if (it.pkg !in rules) rules[it.pkg] = Classifier.suggestForOnboarding(it).rule }
    }

    BackHandler(enabled = step != Step.USAGE) {
        step = when (step) {
            Step.PASS_SHOW, Step.PASS_CUSTOM -> Step.PASS_CHOICE
            Step.PASS_CONFIRM -> Step.PASS_SHOW
            Step.BUCKETS -> if (passphraseSaved) Step.BUCKETS else Step.PASS_CHOICE
            Step.SITES -> Step.BUCKETS
            Step.SUMMARY -> Step.SITES
            else -> Step.USAGE
        }
    }

    Crossfade(step, animationSpec = tween(150), label = "onboarding") { s ->
        when (s) {
            Step.USAGE -> UsageStep(
                granted = remember(resumes) { graph.usage.hasAccess() },
                open = {
                    val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, "package:${context.packageName}".toUri())
                    try {
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        // Some builds don't support the per-app page; open the full list instead.
                        try {
                            context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                        } catch (_: Exception) {
                        }
                    }
                },
                next = { step = if (passphraseSaved) Step.BUCKETS else Step.PASS_CHOICE },
            )
            Step.PASS_CHOICE -> Page {
                Gap(Space.s6)
                Title("Your passphrase")
                Gap(Space.s2)
                Body(
                    "Making rules stricter is always instant. Loosening them, or turning Chillaxe off, " +
                        "needs a long passphrase. Keep it on paper, away from the phone.",
                )
                Gap(Space.s4)
                TextAction("Generate an 8-word passphrase", style = Chillaxe.type.item, onClick = {
                    words = generator.generate()
                    step = Step.PASS_SHOW
                })
                Secondary("Recommended.")
                Gap(Space.s2)
                TextAction("Use my own", style = Chillaxe.type.item, onClick = { step = Step.PASS_CUSTOM })
                Secondary("At least ${PassphraseGenerator.MIN_CUSTOM_CHARS} characters.")
            }
            Step.PASS_SHOW -> ShowPassphrase(words, next = { step = Step.PASS_CONFIRM })
            Step.PASS_CONFIRM -> ConfirmWords(
                words = words,
                positions = remember(words) { generator.confirmationPositions() },
                showAgain = { step = Step.PASS_SHOW },
                confirmed = {
                    scope.launch {
                        graph.actions.setPassphrase(words.joinToString(" "))
                        words = emptyList()
                        passphraseSaved = true
                        step = Step.BUCKETS
                    }
                },
            )
            Step.PASS_CUSTOM -> CustomPassphrase(done = { phrase ->
                scope.launch {
                    graph.actions.setPassphrase(phrase)
                    passphraseSaved = true
                    step = Step.BUCKETS
                }
            })
            Step.BUCKETS -> Page {
                Gap(Space.s4)
                Title("Your apps")
                Gap(Space.s1)
                Secondary("Sorted for you. Tap an app to change it. You can only do this freely now.")
                BucketEditor(apps, rules)
                Gap(Space.s3)
                TextAction("Continue", style = Chillaxe.type.item, onClick = { step = Step.SITES })
            }
            Step.SITES -> Page {
                Gap(Space.s4)
                Title("Sites")
                Gap(Space.s2)
                Body("These are always blocked, in every browser and app:")
                Gap(Space.s1)
                Secondary(HardBanDomains.DOMAINS.sorted().joinToString(", "))
                Gap(Space.s3)
                Toggle("Also block YouTube", blockYouTube) { blockYouTube = it }
                Secondary(
                    "This also stops the YouTube app and videos embedded in other sites. " +
                        "You can add it later in Rules at any time.",
                )
                Gap(Space.s4)
                TextAction("Continue", style = Chillaxe.type.item, onClick = { step = Step.SUMMARY })
            }
            Step.SUMMARY -> Page {
                val counts = rules.values.groupingBy { it.bucket }.eachCount()
                Gap(Space.s4)
                Title("Ready")
                Gap(Space.s3)
                Body("${apps(counts[Bucket.ALLOWED] ?: 0)} allowed")
                Body("${apps(counts[Bucket.LIMITED] ?: 0)} limited")
                Body("${apps(counts[Bucket.BANNED] ?: 0)} paused")
                if ((counts[Bucket.HARD_BANNED] ?: 0) > 0) Body("${apps(counts[Bucket.HARD_BANNED] ?: 0)} will be removed")
                Body("${HardBanDomains.DOMAINS.size + if (blockYouTube) YOUTUBE_DOMAINS.size else 0} sites blocked")
                Gap(Space.s3)
                Secondary(
                    "Starting turns on the site filter and applies every rule. Chillaxe becomes your home screen. " +
                        "Settings, calls, messages and the keyboard keep working.",
                )
                Gap(Space.s4)
                TextAction(
                    if (starting) "Starting…" else "Start Chillaxe",
                    style = Chillaxe.type.title,
                    enabled = !starting,
                    onClick = {
                        starting = true
                        scope.launch {
                            graph.actions.finishOnboarding(
                                rules.values.toList(),
                                if (blockYouTube) YOUTUBE_DOMAINS else emptyList(),
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun UsageStep(granted: Boolean, open: () -> Unit, next: () -> Unit) = Page {
    Gap(Space.s6)
    Title("Usage access")
    Gap(Space.s2)
    Body(
        "Chillaxe needs usage access to count time in limited apps. It reads only how long each app " +
            "was open today, and nothing leaves the phone.",
    )
    Gap(Space.s4)
    if (granted) {
        Body("Usage access is on.")
        Gap(Space.s2)
        TextAction("Continue", style = Chillaxe.type.item, onClick = next)
    } else {
        TextAction("Open usage access", style = Chillaxe.type.item, onClick = open)
        Secondary("Find Chillaxe in the list and turn it on, then come back.")
        Gap(Space.s4)
        TextAction("Continue without it", onClick = next, color = Chillaxe.colors.secondary)
        Secondary("Limited apps stay paused until it's on.")
    }
}

@Composable
internal fun ShowPassphrase(words: List<String>, next: () -> Unit) {
    SecureWindow()
    Page {
        Gap(Space.s4)
        Title("Your passphrase")
        Gap(Space.s3)
        words.forEachIndexed { i, w ->
            Row(Modifier.padding(vertical = 2.dp)) {
                Text("${i + 1}", style = Chillaxe.type.item, color = Chillaxe.colors.secondary, modifier = Modifier.padding(end = Space.s2))
                Text(w, style = Chillaxe.type.item, color = Chillaxe.colors.text)
            }
        }
        Gap(Space.s3)
        Body("Write this on paper and keep it somewhere you don't carry. Chillaxe can't show it again.")
        Gap(Space.s4)
        TextAction("I've written it down", style = Chillaxe.type.item, onClick = next)
    }
}

@Composable
internal fun ConfirmWords(words: List<String>, positions: List<Int>, showAgain: () -> Unit, confirmed: () -> Unit) {
    val fields = positions.map { rememberTextFieldState() }
    var error by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    Page {
        Gap(Space.s4)
        Title("Check your paper")
        Gap(Space.s1)
        Secondary("Type these words from what you wrote down.")
        positions.forEachIndexed { i, pos ->
            Gap(Space.s2)
            Secondary("Word ${pos + 1}")
            Field(
                fields[i], label = "Word ${pos + 1}",
                keyboard = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None),
            )
        }
        if (error) {
            Gap(Space.s2)
            Body("That doesn't match. Check your paper.")
        }
        Gap(Space.s3)
        TextAction(if (saving) "Saving…" else "Confirm", style = Chillaxe.type.item, enabled = !saving, onClick = {
            val ok = positions.indices.all { i ->
                fields[i].text.toString().trim().equals(words[positions[i]], ignoreCase = true)
            }
            error = !ok
            if (ok) {
                saving = true
                confirmed()
            }
        })
        TextAction("Show it again", onClick = showAgain, color = Chillaxe.colors.secondary)
    }
}

@Composable
internal fun CustomPassphrase(done: (String) -> Unit) {
    val first = rememberTextFieldState()
    val second = rememberTextFieldState()
    var message by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    Page {
        Gap(Space.s4)
        Title("Your own passphrase")
        Gap(Space.s1)
        Secondary("At least ${PassphraseGenerator.MIN_CUSTOM_CHARS} characters. A few unrelated words work well.")
        Gap(Space.s3)
        SecretField(first, label = "Passphrase")
        Gap(Space.s2)
        Secondary("Type it again")
        SecretField(second, label = "Passphrase again")
        message?.let {
            Gap(Space.s2)
            Body(it)
        }
        Gap(Space.s3)
        Body(
            "Write it on paper and keep it somewhere you don't carry. Chillaxe can't show it again.",
            color = Chillaxe.colors.secondary,
        )
        Gap(Space.s3)
        TextAction(if (saving) "Saving…" else "Save", style = Chillaxe.type.item, enabled = !saving, onClick = {
            val a = first.text.toString()
            val b = second.text.toString()
            message = when {
                !PassphraseGenerator.isCustomLongEnough(a) -> "It needs at least ${PassphraseGenerator.MIN_CUSTOM_CHARS} characters."
                a != b -> "The two don't match."
                else -> null
            }
            if (message == null) {
                saving = true
                done(a)
            }
        })
    }
}

/** Edits buckets freely (onboarding only). Hard bans are shown but locked. */
@Composable
fun BucketEditor(apps: List<AppInfo>, rules: MutableMap<String, AppRule>) {
    var open by remember { mutableStateOf<String?>(null) }
    for (bucket in Bucket.entries) {
        val inBucket = apps.filter { rules[it.pkg]?.bucket == bucket }
        if (inBucket.isEmpty()) continue
        SectionLabel(bucket.label + if (bucket == Bucket.HARD_BANNED) " · removed, can't be changed" else "")
        for (app in inBucket) {
            val rule = rules[app.pkg] ?: continue
            val locked = bucket == Bucket.HARD_BANNED
            Row48(
                onClick = if (locked) null else ({ open = if (open == app.pkg) null else app.pkg }),
                modifier = Modifier.semantics { stateDescription = describeRule(rule) },
            ) {
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        app.label, style = Chillaxe.type.item,
                        color = if (locked) Chillaxe.colors.secondary else Chillaxe.colors.text,
                        modifier = Modifier.weight(1f),
                    )
                    if (rule.bucket == Bucket.LIMITED) {
                        Text("${rule.limitMinutes} min", style = Chillaxe.type.secondary, color = Chillaxe.colors.secondary)
                    }
                }
            }
            if (open == app.pkg && !locked) {
                Column(Modifier.padding(start = Space.s2, bottom = Space.s1)) {
                    Row {
                        TextAction("Allow", onClick = { rules[app.pkg] = AppRule(app.pkg, Bucket.ALLOWED) }, modifier = Modifier.padding(end = Space.s3))
                        TextAction("Limit", onClick = {
                            rules[app.pkg] = AppRule(app.pkg, Bucket.LIMITED, rule.limitMinutes ?: 20)
                        }, modifier = Modifier.padding(end = Space.s3))
                        TextAction("Ban", onClick = { rules[app.pkg] = AppRule(app.pkg, Bucket.BANNED) })
                    }
                    if (rules[app.pkg]?.bucket == Bucket.LIMITED) {
                        MinutePicker(selected = rules[app.pkg]?.limitMinutes) {
                            rules[app.pkg] = AppRule(app.pkg, Bucket.LIMITED, it)
                        }
                    }
                }
            }
        }
    }
}

fun describeRule(rule: AppRule): String =
    if (rule.bucket == Bucket.LIMITED) "Limited, ${rule.limitMinutes} minutes a day" else rule.bucket.label

/** Text-only on/off row. */
@Composable
fun Toggle(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row48(
        onClick = { onChange(!on) },
        role = Role.Switch,
        modifier = Modifier.semantics {
            toggleableState = ToggleableState(on)
        },
    ) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = Chillaxe.type.item, color = Chillaxe.colors.text, modifier = Modifier.weight(1f))
            Text(if (on) "On" else "Off", style = Chillaxe.type.item, color = Chillaxe.colors.secondary)
        }
    }
}

private fun apps(n: Int) = if (n == 1) "1 app" else "$n apps"
