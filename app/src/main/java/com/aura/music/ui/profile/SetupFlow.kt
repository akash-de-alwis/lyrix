package com.aura.music.ui.profile

import com.aura.music.ui.components.pageBackground

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.domain.model.Nickname
import com.aura.music.domain.model.Profile
import com.aura.music.ui.components.AuraButton
import com.aura.music.ui.components.AuraButtonStyle
import com.aura.music.ui.components.AuraTextAction
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.LocalReduceMotion
import com.aura.music.ui.theme.PillShape
import kotlinx.coroutines.delay
import com.aura.music.ui.components.AuraLogo
import com.aura.music.ui.components.AuraLogoLoader
import androidx.compose.animation.AnimatedVisibility
import com.aura.music.domain.model.AppSettings
import com.aura.music.domain.model.AppStyle
import com.aura.music.ui.settings.GlassIntensityControl
import com.aura.music.ui.settings.PaletteSwatches
import com.aura.music.ui.settings.StyleCards
import com.aura.music.ui.theme.LocalAuraPalette
import androidx.compose.foundation.shape.RoundedCornerShape

private val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** Artists needed before Done works. */
private const val MIN_ARTISTS = 3

/** "Start listening" never waits longer than this for the mixes; they carry on in the background. */
private const val LONGEST_WAIT_MS = 25_000L

/**
 * The first-run setup: Welcome, nickname, photo, languages and genres, artists, All set. Fills the
 * whole screen; each step slides in sideways. Also opened by "Replay setup" ([canClose] = true:
 * Back on the first page returns to the app).
 */
@Composable
fun SetupFlow(editor: ProfileEditorViewModel, canClose: Boolean, onClose: () -> Unit, onFinished: () -> Unit) {
    val step by editor.step.collectAsStateWithLifecycle()
    val draft by editor.draft.collectAsStateWithLifecycle()
    val cropping by editor.cropping.collectAsStateWithLifecycle()
    val photoBusy by editor.photoBusy.collectAsStateWithLifecycle()
    val reduce = LocalReduceMotion.current
    val pickPhoto = rememberPhotoPicker(editor)

    val goBack = { if (step == SetupStep.Welcome) onClose() else editor.back() }
    // On the very first page of a first run, Back leaves the app as usual.
    BackHandler(enabled = step != SetupStep.Welcome || canClose) { goBack() }

    BoxWithConstraints(Modifier.fillMaxSize().pageBackground().safeDrawingPadding().imePadding()) {
        // A phone on its side with the keyboard open leaves ~100 dp: then only the field being typed
        // in is shown (the keyboard's own Next / Search key does the rest).
        val tight = maxHeight < 240.dp
        Column(Modifier.fillMaxSize()) {
            if (!tight) SetupTopBar(step, showBack = step != SetupStep.Welcome || canClose, onBack = goBack)
            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val forward = targetState > initialState
                    if (reduce) {
                        fadeIn(tween(150)) togetherWith fadeOut(tween(120))
                    } else {
                        (slideInHorizontally(tween(380, easing = Emphasized)) { if (forward) it / 3 else -it / 3 } + fadeIn(tween(260, delayMillis = 60))) togetherWith
                            (slideOutHorizontally(tween(380, easing = Emphasized)) { if (forward) -it / 3 else it / 3 } + fadeOut(tween(160)))
                    }
                },
                label = "setupStep",
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { shown ->
                when (shown) {
                    SetupStep.Welcome -> WelcomeStep(onNext = editor::next)
                    SetupStep.Nickname -> NicknameStep(draft.nickname, tight, editor::setNickname, onNext = editor::next, onSkip = editor::skip)
                    SetupStep.Photo -> PhotoStep(draft, photoBusy, pickPhoto, editor::removePhoto, onNext = editor::next, onSkip = editor::skip)
                    SetupStep.Look -> LookStep(onNext = editor::next)
                    SetupStep.Taste -> StepPage(
                        title = stringResource(R.string.setup_taste_title),
                        text = stringResource(R.string.setup_taste_text),
                        centred = false,
                        button = stringResource(R.string.setup_next),
                        enabled = draft.languages.isNotEmpty() || draft.genres.isNotEmpty(),
                        onButton = editor::next,
                        skip = stringResource(R.string.setup_skip),
                        onSkip = editor::skip,
                    ) {
                        TastePicker(draft.languages, draft.genres, editor::toggleLanguage, editor::toggleGenre, Modifier.padding(top = 20.dp).fillMaxWidth())
                    }
                    SetupStep.Artists -> Column(Modifier.fillMaxSize()) {
                        ArtistPicker(editor, Modifier.weight(1f).fillMaxWidth()) {
                            if (!tight) Column {
                                StepHeading(stringResource(R.string.setup_artists_title), centred = false)
                                val n = draft.artists.size
                                StepText(pluralStringResource(R.plurals.artists_chosen, n, n), centred = false, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                            }
                        }
                        if (!tight) StepButtons(
                            button = stringResource(R.string.add_songs_done),
                            enabled = draft.artists.size >= MIN_ARTISTS,
                            onButton = editor::next,
                            skip = stringResource(R.string.setup_skip),
                            onSkip = editor::skip,
                        )
                    }
                    SetupStep.AllSet -> AllSetStep(editor, draft, onFinished)
                }
            }
        }
    }

    cropping?.let { picture ->
        BackHandler { editor.closeCrop() }
        PhotoCropPage(picture, photoBusy, onCancel = editor::closeCrop, onUse = editor::saveCrop)
    }
}

