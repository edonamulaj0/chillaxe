package com.cyphera.chillaxe.ui

import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.cyphera.chillaxe.Graph
import com.cyphera.chillaxe.engine.PassphraseResult
import com.cyphera.chillaxe.policy.Change
import com.cyphera.chillaxe.policy.PassphraseGenerator
import com.cyphera.chillaxe.policy.Rules
import com.cyphera.chillaxe.ui.theme.Chillaxe
import com.cyphera.chillaxe.ui.theme.Space
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class UStep { SUMMARY, REASON, PASSPHRASE, NEW_CHOICE, NEW_SHOW, NEW_CONFIRM, NEW_CUSTOM, CONFIRM, APPLYING, DONE }

/**
 * The Unlock flow for every loosening action and Exit:
 * summary, a typed reason (50+ characters, no paste), the passphrase (with backoff),
 * then a 3-second hold to confirm. The change and reason go to the Reasons log.
 */
@Composable
fun UnlockFlow(graph: Graph, change: Change, onCancel: () -> Unit, onDone: () -> Unit, onExited: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var step by remember { mutableStateOf(UStep.SUMMARY) }
    val reason = rememberTextFieldState()
    var newPassphrase by remember { mutableStateOf<String?>(null) }
    var newWords by remember { mutableStateOf<List<String>>(emptyList()) }
    val generator = remember {
        val text = context.assets.open("eff_large_wordlist.txt").bufferedReader().use { it.readText() }
        PassphraseGenerator(PassphraseGenerator.parseEffList(text))
    }
    val sentence = remember(change) { Rules.describe(change) }

    Crossfade(step, animationSpec = tween(150), label = "unlock") { s ->
        when (s) {
            UStep.SUMMARY -> Page {
                Gap(Space.s6)
                Secondary("This needs your passphrase")
                Gap(Space.s2)
                Title(sentence)
                Gap(Space.s4)
                TextAction("Continue", style = Chillaxe.type.item, onClick = { step = UStep.REASON })
                TextAction("Cancel", onClick = onCancel, color = Chillaxe.colors.secondary)
            }
            UStep.REASON -> Page {
                Gap(Space.s4)
                Title("Why?")
                Gap(Space.s1)
                Secondary("Write it out in at least ${Rules.MIN_REASON_CHARS} characters. It's kept in the Reasons log.")
                Gap(Space.s2)
                Field(
                    reason, label = "Reason", singleLine = false, blockPaste = true,
                    keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                val count = reason.text.trim().length
                Secondary("$count / ${Rules.MIN_REASON_CHARS}")
                Gap(Space.s3)
                TextAction(
                    "Continue", style = Chillaxe.type.item,
                    enabled = Rules.isReasonLongEnough(reason.text.toString()),
                    onClick = { step = UStep.PASSPHRASE },
                )
                TextAction("Cancel", onClick = onCancel, color = Chillaxe.colors.secondary)
            }
            UStep.PASSPHRASE -> PassphraseStep(
                graph,
                onOk = { step = if (change == Change.ChangePassphrase) UStep.NEW_CHOICE else UStep.CONFIRM },
                onCancel = onCancel,
            )
            UStep.NEW_CHOICE -> Page {
                Gap(Space.s6)
                Title("New passphrase")
                Gap(Space.s4)
                TextAction("Generate an 8-word passphrase", style = Chillaxe.type.item, onClick = {
                    newWords = generator.generate()
                    step = UStep.NEW_SHOW
                })
                Gap(Space.s2)
                TextAction("Use my own", style = Chillaxe.type.item, onClick = { step = UStep.NEW_CUSTOM })
                Gap(Space.s3)
                TextAction("Cancel", onClick = onCancel, color = Chillaxe.colors.secondary)
            }
            UStep.NEW_SHOW -> ShowPassphrase(newWords, next = { step = UStep.NEW_CONFIRM })
            UStep.NEW_CONFIRM -> ConfirmWords(
                newWords, remember(newWords) { generator.confirmationPositions() },
                showAgain = { step = UStep.NEW_SHOW },
                confirmed = {
                    newPassphrase = newWords.joinToString(" ")
                    step = UStep.CONFIRM
                },
            )
            UStep.NEW_CUSTOM -> CustomPassphrase(done = {
                newPassphrase = it
                step = UStep.CONFIRM
            })
            UStep.CONFIRM -> Page {
                Gap(Space.s6)
                Title("Are you sure?")
                Gap(Space.s2)
                Body(sentence, color = Chillaxe.colors.secondary)
                Gap(Space.s6)
                HoldToConfirm(
                    label = if (change == Change.Exit) "Hold to exit Chillaxe" else "Hold to confirm",
                    destructive = change == Change.Exit,
                    onConfirmed = {
                        step = UStep.APPLYING
                        scope.launch {
                            graph.actions.applyUnlocked(change, reason.text.toString(), newPassphrase)
                            if (change == Change.Exit) onExited() else step = UStep.DONE
                        }
                    },
                )
                Gap(Space.s3)
                TextAction("Cancel", onClick = onCancel, color = Chillaxe.colors.secondary)
            }
            UStep.APPLYING -> Page {
                Gap(Space.s6)
                Body("Applying…", color = Chillaxe.colors.secondary)
            }
            UStep.DONE -> Page {
                Gap(Space.s6)
                Title("Done")
                Gap(Space.s2)
                Body(sentence, color = Chillaxe.colors.secondary)
                Gap(Space.s4)
                TextAction("Back to rules", style = Chillaxe.type.item, onClick = onDone)
            }
        }
    }
}

@Composable
private fun PassphraseStep(graph: Graph, onOk: () -> Unit, onCancel: () -> Unit) {
    val scope = rememberCoroutineScope()
    val field = rememberTextFieldState()
    val backoff by graph.settings.backoff.collectAsState(initial = null)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var checking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val waitMs = backoff?.let { (it.lockedUntilMs - now).coerceAtLeast(0L) } ?: 0L

    fun submit() {
        if (checking || waitMs > 0 || field.text.isEmpty()) return
        checking = true
        scope.launch {
            when (val r = graph.actions.checkPassphrase(field.text.toString())) {
                PassphraseResult.Ok -> onOk()
                is PassphraseResult.Wrong -> message = "That's not it."
                is PassphraseResult.Locked -> message = null
            }
            field.edit { replace(0, length, "") }
            checking = false
        }
    }

    Page {
        Gap(Space.s4)
        Title("Passphrase")
        Gap(Space.s3)
        SecretField(field, label = "Passphrase", onDone = ::submit)
        Gap(Space.s2)
        when {
            waitMs > 0 -> Secondary("Try again in ${formatWait(waitMs)}.")
            message != null -> Secondary(message!!)
        }
        Gap(Space.s3)
        TextAction(
            if (checking) "Checking…" else "Continue", style = Chillaxe.type.item,
            enabled = !checking && waitMs == 0L, onClick = ::submit,
        )
        TextAction("Cancel", onClick = onCancel, color = Chillaxe.colors.secondary)
    }
}

fun formatWait(ms: Long): String {
    val s = (ms + 999) / 1000
    return when {
        s < 60 -> "$s seconds"
        s < 3600 -> "${(s + 59) / 60} minutes"
        else -> "${(s + 3599) / 3600} hours"
    }
}

/**
 * Press and hold for [durationMs]. Letting go early cancels. Works with TalkBack's
 * double-tap-and-hold, which passes the hold through as a real touch. There is
 * deliberately no click action, so a plain double-tap can't confirm.
 */
@Composable
fun HoldToConfirm(label: String, destructive: Boolean = false, durationMs: Int = 3_000, onConfirmed: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var done by remember { mutableStateOf(false) }
    val color = if (destructive) Chillaxe.colors.destructive else Chillaxe.colors.text
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .semantics {
                contentDescription = "$label. Double-tap and hold for 3 seconds."
                stateDescription = "${(progress.value * 100).toInt()} percent"
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    if (done) return@awaitEachGesture
                    // Timed by the clock, not an animation: animations follow the system's
                    // animation scale, and "Remove animations" (scale 0) would confirm at once.
                    val job = scope.launch {
                        val start = SystemClock.uptimeMillis()
                        while (true) {
                            val p = ((SystemClock.uptimeMillis() - start).toFloat() / durationMs).coerceAtMost(1f)
                            progress.snapTo(p)
                            if (p >= 1f) break
                            delay(16L)
                        }
                        done = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onConfirmed()
                    }
                    waitForUpOrCancellation()
                    if (!done) {
                        job.cancel()
                        scope.launch { progress.snapTo(0f) }
                    }
                }
            },
        verticalArrangement = Arrangement.Center,
    ) {
        Text(label, style = Chillaxe.type.item, color = color)
        Box(Modifier.padding(top = Space.s2).fillMaxWidth().height(2.dp).background(Chillaxe.colors.divider), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth(progress.value).fillMaxHeight().background(color))
        }
    }
}
