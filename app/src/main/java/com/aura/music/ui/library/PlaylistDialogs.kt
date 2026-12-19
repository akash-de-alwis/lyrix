package com.aura.music.ui.library

import com.aura.music.ui.theme.AuraTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraButtonStyle
import com.aura.music.ui.components.AuraDialog
import com.aura.music.ui.components.AuraDialogWindow
import com.aura.music.ui.components.AuraTextField
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.drawGrain
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.LocalReduceMotion
import kotlinx.coroutines.flow.first

/** Longest playlist name allowed. */
const val MAX_PLAYLIST_NAME = 60

/**
 * The first free "My playlist #N" name: N starts at the number of playlists + 1 and goes up
 * until no playlist has that name.
 */
fun defaultPlaylistName(existing: List<String>, pattern: (Int) -> String): String {
    val taken = existing.map { it.trim().lowercase() }.toSet()
    var n = existing.size + 1
    while (pattern(n).lowercase() in taken) n++
    return pattern(n)
}

/**
 * New playlist, as a full-screen page: a dark wash of the accent, ✕ at the top left,
 * "Give your playlist a name", and the name itself big and centred (pre-filled with
 * "My playlist #N", all selected, keyboard open) above Cancel and Create.
 * Everything sits above the keyboard.
 */
@Composable
fun NewPlaylistPage(onCreate: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val library = context.appGraph.library
    val reduce = LocalReduceMotion.current
    var value by remember { mutableStateOf(TextFieldValue("")) }
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val colors = AuraTheme.colors
    val name = value.text.trim()

    AuraDialogWindow(onDismiss = onDismiss, showScrim = false) { dialog, progress ->
        // Inside the dialog's window, so the field exists before it is focused.
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) {
            val suggestion = defaultPlaylistName(library.playlists().first().map { it.name }) { n ->
                context.getString(R.string.playlist_default_name, n)
            }
            // Only fill in the suggestion if nothing was typed while it was being worked out.
            if (value.text.isEmpty()) value = TextFieldValue(suggestion, TextRange(0, suggestion.length))
            focus.requestFocus()
            keyboard?.show()
        }
        val create = { if (name.isNotEmpty()) dialog.close { onCreate(name) } }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress() }
                .drawBehind {
                    // A deep accent tint at the top fading to near-black, many small steps + grain (no bands).
                    val top = lerp(colors.background, colors.accentWash, 0.32f)
                    val steps = 12
                    val stops = Array(steps + 1) { i ->
                        val t = i / steps.toFloat()
                        val e = t * t * (3f - 2f * t)
                        t * 0.75f to lerp(top, colors.background, e)
                    }
                    drawRect(colors.background)
                    drawRect(Brush.verticalGradient(*stops, startY = 0f, endY = size.height))
                    drawGrain(0.035f)
                },
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
                    .graphicsLayer { if (!reduce) translationY = (1f - progress()) * 24.dp.toPx() },
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
                    val closeLabel = stringResource(R.string.action_close)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .bouncyClickable(pressedScale = 0.88f, onClickLabel = closeLabel) { dialog.close(onDismiss) }
                            .semantics { contentDescription = closeLabel },
                    ) {
                        Icon(AuraIcons.Close, contentDescription = null, tint = Color.White)
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    stringResource(R.string.playlist_name_title),
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() },
                )
                Spacer(Modifier.height(28.dp))
                val hint = stringResource(R.string.playlist_name_hint)
                BasicTextField(
                    value = value,
                    onValueChange = { if (it.text.length <= MAX_PLAYLIST_NAME) value = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 28.sp,
                        lineHeight = 40.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    ),
                    cursorBrush = SolidColor(Color.White),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { create() }),
                    modifier = Modifier
                        .widthIn(max = 480.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp)
                        .focusRequester(focus)
                        .onFocusChanged { focused = it.isFocused }
                        .semantics { contentDescription = hint }
                        .drawBehind {
                            // Underline only: brighter while typing.
                            val stroke = (if (focused) 2.dp else 1.dp).toPx()
                            drawLine(
                                Color.White.copy(alpha = if (focused) 0.9f else 0.4f),
                                Offset(0f, size.height - stroke / 2),
                                Offset(size.width, size.height - stroke / 2),
                                strokeWidth = stroke,
                            )
                        }
                        .padding(bottom = 10.dp),
                )
                Spacer(Modifier.height(36.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(horizontal = 32.dp)) {
                    AuraButton(
                        text = stringResource(R.string.action_cancel),
                        onClick = { dialog.close(onDismiss) },
                        style = AuraButtonStyle.Secondary,
                        modifier = Modifier.width(132.dp),
                    )
                    AuraButton(
                        text = stringResource(R.string.action_create),
                        onClick = create,
                        enabled = name.isNotEmpty(),
                        modifier = Modifier.width(132.dp),
                    )
                }
                Spacer(Modifier.weight(1.3f))
            }
        }
    }
}

/** Rename: a LYRIX dialog with the name in a LYRIX text field (all selected, keyboard open). */
@Composable
fun RenamePlaylistDialog(initialName: String, onRename: (String) -> Unit, onDismiss: () -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(initialName, TextRange(0, initialName.length))) }
    val focus = remember { FocusRequester() }
    val colors = AuraTheme.colors
    val name = value.text.trim()
    // Only complain about an empty name once it has been emptied, not before typing.
    var touched by remember { mutableStateOf(false) }
    AuraDialog(
        title = stringResource(R.string.playlist_rename),
        onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.action_save),
        confirmEnabled = name.isNotEmpty(),
        onConfirm = { onRename(name) },
    ) { dialog ->
        LaunchedEffect(Unit) { focus.requestFocus() }
        AuraTextField(
            value = value,
            onValueChange = {
                if (it.text.length <= MAX_PLAYLIST_NAME) {
                    if (it.text != value.text) touched = true
                    value = it
                }
            },
            placeholder = stringResource(R.string.playlist_name_hint),
            error = if (touched && name.isEmpty()) stringResource(R.string.playlist_name_empty) else null,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (name.isNotEmpty()) dialog.close { onRename(name) } }),
            modifier = Modifier.focusRequester(focus),
        )
    }
}

@Composable
fun DeletePlaylistDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AuraDialog(
        title = stringResource(R.string.playlist_delete_title, name),
        message = stringResource(R.string.playlist_delete_message),
        confirmLabel = stringResource(R.string.action_delete),
        destructive = true,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}
