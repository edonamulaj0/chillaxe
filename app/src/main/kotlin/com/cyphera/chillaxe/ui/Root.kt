package com.cyphera.chillaxe.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.cyphera.chillaxe.Graph

@Composable
fun ChillaxeRoot(graph: Graph, resumes: Int) {
    var check by remember { mutableStateOf(0) }
    val owner = remember(resumes, check) { graph.policy.isDeviceOwner() }
    if (!owner) {
        NotOwnerScreen(onCheckAgain = { check++ })
    } else {
        Page { Title("Chillaxe") }
    }
}
