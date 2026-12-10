package com.cyphera.chillaxe

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import com.cyphera.chillaxe.ui.ChillaxeRoot
import com.cyphera.chillaxe.ui.theme.ChillaxeTheme

class MainActivity : ComponentActivity() {
    /** Bumped on every resume so the UI re-checks device-owner state and usage access. */
    private val resumes = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ChillaxeTheme {
                ChillaxeRoot(graph, resumes.intValue)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumes.intValue++
        graph.sweepAsync("launcher resume")
    }
}
