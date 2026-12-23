package com.aura.music.ui.reel

import android.Manifest
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.data.reel.ReelEncoders
import com.aura.music.data.reel.ReelGallery
import com.aura.music.domain.reel.HdrKind
import com.aura.music.domain.reel.ReelAspect
import com.aura.music.domain.reel.ReelBitrate
import com.aura.music.domain.reel.ReelCodec
import com.aura.music.domain.reel.ReelFit
import com.aura.music.domain.reel.ReelGeometry
import com.aura.music.domain.reel.ReelResolution
import com.aura.music.domain.reel.ReelRules
import com.aura.music.domain.reel.ReelStorage
import com.aura.music.ui.components.AuraDialog
import com.aura.music.ui.components.AuraSegmentedControl
import com.aura.music.ui.player.SectionLabel
import com.aura.music.ui.theme.AuraTheme
import kotlin.math.roundToInt

// ───────────────────────────────────────────────────────────── 4. Format

@Composable
internal fun FormatStep(vm: ReelViewModel) {
    val context = LocalContext.current
    val draft by vm.draft.collectAsStateWithLifecycle()
    val media by vm.media.collectAsStateWithLifecycle()
    val resolutions by vm.resolutions.collectAsStateWithLifecycle()
    val hevcAvailable by vm.hevcAvailable.collectAsStateWithLifecycle()
    val m = (media as? MediaState.Ready)?.media ?: return
    var noSpace by remember { mutableStateOf<Long?>(null) }

    // Exporting: notifications (Android 13+, only to show progress; a "no" is fine) and,
    // on Android 8–9, storage access to save into Movies/LYRIX.
    fun begin() {
        val missing = vm.missingSpace()
        if (missing != null) noSpace = missing else vm.startExport()
    }
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { begin() }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (!ReelGallery.hasLegacyPermission(context)) legacy.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else begin()
    }
    val export = {
        when {
            Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED ->
                notify.launch(Manifest.permission.POST_NOTIFICATIONS)
            !ReelGallery.hasLegacyPermission(context) -> legacy.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            else -> begin()
        }
    }

    val keep = draft.keepOriginal && vm.canKeepOriginal(draft)
    val size = vm.outputSize(draft)
    val fps = ReelRules.outputFrameRate(m)

    ReelStepPage(
        title = stringResource(R.string.reel_format_title),
        text = stringResource(R.string.reel_format_text),
        button = stringResource(R.string.reel_export),
        onButton = export,
        enabled = resolutions.isNotEmpty() || keep,
    ) {
        val (aw, ah) = previewShape(vm, draft.aspect, m.width, m.height)
        val sameShape = draft.aspect == ReelAspect.Original || ReelGeometry.sameShape(m.width, m.height, aw * 1000, ah * 1000)
        ReelPictureBox(
            vm = vm,
            media = m,
            aspectW = aw,
            aspectH = ah,
            fill = draft.fit == ReelFit.Fill,
            maxHeight = 300.dp,
            offset = draft.offset,
            onOffset = vm::setOffset,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        if (draft.fit == ReelFit.Fill && !sameShape) {
            Hint(stringResource(R.string.reel_format_drag_hint))
        }
        Spacer(Modifier.height(8.dp))

        SectionLabel(stringResource(R.string.reel_format_shape))
        ScrollingSegmented(
            options = ReelAspect.entries,
            selected = draft.aspect,
            label = { stringResource(aspectLabel(it)) },
            onSelect = vm::setAspect,
        )
        if (!sameShape) {
            Spacer(Modifier.height(12.dp))
            AuraSegmentedControl(
                options = ReelFit.entries,
                selected = draft.fit,
                label = { stringResource(if (it == ReelFit.Fill) R.string.reel_format_fill else R.string.reel_format_fit) },
                onSelect = vm::setFit,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Hint(stringResource(if (draft.fit == ReelFit.Fill) R.string.reel_format_fill_hint else R.string.reel_format_fit_hint))
        }

        if (m.isVideo && draft.aspect == ReelAspect.Original) {
            if (vm.canKeepOriginal(draft)) {
                ReelSwitchRow(
                    title = stringResource(R.string.reel_format_keep),
                    hint = stringResource(R.string.reel_format_keep_hint),
                    checked = draft.keepOriginal,
                    onChange = vm::setKeepOriginal,
                )
            } else {
                Hint(stringResource(R.string.reel_format_keep_unavailable))
            }
        } else if (m.isVideo) {
            Hint(stringResource(R.string.reel_format_keep_needs_original))
        }

        if (!keep) {
            Spacer(Modifier.height(8.dp))
            SectionLabel(stringResource(R.string.reel_format_size))
            if (resolutions.isEmpty()) {
                Hint(stringResource(R.string.reel_format_no_size))
            } else {
                ScrollingSegmented(
                    options = resolutions,
                    selected = draft.resolution ?: resolutions.first(),
                    label = { it.label },
                    onSelect = vm::setResolution,
                )
                if (m.isVideo && resolutions.size < ReelResolution.entries.size) {
                    Hint(stringResource(R.string.reel_format_size_limit))
                }
            }
            if (hevcAvailable) {
                Spacer(Modifier.height(8.dp))
                SectionLabel(stringResource(R.string.reel_format_codec))
                AuraSegmentedControl(
                    options = ReelCodec.entries,
                    selected = draft.codec,
                    label = { stringResource(if (it == ReelCodec.H264) R.string.reel_format_h264 else R.string.reel_format_hevc) },
                    onSelect = vm::setCodec,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Hint(stringResource(if (draft.codec == ReelCodec.H264) R.string.reel_format_h264_hint else R.string.reel_format_hevc_hint))
            }
        }

        // What will come out.
        Spacer(Modifier.height(12.dp))
        val fpsText = if (fps % 1f == 0f) fps.roundToInt().toString() else "%.2f".format(fps)
        val summary = if (keep) {
            stringResource(R.string.reel_format_summary_keep, m.width, m.height, fpsText)
        } else if (size != null) {
            val bitrate = ReelBitrate.clampToEncoder(ReelBitrate.video(size.width, size.height, fps, draft.codec), ReelEncoders.bitrateRange(draft.codec))
            val bytes = ReelStorage.estimateOutputBytes(bitrate, draft.lengthUs)
            stringResource(R.string.reel_format_summary, size.width, size.height, fpsText, Formatter.formatShortFileSize(context, bytes))
        } else {
            ""
        }
        Text(summary, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 24.dp).fillMaxWidth())
        if (m.isVideo && ReelRules.needsFrameDrop(m)) Hint(stringResource(R.string.reel_format_fps_capped, m.frameRate.roundToInt()))
        if (!m.isVideo) Hint(stringResource(R.string.reel_format_photo_fps))
        if (m.hdr != HdrKind.None) {
            val kept = keep || ReelEncoders.canKeepHdr(draft.codec, m.hdr)
            Hint(stringResource(if (kept) R.string.reel_format_hdr_kept else R.string.reel_format_hdr_sdr))
        }
    }

    noSpace?.let { missing ->
        AuraDialog(
            title = stringResource(R.string.reel_no_space_title),
            message = stringResource(R.string.reel_no_space_text, Formatter.formatShortFileSize(context, missing)),
            onDismiss = { noSpace = null },
            confirmLabel = stringResource(R.string.reel_no_space_try),
            onConfirm = {
                noSpace = null
                begin()
            },
        )
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = AuraTheme.colors.textSecondary,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp).fillMaxWidth(),
    )
}

internal fun aspectLabel(a: ReelAspect): Int = when (a) {
    ReelAspect.Story -> R.string.reel_aspect_story
    ReelAspect.Portrait -> R.string.reel_aspect_portrait
    ReelAspect.Square -> R.string.reel_aspect_square
    ReelAspect.Original -> R.string.reel_aspect_original
}
