package com.aura.music.ui.profile

import com.aura.music.ui.components.pageBackground

import com.aura.music.ui.components.TopBarColumn

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraButtonStyle
import com.aura.music.ui.components.AuraDialog
import com.aura.music.ui.components.AuraTextAction
import com.aura.music.ui.components.AuraTextField
import com.aura.music.ui.settings.PageTopBar
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.LocalReduceMotion

/**
 * Edit profile: photo, nickname, languages, genres and artists on one full-screen page, with
 * Cancel and Save fixed at the bottom. Leaving with changes asks first. The artists open the same
 * grid as the setup.
 */
@Composable
fun EditProfilePage(editor: ProfileEditorViewModel, onClose: () -> Unit, onSaved: () -> Unit) {
    val draft by editor.draft.collectAsStateWithLifecycle()
    val cropping by editor.cropping.collectAsStateWithLifecycle()
    val photoBusy by editor.photoBusy.collectAsStateWithLifecycle()
    var choosingArtists by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val pickPhoto = rememberPhotoPicker(editor)
    val reduce = LocalReduceMotion.current
    val leave = { if (editor.hasChanges) asking = true else onClose() }
    BackHandler { if (choosingArtists) choosingArtists = false else leave() }

    AnimatedContent(
        targetState = choosingArtists,
        transitionSpec = {
            if (reduce) {
                fadeIn(tween(150)) togetherWith fadeOut(tween(120))
            } else {
                (fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 12 }) togetherWith (fadeOut(tween(140)) + slideOutVertically(tween(200)) { it / 16 })
            }
        },
        label = "editProfile",
        modifier = Modifier.fillMaxSize().pageBackground().safeDrawingPadding().imePadding(),
    ) { artists ->
        if (artists) {
            TopBarColumn(
                topBar = { PageTopBar(stringResource(R.string.profile_artists_choose), onBack = { choosingArtists = false }) },
                modifier = Modifier.fillMaxSize(),
            ) { topInset ->
                ArtistPicker(editor, Modifier.weight(1f).fillMaxWidth().padding(top = topInset)) {}
                BottomRow { AuraButton(stringResource(R.string.add_songs_done), { choosingArtists = false }, Modifier.weight(1f)) }
            }
        } else {
            TopBarColumn(
                topBar = { PageTopBar(stringResource(R.string.profile_edit), onBack = leave) },
                modifier = Modifier.fillMaxSize(),
            ) { topInset ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                ) {
                    ProfileAvatar(draft.nickname, draft.photo, 128.dp, Modifier.padding(top = 12.dp + topInset))
                    Row(Modifier.padding(top = 4.dp)) {
                        AuraTextAction(stringResource(R.string.photo_choose), pickPhoto, enabled = !photoBusy)
                        if (draft.photo != null) AuraTextAction(stringResource(R.string.photo_remove), editor::removePhoto, enabled = !photoBusy)
                    }
                    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(top = 12.dp)) {
                        PickerHeading(stringResource(R.string.setup_name_field))
                        var name by rememberSaveable(stateSaver = TextFieldValue.Saver) {
                            mutableStateOf(TextFieldValue(draft.nickname, TextRange(draft.nickname.length)))
                        }
                        val focus = LocalFocusManager.current
                        AuraTextField(
                            value = name,
                            onValueChange = { typed -> nicknameInput(name, typed).let { name = it; editor.setNickname(it.text) } },
                            placeholder = stringResource(R.string.setup_name_field),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                            modifier = Modifier.padding(top = 4.dp, bottom = 20.dp),
                        )
                        TastePicker(draft.languages, draft.genres, editor::toggleLanguage, editor::toggleGenre)
                        Spacer(Modifier.height(20.dp))
                        PickerHeading(stringResource(R.string.interests_artists))
                        if (draft.artists.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                                draft.artists.forEach { ArtistTag(it) }
                            }
                        }
                        AuraButton(
                            stringResource(R.string.profile_artists_choose),
                            { choosingArtists = true },
                            Modifier.padding(top = 4.dp, bottom = 24.dp),
                            AuraButtonStyle.Secondary,
                        )
                    }
                }
                BottomRow {
                    AuraButton(stringResource(R.string.action_cancel), leave, Modifier.weight(1f), AuraButtonStyle.Secondary)
                    AuraButton(stringResource(R.string.action_save), { editor.saveEdits(onSaved) }, Modifier.weight(1f), enabled = !photoBusy)
                }
            }
        }
    }

    cropping?.let { picture ->
        BackHandler { editor.closeCrop() }
        PhotoCropPage(picture, photoBusy, onCancel = editor::closeCrop, onUse = editor::saveCrop)
    }
    if (asking) {
        AuraDialog(
            title = stringResource(R.string.profile_discard_title),
            message = stringResource(R.string.profile_discard_text),
            confirmLabel = stringResource(R.string.profile_discard),
            dismissLabel = stringResource(R.string.profile_keep_editing),
            destructive = true,
            onConfirm = {
                asking = false
                onClose()
            },
            onDismiss = { asking = false },
        )
    }
}

@Composable
private fun BottomRow(buttons: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(), content = buttons)
    }
}