/** The back arrow and, in the middle, one short line per step (filled up to the current one). */
@Composable
private fun SetupTopBar(step: SetupStep, showBack: Boolean, onBack: () -> Unit) {
    val haptics = rememberHaptics()
    val total = SetupStep.entries.size
    val progress = stringResource(R.string.setup_step, step.ordinal + 1, total)
    Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp)) {
        if (showBack) {
            val label = stringResource(R.string.action_back)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(48.dp)
                    .bouncyClickable(pressedScale = 0.85f) {
                        haptics.tap()
                        onBack()
                    },
            ) {
                Icon(AuraIcons.ArrowBack, contentDescription = label)
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .align(Alignment.Center)
                .clearAndSetSemantics { contentDescription = progress },
        ) {
            repeat(total) { i ->
                val color by animateColorAsState(
                    if (i <= step.ordinal) AuraTheme.colors.accentLine else Color.White.copy(alpha = 0.18f),
                    tween(if (LocalReduceMotion.current) 0 else 250),
                    label = "setupProgress",
                )
                Box(Modifier.size(width = 24.dp, height = 4.dp).clip(PillShape).background(color))
            }
        }
    }
}

// ----------------------------------------------------------------- page layout

@Composable
private fun StepHeading(text: String, centred: Boolean, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.headlineLarge,
        textAlign = if (centred) TextAlign.Center else TextAlign.Start,
        modifier = modifier.fillMaxWidth().semantics { heading() },
    )
}

@Composable
private fun StepText(text: String, centred: Boolean, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = AuraTheme.colors.textSecondary,
        textAlign = if (centred) TextAlign.Center else TextAlign.Start,
        modifier = modifier.padding(top = 8.dp).fillMaxWidth(),
    )
}

/** The solid pill fixed at the bottom, and the small Skip link under it. */
@Composable
private fun StepButtons(
    button: String,
    onButton: () -> Unit,
    enabled: Boolean = true,
    loading: Boolean = false,
    skip: String? = null,
    onSkip: () -> Unit = {},
    second: (@Composable () -> Unit)? = null,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = if (skip == null) 24.dp else 4.dp),
    ) {
        AuraButton(button, onButton, Modifier.widthIn(max = 480.dp).fillMaxWidth(), enabled = enabled, loading = loading)
        second?.invoke()
        if (skip != null) AuraTextAction(skip, onSkip, color = AuraTheme.colors.textSecondary)
    }
}

