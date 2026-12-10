package com.cyphera.chillaxe.ui

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.modifier.filterTextContextMenuComponents
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.cyphera.chillaxe.policy.Limits
import com.cyphera.chillaxe.ui.theme.Chillaxe
import com.cyphera.chillaxe.ui.theme.Space

/** A full screen with the standard side margins, scrolling, and room for system bars and the keyboard. */
@Composable
fun Page(
    modifier: Modifier = Modifier,
    scroll: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val base = modifier
        .fillMaxSize()
        .background(Chillaxe.colors.background)
        .safeDrawingPadding()
        .imePadding()
    Column(
        (if (scroll) base.verticalScroll(rememberScrollState()) else base)
            .padding(horizontal = Space.side, vertical = Space.s3),
        content = content,
    )
}

@Composable
fun Title(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = Chillaxe.type.title, color = Chillaxe.colors.text,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
fun Body(text: String, modifier: Modifier = Modifier, color: Color = Chillaxe.colors.text) {
    Text(text, style = Chillaxe.type.body, color = color, modifier = modifier)
}

@Composable
fun Secondary(text: String, modifier: Modifier = Modifier, color: Color = Chillaxe.colors.secondary) {
    Text(text, style = Chillaxe.type.secondary, color = color, modifier = modifier)
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = Chillaxe.type.secondary, color = Chillaxe.colors.secondary,
        modifier = modifier.padding(top = Space.s3, bottom = Space.s1).semantics { heading() },
    )
}

@Composable
fun Gap(height: androidx.compose.ui.unit.Dp = Space.s2) = Spacer(Modifier.height(height))

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Chillaxe.colors.divider))
}

/**
 * A plain text button: no ripple, no container, at least 48dp tall.
 * Emphasis comes from [style] (weight and size), not colour.
 */
@Composable
fun TextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: TextStyle = Chillaxe.type.body,
    color: Color = Chillaxe.colors.text,
    description: String? = null,
) {
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .heightIn(min = Space.touch)
            .clickable(
                interactionSource = source, indication = null, enabled = enabled,
                role = Role.Button, onClick = onClick,
            )
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(text, style = style, color = if (enabled) color else Chillaxe.colors.secondary)
    }
}

/** A list row with optional long press. */
@Composable
fun Row48(
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    longClickLabel: String? = null,
    role: Role = Role.Button,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = Space.touch)
            .then(
                if (onClick != null || onLongClick != null) {
                    Modifier.combinedClickable(
                        interactionSource = source, indication = null, role = role,
                        onLongClickLabel = longClickLabel,
                        onLongClick = onLongClick, onClick = onClick ?: {},
                    )
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.CenterStart,
    ) { content() }
}

/** An underlined text field in the house style. */
@Composable
fun Field(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    input: InputTransformation? = null,
    singleLine: Boolean = true,
    blockPaste: Boolean = false,
) {
    Column(modifier.fillMaxWidth()) {
        BasicTextField(
            state = state,
            textStyle = Chillaxe.type.item.copy(color = Chillaxe.colors.text),
            cursorBrush = SolidColor(Chillaxe.colors.text),
            keyboardOptions = keyboard,
            inputTransformation = if (blockPaste) NoPaste else input,
            lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(minHeightInLines = 3),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Space.touch)
                .padding(vertical = Space.s1)
                .then(if (blockPaste) Modifier.noPaste() else Modifier)
                .semantics { contentDescription = label },
        )
        Hairline()
    }
}

/** A masked field for passphrases. */
@Composable
fun SecretField(state: TextFieldState, label: String, modifier: Modifier = Modifier, onDone: () -> Unit = {}) {
    Column(modifier.fillMaxWidth()) {
        BasicSecureTextField(
            state = state,
            textStyle = Chillaxe.type.item.copy(color = Chillaxe.colors.text),
            cursorBrush = SolidColor(Chillaxe.colors.text),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            onKeyboardAction = { onDone() },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Space.touch)
                .padding(vertical = Space.s1)
                .semantics { contentDescription = label },
        )
        Hairline()
    }
}

/**
 * Blocks pasting, in two layers.
 *
 * - [noPaste] takes Paste out of the text toolbar and ignores the paste keys.
 * - Keyboards can still paste from their own clipboard strip, and Android gives the
 *   field no reliable "this was a paste" signal. So [NoPaste] also rejects any single
 *   edit that inserts more than [MAX_BURST] characters. Typing, swipe typing and word
 *   suggestions stay under that; a 50-character reason can't arrive in one piece.
 */
object NoPaste : InputTransformation {
    const val MAX_BURST = 20

    override fun TextFieldBuffer.transformInput() {
        if (length - originalText.length > MAX_BURST) revertAllChanges()
    }
}

/** No Paste in the text toolbar, and the paste keys (Paste, Ctrl+V, Shift+Insert) do nothing. */
fun Modifier.noPaste(): Modifier = this
    .filterTextContextMenuComponents { it.key != TextContextMenuKeys.PasteKey }
    .onPreviewKeyEvent { e ->
        e.key == Key.Paste ||
            (e.key == Key.V && (e.isCtrlPressed || e.isMetaPressed)) ||
            (e.key == Key.Insert && e.isShiftPressed)
    }

/** The daily-limit choices as a row of text buttons. The selected one is in the regular weight. */
@Composable
fun MinutePicker(selected: Int?, choices: List<Int> = Limits.CHOICES, onPick: (Int) -> Unit) {
    FlowRow {
        for (m in choices) {
            val isSel = m == selected
            TextAction(
                "$m",
                onClick = { onPick(m) },
                style = if (isSel) Chillaxe.type.item else Chillaxe.type.item.copy(fontWeight = FontWeight.Light),
                color = if (isSel) Chillaxe.colors.text else Chillaxe.colors.secondary,
                description = "$m minutes" + if (isSel) ", selected" else "",
                modifier = Modifier.padding(end = Space.s3),
            )
        }
    }
}

/** Keeps the passphrase out of screenshots and the Recents preview while it's on screen. */
@Composable
fun SecureWindow() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}
