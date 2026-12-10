package com.cyphera.chillaxe.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import com.cyphera.chillaxe.device.DevicePolicy
import com.cyphera.chillaxe.ui.theme.Chillaxe
import com.cyphera.chillaxe.ui.theme.Space

/** Shown until Chillaxe is the device owner. */
@Composable
fun NotOwnerScreen(onCheckAgain: () -> Unit) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    Page {
        Gap(Space.s6)
        Title("Chillaxe")
        Gap(Space.s3)
        Body(
            "Chillaxe turns this phone into a calm tool: only the apps you choose, daily limits on a few, " +
                "and no social media in any app or browser.",
        )
        Gap(Space.s1)
        Body("It works as the phone's device owner, so its rules can't be undone with a settings toggle.")

        SectionLabel("Before you start")
        Body("Back up anything you care about and have your passwords ready.", color = Chillaxe.colors.secondary)
        Gap(Space.s1)
        Body(
            "Remove every account from this phone (Settings, Passwords and accounts), and any other users, " +
                "private space or cloned apps. Android only allows a device owner on a phone with none of these. " +
                "You can add your accounts back afterwards.",
            color = Chillaxe.colors.secondary,
        )

        SectionLabel("Then run this from a computer")
        SelectionContainer {
            Text(DevicePolicy.ADB_COMMAND, style = Chillaxe.type.secondary.copy(fontFamily = FontFamily.Monospace), color = Chillaxe.colors.text)
        }
        TextAction(
            if (copied) "Copied" else "Copy command",
            onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("adb command", DevicePolicy.ADB_COMMAND))
                copied = true
            },
        )
        Secondary("USB debugging needs to be on (Settings, System, Developer options).")
        Gap(Space.s3)
        TextAction("I've done this", onClick = onCheckAgain, style = Chillaxe.type.item)
    }
}