/** A step: heading, a line of text and [content] (scrolls when there's no room), with the buttons fixed below. */
@Composable
private fun StepPage(
    title: String,
    text: String?,
    centred: Boolean,
    button: String,
    onButton: () -> Unit,
    enabled: Boolean = true,
    loading: Boolean = false,
    skip: String? = null,
    onSkip: () -> Unit = {},
    second: (@Composable () -> Unit)? = null,
    tight: Boolean = false,
    above: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit = {},
) {
    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = if (centred) Arrangement.Center else Arrangement.Top,
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                above?.invoke()
                if (!tight) StepHeading(title, centred)
                if (text != null) StepText(text, centred)
                content()
            }
        }
        if (!tight) StepButtons(button, onButton, enabled, loading, skip, onSkip, second)
    }
}

// ----------------------------------------------------------------------- steps

@Composable
private fun WelcomeStep(onNext: () -> Unit) {
    StepPage(
        title = stringResource(R.string.setup_welcome_title),
        text = stringResource(R.string.setup_welcome_text),
        centred = true,
        button = stringResource(R.string.setup_get_started),
        onButton = onNext,
        above = {
            // The LYRIX logo in the palette's colours (the original off-white in the default one).
            AuraLogo(96.dp, Modifier.padding(bottom = 40.dp), description = stringResource(R.string.logo_description))
        },
    )
}

@Composable
private fun NicknameStep(nickname: String, tight: Boolean, onChange: (String) -> Unit, onNext: () -> Unit, onSkip: () -> Unit) {
    val ready = Nickname.clean(nickname).isNotEmpty()
    StepPage(
        title = stringResource(R.string.setup_name_title),
        text = null,
        centred = true,
        tight = tight,
        button = stringResource(R.string.setup_next),
        enabled = ready,
        onButton = onNext,
        skip = stringResource(R.string.setup_skip_for_now),
        onSkip = onSkip,
    ) {
        val focus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) {
            focus.requestFocus()
            keyboard?.show()
        }
        var value by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(nickname, TextRange(nickname.length))) }
        val label = stringResource(R.string.setup_name_field)
        BasicTextField(
            value = value,
            onValueChange = { typed -> nicknameInput(value, typed).let { value = it; onChange(it.text) } },
            singleLine = true,
            textStyle = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp, lineHeight = 40.sp, color = Color.White, textAlign = TextAlign.Center),
            cursorBrush = SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { if (ready) onNext() }),
            modifier = Modifier
                .padding(top = if (tight) 0.dp else 28.dp)
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .focusRequester(focus)
                .semantics { contentDescription = label }
                .drawBehind {
                    val line = 2.dp.toPx()
                    drawLine(Color.White.copy(alpha = 0.9f), Offset(0f, size.height - line / 2), Offset(size.width, size.height - line / 2), line)
                }
                .padding(bottom = 10.dp),
        )
    }
}

/** Keeps a nickname field within its 20 characters: a full field ignores more typing, a long paste keeps its beginning. */
internal fun nicknameInput(old: TextFieldValue, typed: TextFieldValue): TextFieldValue {
    val text = Nickname.limit(typed.text)
    return when {
        text == typed.text -> typed
        Nickname.length(old.text) >= Nickname.MAX -> old
        else -> TextFieldValue(text, TextRange(text.length))
    }
}

@Composable
private fun PhotoStep(draft: Profile, busy: Boolean, onPick: () -> Unit, onRemove: () -> Unit, onNext: () -> Unit, onSkip: () -> Unit) {
    val has = draft.photo != null
    StepPage(
        title = stringResource(R.string.setup_photo_title),
        text = stringResource(R.string.setup_photo_text),
        centred = true,
        button = stringResource(if (has) R.string.setup_next else R.string.photo_choose),
        loading = busy,
        onButton = if (has) onNext else onPick,
        second = if (!has) null else {
            { AuraButton(stringResource(R.string.photo_change), onPick, Modifier.padding(top = 12.dp).widthIn(max = 480.dp).fillMaxWidth(), AuraButtonStyle.Secondary) }
        },
        skip = stringResource(R.string.setup_skip),
        onSkip = onSkip,
    ) {
        ProfileAvatar(draft.nickname, draft.photo, 160.dp, Modifier.padding(top = 32.dp))
        if (has) AuraTextAction(stringResource(R.string.photo_remove), onRemove, Modifier.padding(top = 8.dp))
    }
}

