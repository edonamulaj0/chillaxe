package com.cyphera.chillaxe.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import com.cyphera.chillaxe.Graph
import com.cyphera.chillaxe.engine.ExitState
import com.cyphera.chillaxe.policy.Change
import com.cyphera.chillaxe.ui.theme.Chillaxe
import com.cyphera.chillaxe.ui.theme.Space

private sealed interface Route {
    data object Home : Route
    data object Rules : Route
    data object Today : Route
    data class Unlock(val change: Change) : Route
}

@Composable
fun ChillaxeRoot(graph: Graph, resumes: Int) {
    var check by remember { mutableIntStateOf(0) }
    val exit by graph.actions.exitState.collectAsState()
    val owner = remember(resumes, check) { graph.policy.isDeviceOwner() }
    val onboarded by graph.settings.onboarded.collectAsState(initial = null)
    when {
        exit != ExitState.NONE -> ExitedScreen(done = exit == ExitState.DONE)
        !owner -> NotOwnerScreen(onCheckAgain = { check++ })
        onboarded == null -> Page { }
        onboarded == false -> Onboarding(graph, resumes)
        else -> Main(graph, resumes, onExited = { check++ })
    }
}

@Composable
private fun Main(graph: Graph, resumes: Int, onExited: () -> Unit) {
    var route by remember { mutableStateOf<Route>(Route.Home) }
    // Pressing Home while elsewhere returns to the home screen.
    var lastResumes by remember { mutableIntStateOf(resumes) }
    if (resumes != lastResumes) {
        lastResumes = resumes
        if (route !is Route.Unlock) route = Route.Home
    }

    // Back on Home does nothing: this is the launcher.
    BackHandler(enabled = true) {
        route = when (route) {
            Route.Home -> Route.Home
            Route.Rules -> Route.Home
            Route.Today -> Route.Rules
            is Route.Unlock -> Route.Rules
        }
    }

    Crossfade(route, animationSpec = tween(150), label = "route") { r ->
        when (r) {
            Route.Home -> HomeScreen(graph, openRules = { route = Route.Rules })
            Route.Rules -> RulesScreen(graph, unlock = { route = Route.Unlock(it) }, openToday = { route = Route.Today })
            Route.Today -> TodayScreen(graph)
            is Route.Unlock -> UnlockFlow(
                graph, r.change,
                onCancel = { route = Route.Rules },
                onDone = { route = Route.Rules },
                onExited = onExited,
            )
        }
    }
}

@Composable
private fun ExitedScreen(done: Boolean) {
    val context = LocalContext.current
    if (!done) {
        Page {
            Gap(Space.s6)
            Title("Turning Chillaxe off…")
        }
        return
    }
    Page {
        Gap(Space.s6)
        Title("Chillaxe is off")
        Gap(Space.s2)
        Body("Every restriction is removed, every app is usable, and the site filter is off. Chillaxe's data has been deleted.")
        Gap(Space.s2)
        Body("You can uninstall it now, like any other app.", color = Chillaxe.colors.secondary)
        Gap(Space.s4)
        TextAction("Open Chillaxe in Settings", style = Chillaxe.type.item, onClick = {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()),
                )
            } catch (_: Exception) {
            }
        })
        Secondary("Choose a different home app there too, or Android will ask the next time you press Home.")
    }
}
