package com.aura.music.ui.reel

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.domain.reel.ReelAspect
import com.aura.music.domain.reel.ReelFit
import com.aura.music.domain.reel.ReelSound
import com.aura.music.domain.reel.asReelSound
import com.aura.music.ui.components.AuraSegmentedControl
import com.aura.music.ui.components.AuraSwitch
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberStagger
import com.aura.music.ui.player.EffectSlider
import com.aura.music.ui.player.EffectsControls
import com.aura.music.ui.theme.AuraTheme
import kotlin.math.roundToInt

// ───────────────────────────────────────────────────────────── 3. Sound

@Composable
internal fun SoundStep(vm: ReelViewModel) {
    val draft by vm.draft.collectAsStateWithLifecycle()
    val media by vm.media.collectAsStateWithLifecycle()
    val m = (media as? MediaState.Ready)?.media ?: return
    val accent = AuraTheme.colors.accent
    val sound = draft.effects.asReelSound()
    ReelStepPage(
        title = stringResource(R.string.reel_sound_title),
        text = stringResource(R.string.reel_sound_text),
        button = stringResource(R.string.setup_next),
        onButton = vm::next,
    ) {
        val (aw, ah) = previewShape(vm, draft.aspect, m.width, m.height)
        ReelPictureBox(
            vm = vm,
            media = m,
            aspectW = aw,
            aspectH = ah,
            fill = draft.fit == ReelFit.Fill,
            maxHeight = 220.dp,
            offset = draft.offset,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        Spacer(Modifier.height(16.dp))
        ScrollingSegmented(
            options = ReelSound.entries,
            selected = sound,
            label = { stringResource(soundLabel(it)) },
            onSelect = vm::chooseSound,
        )
        Text(
            stringResource(soundHint(sound)),
            style = MaterialTheme.typography.bodySmall,
            color = AuraTheme.colors.textSecondary,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        if (sound != ReelSound.Normal) {
            // The very same controls as the player's Sound effects sheet (no preset cards: the
            // row above chooses; no "Apply to": it's this reel only).
            EffectsControls(
                settings = draft.effects,
                enabled = true,
                live = false,
                accent = { accent },
                actions = vm.effectActions,
                stagger = rememberStagger(),
                onFineTuneOpened = {},
                showPresets = false,
                showScope = false,
            )
        }
        Spacer(Modifier.height(8.dp))
        ReelSwitchRow(
            title = stringResource(R.string.reel_sound_normalize),
            hint = stringResource(R.string.reel_sound_normalize_hint),
            checked = draft.normalize,
            onChange = vm::setNormalize,
        )
        if (m.isVideo) {
            if (m.hasAudio) {
                ReelSwitchRow(
                    title = stringResource(R.string.reel_sound_original),
                    hint = stringResource(R.string.reel_sound_original_hint),
                    checked = draft.originalSound,
                    onChange = vm::setOriginalSound,
                )
                if (draft.originalSound) {
                    EffectSlider(
                        label = stringResource(R.string.reel_sound_original_volume),
                        valueText = "${(draft.originalVolume * 100).roundToInt()}%",
                        value = draft.originalVolume,
                        range = 0f..1f,
                        onChange = vm::setOriginalVolume,
                    )
                }
            } else {
                Text(
                    stringResource(R.string.reel_sound_original_none),
                    style = MaterialTheme.typography.bodySmall,
                    color = AuraTheme.colors.textTertiary,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/** The box shape used by previews: the reel's shape, or the picture's own for "Original". */
internal fun previewShape(vm: ReelViewModel, aspect: ReelAspect, w: Int, h: Int): Pair<Int, Int> =
    if (aspect == ReelAspect.Original) w to h else aspect.w to aspect.h

internal fun soundLabel(s: ReelSound): Int = when (s) {
    ReelSound.Normal -> R.string.reel_sound_normal
    ReelSound.SlowedReverb -> R.string.reel_sound_slowed
    ReelSound.Nightcore -> R.string.reel_sound_nightcore
    ReelSound.DeepBass -> R.string.reel_sound_deep_bass
    ReelSound.EightD -> R.string.reel_sound_8d
    ReelSound.Custom -> R.string.reel_sound_custom
}

private fun soundHint(s: ReelSound): Int = when (s) {
    ReelSound.Normal -> R.string.reel_sound_normal_hint
    ReelSound.SlowedReverb -> R.string.reel_sound_slowed_hint
    ReelSound.Nightcore -> R.string.reel_sound_nightcore_hint
    ReelSound.DeepBass -> R.string.reel_sound_deep_bass_hint
    ReelSound.EightD -> R.string.reel_sound_8d_hint
    ReelSound.Custom -> R.string.reel_sound_custom_hint
}

/** Title + one-line hint + switch; the whole line toggles. */
@Composable
internal fun ReelSwitchRow(title: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .bouncyClickable(pressedScale = 0.99f, role = Role.Switch, enabled = enabled) { onChange(!checked) }
            .padding(horizontal = 24.dp, vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (hint != null) {
                Text(hint, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
            }
        }
        Spacer(Modifier.width(12.dp))
        AuraSwitch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