/**
 * Choose your look: Classic or Glass, each a live miniature of Home. Choosing restyles this
 * whole setup at once (background, buttons, progress, fields), and so do the palette swatches
 * and, for Glass, the strength. The choice is saved as it is tapped; Continue moves on. There is
 * no Skip: Continue keeps whatever is chosen (Classic unless changed).
 */
@Composable
private fun LookStep(onNext: () -> Unit) {
    val graph = LocalContext.current.appGraph
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val s = settings ?: AppSettings()
    val change: ((AppSettings) -> AppSettings) -> Unit = { graph.settings.update(it) }
    StepPage(
        title = stringResource(R.string.setup_look_title),
        text = stringResource(R.string.setup_look_text),
        centred = false,
        button = stringResource(R.string.setup_continue),
        onButton = onNext,
    ) {
        StyleCards(
            selected = s.appStyle,
            onSelect = { style -> change { it.copy(appStyle = style) } },
            modifier = Modifier.padding(top = 20.dp).widthIn(max = 520.dp).fillMaxWidth(),
        )
        Text(
            stringResource(R.string.look_palette_swatches),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 20.dp, bottom = 4.dp).fillMaxWidth(),
        )
        PaletteSwatches(selectedId = LocalAuraPalette.current.id, onSelect = { id -> change { it.copy(paletteId = id) } }, modifier = Modifier.fillMaxWidth())
        AnimatedVisibility(visible = s.appStyle == AppStyle.Glass) {
            GlassIntensityControl(
                selected = s.glassIntensity,
                onSelect = { i -> change { it.copy(glassIntensity = i) } },
                modifier = Modifier.padding(top = 16.dp).widthIn(max = 520.dp).fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun AllSetStep(editor: ProfileEditorViewModel, draft: Profile, onFinished: () -> Unit) {
    val mixes by editor.mixes.collectAsStateWithLifecycle()
    val status by LocalContext.current.appGraph.smartMixes.status.collectAsStateWithLifecycle()
    var waitedLong by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(LONGEST_WAIT_MS)
        waitedLong = true
    }
    val name = Nickname.clean(draft.nickname)
    val building = mixes == MixesStep.Building
    StepPage(
        title = if (name.isEmpty()) stringResource(R.string.setup_done_title) else stringResource(R.string.setup_done_title_name, name),
        text = null,
        centred = true,
        button = stringResource(R.string.setup_start),
        enabled = !building || waitedLong,
        onButton = onFinished,
        above = { ProfileAvatar(draft.nickname, draft.photo, 112.dp, Modifier.padding(bottom = 24.dp)) },
    ) {
        StepText(
            stringResource(
                when (mixes) {
                    MixesStep.Building -> R.string.setup_done_building
                    MixesStep.Ready -> R.string.setup_done_ready
                    MixesStep.Offline -> R.string.setup_done_offline
                    MixesStep.Failed -> R.string.setup_done_failed
                    MixesStep.NothingChosen -> R.string.setup_done_nothing
                },
            ),
            centred = true,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        // Room for the logo and the progress line is always kept, so nothing jumps when they go.
        AuraLogoLoader(building, size = 40.dp, modifier = Modifier.padding(top = 24.dp))
        Box(Modifier.padding(top = 16.dp).size(width = 200.dp, height = 4.dp)) {
            if (building) {
                val share by animateFloatAsState(status.progress.coerceAtLeast(0.04f), tween(if (LocalReduceMotion.current) 0 else 500), label = "mixProgress")
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(PillShape)
                        .background(Color.White.copy(alpha = 0.15f))
                        .semantics { progressBarRangeInfo = ProgressBarRangeInfo(status.progress, 0f..1f) },
                ) {
                    Spacer(Modifier.fillMaxHeight().fillMaxWidth(share).clip(PillShape).background(AuraTheme.colors.accentLine))
                }
            }
        }
    }
}
