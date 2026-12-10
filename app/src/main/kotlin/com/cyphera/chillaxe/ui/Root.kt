package com.cyphera.chillaxe.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.cyphera.chillaxe.Graph

@Composable
fun ChillaxeRoot(graph: Graph, resumes: Int) {
    var check by remember { mutableIntStateOf(0) }
    val owner = remember(resumes, check) { graph.policy.isDeviceOwner() }
    val onboarded by graph.settings.onboarded.collectAsState(initial = null)
    when {
        !owner -> NotOwnerScreen(onCheckAgain = { check++ })
        onboarded == null -> Page { }
        onboarded == false -> Onboarding(graph, resumes)
        else -> Page { Title("Chillaxe") }
    }
}
