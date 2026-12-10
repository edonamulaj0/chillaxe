package com.cyphera.chillaxe.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.cyphera.chillaxe.BuildConfig
import com.cyphera.chillaxe.Graph
import com.cyphera.chillaxe.dns.Domains
import com.cyphera.chillaxe.dns.HardBanDomains
import com.cyphera.chillaxe.policy.Bucket
import com.cyphera.chillaxe.policy.Change
import com.cyphera.chillaxe.policy.Direction
import com.cyphera.chillaxe.policy.Limits
import com.cyphera.chillaxe.policy.Rules
import com.cyphera.chillaxe.ui.theme.Chillaxe
import com.cyphera.chillaxe.ui.theme.Space
import kotlinx.coroutines.launch

/**
 * All rules in one place. Tightening applies at once. Loosening is marked
 * "needs passphrase" and opens the Unlock flow.
 */
@Composable
fun RulesScreen(graph: Graph, unlock: (Change) -> Unit, openToday: () -> Unit) {
    val scope = rememberCoroutineScope()
    val snap by graph.enforcer.snapshot.collectAsState()
    val sites by graph.db.sites().observe().collectAsState(initial = emptyList())
    var open by remember { mutableStateOf<String?>(null) }
    var picker by remember { mutableStateOf<Pair<String, Boolean>?>(null) } // pkg, raising?
    var showHard by remember { mutableStateOf(false) }
    var openSite by remember { mutableStateOf<String?>(null) }
    val newSite = rememberTextFieldState()
    var siteError by remember { mutableStateOf<String?>(null) }

    fun request(change: Change) {
        when (Rules.direction(change)) {
            Direction.TIGHTEN -> scope.launch { graph.actions.tighten(change) }
            Direction.LOOSEN -> unlock(change)
            else -> Unit
        }
        open = null
        picker = null
    }

    val items = homeApps(snap.apps, snap.rules, snap.remainingMs)

    Page {
        Gap(Space.s4)
        Title("Rules")
        Gap(Space.s1)
        TextAction("Today", onClick = openToday, color = Chillaxe.colors.secondary)

        for (bucket in Bucket.entries) {
            val inBucket = items.filter { it.rule.bucket == bucket }
            SectionLabel(bucket.label)
            if (inBucket.isEmpty()) {
                Secondary("None", Modifier.padding(bottom = Space.s1))
                continue
            }
            for (item in inBucket) {
                val r = item.rule
                val locked = bucket == Bucket.HARD_BANNED
                Row48(
                    onClick = if (locked) null else ({ open = if (open == item.info.pkg) null else item.info.pkg; picker = null }),
                    modifier = Modifier.semantics { stateDescription = describeRule(r) },
                ) {
                    Row(Modifier.fillMaxWidth()) {
                        Text(
                            item.info.label, style = Chillaxe.type.item,
                            color = if (locked) Chillaxe.colors.secondary else Chillaxe.colors.text,
                            modifier = Modifier.weight(1f),
                        )
                        if (r.bucket == Bucket.LIMITED) Secondary("${r.limitMinutes} min a day")
                        if (locked) Secondary("locked")
                    }
                }
                if (open == item.info.pkg && !locked) {
                    val move = { to: Bucket, limit: Int? ->
                        Change.MoveApp(item.info.pkg, item.info.label, r.bucket, r.limitMinutes, to, limit)
                    }
                    Column(Modifier.padding(start = Space.s2, bottom = Space.s1)) {
                        if (r.bucket != Bucket.ALLOWED) ActionLine("Allow", loosening = true) { request(move(Bucket.ALLOWED, null)) }
                        when (r.bucket) {
                            Bucket.ALLOWED -> ActionLine("Limit…", loosening = false) { picker = item.info.pkg to false }
                            Bucket.LIMITED -> {
                                ActionLine("Lower limit…", loosening = false) { picker = item.info.pkg to false }
                                ActionLine("Raise limit…", loosening = true) { picker = item.info.pkg to true }
                            }
                            Bucket.BANNED -> ActionLine("Limit…", loosening = true) { picker = item.info.pkg to true }
                            Bucket.HARD_BANNED -> Unit
                        }
                        if (r.bucket != Bucket.BANNED) ActionLine("Ban", loosening = false) { request(move(Bucket.BANNED, null)) }
                        picker?.takeIf { it.first == item.info.pkg }?.let { (_, raising) ->
                            val current = r.limitMinutes
                            val choices = when {
                                r.bucket != Bucket.LIMITED -> Limits.CHOICES
                                raising -> Limits.CHOICES.filter { it > (current ?: 0) }
                                else -> Limits.CHOICES.filter { it < (current ?: 0) }
                            }
                            if (choices.isEmpty()) {
                                Secondary("No other limit that way.")
                            } else {
                                Secondary("Minutes a day")
                                MinutePicker(selected = null, choices = choices) { m -> request(move(Bucket.LIMITED, m)) }
                            }
                        }
                    }
                }
            }
        }

        SectionLabel("Sites")
        Row48(onClick = { showHard = !showHard }) {
            Row(Modifier.fillMaxWidth()) {
                Text("${HardBanDomains.DOMAINS.size} sites always blocked", style = Chillaxe.type.item, color = Chillaxe.colors.secondary, modifier = Modifier.weight(1f))
                Secondary("locked")
            }
        }
        if (showHard) Secondary(HardBanDomains.DOMAINS.sorted().joinToString(", "), Modifier.padding(bottom = Space.s2))

        Gap(Space.s1)
        Field(
            newSite, label = "Add site",
            keyboard = KeyboardOptions(
                keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done,
                autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None,
            ),
        )
        siteError?.let { Secondary(it) }
        TextAction("Add site", onClick = {
            val domain = Domains.fromUserInput(newSite.text.toString())
            siteError = when {
                domain == null -> "That doesn't look like a site address."
                Rules.direction(Change.AddSite(domain)) == Direction.NO_CHANGE -> "That's already blocked."
                else -> null
            }
            if (domain != null && siteError == null) {
                request(Change.AddSite(domain))
                newSite.clearText()
            }
        })
        for (site in sites) {
            Row48(onClick = { openSite = if (openSite == site.domain) null else site.domain }) {
                Text(site.domain, style = Chillaxe.type.item, color = Chillaxe.colors.text)
            }
            if (openSite == site.domain) {
                Column(Modifier.padding(start = Space.s2)) {
                    ActionLine("Unblock", loosening = true) {
                        openSite = null
                        request(Change.RemoveSite(site.domain))
                    }
                }
            }
        }

        SectionLabel("Passphrase and updates")
        ActionLine("Change passphrase", loosening = true) { request(Change.ChangePassphrase) }
        if (BuildConfig.LOCK_DEV_FEATURES) {
            ActionLine("Allow an update for 15 minutes", loosening = true) { request(Change.AllowUpdate) }
        }

        Gap(Space.s8)
        TextAction(
            "Exit Chillaxe",
            onClick = { request(Change.Exit) },
            style = Chillaxe.type.secondary,
            color = Chillaxe.colors.destructive,
            description = "Exit Chillaxe, needs passphrase",
        )
        Gap(Space.s3)
    }
}

/** One action, with a quiet "needs passphrase" label when it loosens a rule. */
@Composable
private fun ActionLine(text: String, loosening: Boolean, onClick: () -> Unit) {
    Row48(onClick = onClick, modifier = Modifier.semantics {
        stateDescription = if (loosening) "needs passphrase" else "applies now"
    }) {
        Row(Modifier.fillMaxWidth()) {
            Text(text, style = Chillaxe.type.body, color = Chillaxe.colors.text, modifier = Modifier.weight(1f))
            if (loosening) Secondary("needs passphrase")
        }
    }
}
