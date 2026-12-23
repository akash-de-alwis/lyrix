package com.aura.music.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * The four icon sizes used in the app. Pick one of these instead of a loose number.
 * (Tiny badges drawn on top of covers are the only exception.)
 */
object AuraIconSize {
    val Small = 20.dp
    val Medium = 24.dp
    val Large = 28.dp
    val XLarge = 32.dp
}

/**
 * Every icon in the app, in one place: change an icon here and it changes everywhere.
 *
 * One family only: Phosphor Icons (MIT licence, see THIRD_PARTY_LICENSES), converted from
 * the official SVGs into [PhosphorPaths] by tools/phosphor/generate.mjs.
 *  - Regular weight = resting / not selected.
 *  - Fill weight = selected / active (names ending in "Filled").
 *  - Bold weight = the shuffle / repeat transport toggles.
 * A few icons are drawn by hand in the same style (marked "custom"): the rounded
 * transport shapes, the Library bars and the slowed + reverb vinyl.
 *
 * Never decoration: an icon always shows what the feature does (rule 9 in CLAUDE.md).
 *
 * Icons are single-colour: the colour always comes from the `tint` (the theme), never from here.
 */
object AuraIcons {
    // ── Bottom tabs (outline when resting, filled when selected) ──
    val HomeOutlined by lazy { ph(PhosphorPaths.HouseRegular) }
    val HomeFilled by lazy { ph(PhosphorPaths.HouseFill) }
    val Search by lazy { ph(PhosphorPaths.MagnifyingGlassRegular) }
    /** The selected Search tab: the same magnifier in Phosphor's bold weight (a filled one reads as a blob). */
    val SearchBold by lazy { ph(PhosphorPaths.MagnifyingGlassBold) }
    /** Custom: three upright bars, the right one leaning a little (outline). */
    val LibraryOutlined by lazy { library(filled = false) }
    /** Custom: the same three bars, solid. */
    val LibraryFilled by lazy { library(filled = true) }
    /** The Create tab: a plain plus (never stays selected, so it has no filled form). */
    val Create by lazy { ph(PhosphorPaths.PlusRegular) }

    // ── Transport (custom: solid shapes with rounded corners) ──
    val Play by lazy { rounded(PlayShape) }
    val Pause by lazy { rounded(PauseShape) }
    val SkipNext by lazy { rounded(NextShape, bar = "M18.2,6.6V17.4") }
    val SkipPrevious by lazy { rounded(PreviousShape, bar = "M5.8,6.6V17.4") }
    val Shuffle by lazy { ph(PhosphorPaths.ShuffleBold) }
    val Repeat by lazy { ph(PhosphorPaths.RepeatBold) }
    /** Same arrows as [Repeat]; the player adds a small "1" badge on top. */
    val RepeatOne by lazy { ph(PhosphorPaths.RepeatBold) }

    // ── Song actions ──
    val HeartOutline by lazy { ph(PhosphorPaths.HeartRegular) }
    val Heart by lazy { ph(PhosphorPaths.HeartFill) }
    /** Circle with a down arrow: "download". */
    val Download by lazy { ph(PhosphorPaths.ArrowCircleDownRegular) }
    /** A solid circle with a tick: "saved for offline". */
    val DownloadDone by lazy { ph(PhosphorPaths.CheckCircleFill) }
    /** The filled download arrow (the Downloads cover picture). */
    val DownloadFilled by lazy { ph(PhosphorPaths.ArrowCircleDownFill) }
    val PlayNext by lazy { ph(PhosphorPaths.ArrowBendDownRightRegular) }
    val QueueAdd by lazy { ph(PhosphorPaths.ListPlusRegular) }
    val PlaylistAdd by lazy { ph(PhosphorPaths.MusicNotesPlusRegular) }
    val Share by lazy { ph(PhosphorPaths.ShareNetworkRegular) }
    val Radio by lazy { ph(PhosphorPaths.RadioRegular) }
    val Delete by lazy { ph(PhosphorPaths.TrashRegular) }
    val RemoveCircle by lazy { ph(PhosphorPaths.MinusCircleRegular) }
    val Edit by lazy { ph(PhosphorPaths.PencilSimpleRegular) }
    val Add by lazy { ph(PhosphorPaths.PlusRegular) }
    /** "Add songs" on a playlist page: a plus in a circle. */
    val AddCircle by lazy { ph(PhosphorPaths.PlusCircleRegular) }
    /** Opens a web page outside the app. */
    val ExternalLink by lazy { ph(PhosphorPaths.ArrowSquareOutRegular) }
    val Check by lazy { ph(PhosphorPaths.CheckRegular) }

    // ── Player extras ──
    /** The play queue (list with a note). */
    val Queue by lazy { ph(PhosphorPaths.QueueRegular) }
    val Lyrics by lazy { ph(PhosphorPaths.MicrophoneStageRegular) }
    /** Crescent moon: the sleep timer. */
    val Moon by lazy { ph(PhosphorPaths.MoonRegular) }
    /** Sliders: the equalizer and the Custom effect preset. */
    val Tune by lazy { ph(PhosphorPaths.SlidersHorizontalRegular) }
    val TuneFilled by lazy { ph(PhosphorPaths.SlidersHorizontalFill) }
    val ClearAll by lazy { ph(PhosphorPaths.BroomRegular) }
    val DragHandle by lazy { ph(PhosphorPaths.DotsSixVerticalRegular) }

    // ── Slowed + reverb and the other effect presets ──
    /** Custom: a vinyl record outline with two echo arcs (slowed + reverb is off). */
    val SlowedReverb by lazy { slowedOff() }
    /** Custom: a solid vinyl record with tiny equaliser bars (slowed + reverb is on). */
    val SlowedReverbOn by lazy { slowedOn() }
    val Bolt by lazy { ph(PhosphorPaths.LightningRegular) }
    val BoltFilled by lazy { ph(PhosphorPaths.LightningFill) }
    /** Speaker with sound waves: Deep bass. */
    val Speaker by lazy { ph(PhosphorPaths.SpeakerHighRegular) }
    val SpeakerFilled by lazy { ph(PhosphorPaths.SpeakerHighFill) }
    /** Headphones: 8D (it only works with headphones on). */
    val Headphones by lazy { ph(PhosphorPaths.HeadphonesRegular) }
    val HeadphonesFilled by lazy { ph(PhosphorPaths.HeadphonesFill) }

    // ── Navigation ──
    val ArrowBack by lazy { ph(PhosphorPaths.ArrowLeftRegular) }
    val Close by lazy { ph(PhosphorPaths.XRegular) }
    val ChevronDown by lazy { ph(PhosphorPaths.CaretDownRegular) }
    val ChevronUp by lazy { ph(PhosphorPaths.CaretUpRegular) }
    val ChevronRight by lazy { ph(PhosphorPaths.CaretRightRegular) }
    /** Three round dots, standing up: the menu in the player's header. */
    val MoreVert by lazy { ph(PhosphorPaths.DotsThreeVerticalBold) }
    /** Three round dots in a row: the menu on list rows and page action rows. */
    val MoreHoriz by lazy { ph(PhosphorPaths.DotsThreeBold) }
    /** ↖ arrow: put a suggestion into the search box without searching yet. */
    val FillIn by lazy { ph(PhosphorPaths.ArrowUpLeftRegular) }
    val History by lazy { ph(PhosphorPaths.ClockCounterClockwiseRegular) }
    val Settings by lazy { ph(PhosphorPaths.GearSixRegular) }

    // ── Things in lists ──
    val MusicNote by lazy { ph(PhosphorPaths.MusicNoteRegular) }
    val Person by lazy { ph(PhosphorPaths.UserRegular) }
    val Album by lazy { ph(PhosphorPaths.VinylRecordRegular) }
    val Playlist by lazy { ph(PhosphorPaths.PlaylistRegular) }
    val TrendingUp by lazy { ph(PhosphorPaths.TrendUpRegular) }

    // ── States and messages ──
    val CloudOff by lazy { ph(PhosphorPaths.CloudSlashRegular) }
    val Warning by lazy { ph(PhosphorPaths.WarningRegular) }
    val Refresh by lazy { ph(PhosphorPaths.ArrowClockwiseRegular) }
    val Info by lazy { ph(PhosphorPaths.InfoRegular) }

    // ── Settings ──
    val Storage by lazy { ph(PhosphorPaths.HardDrivesRegular) }
    val Wifi by lazy { ph(PhosphorPaths.WifiHighRegular) }
    /** Sound wave: audio quality. */
    val GraphicEq by lazy { ph(PhosphorPaths.WaveformRegular) }
    /** Two overlapping circles: crossfade. */
    val Crossfade by lazy { ph(PhosphorPaths.IntersectRegular) }
    /** Keep playing when the queue ends. */
    val AllInclusive by lazy { ph(PhosphorPaths.InfinityRegular) }
    /** Look and feel: colour palettes. */
    val Palette by lazy { ph(PhosphorPaths.PaletteRegular) }
    /** Home-screen app icon (Match app icon to palette). */
    val AppIcon by lazy { ph(PhosphorPaths.SquaresFourRegular) }
    /** Half-dark circle: pure black background. */
    val HalfCircle by lazy { ph(PhosphorPaths.CircleHalfRegular) }
    /** Film strip: the app's animations. */
    val Animation by lazy { ph(PhosphorPaths.FilmStripRegular) }
    val PlayCircle by lazy { ph(PhosphorPaths.PlayCircleRegular) }

    // Reel creator: a film slate = "make a video"; the rest say exactly what their step does.
    val Reel by lazy { ph(PhosphorPaths.FilmSlateRegular) }
    val Photo by lazy { ph(PhosphorPaths.ImageRegular) }
    val VideoCamera by lazy { ph(PhosphorPaths.VideoCameraRegular) }
    val Crop by lazy { ph(PhosphorPaths.CropRegular) }
    val FitFrame by lazy { ph(PhosphorPaths.FrameCornersRegular) }
    val SpeakerOff by lazy { ph(PhosphorPaths.SpeakerSlashRegular) }
    val Trim by lazy { ph(PhosphorPaths.ScissorsRegular) }
    // Reel Studio tabs (outline = idle, filled = chosen, like the bottom bar).
    val MusicNoteFilled by lazy { ph(PhosphorPaths.MusicNoteFill) }
    val Waveform by lazy { ph(PhosphorPaths.WaveformRegular) }
    val WaveformFilled by lazy { ph(PhosphorPaths.WaveformFill) }
    val CropFilled by lazy { ph(PhosphorPaths.CropFill) }
    /** "HD": the reel's resolution and file quality. */
    val Quality by lazy { ph(PhosphorPaths.HighDefinitionRegular) }
    val QualityFilled by lazy { ph(PhosphorPaths.HighDefinitionFill) }
    val Pin by lazy { ph(PhosphorPaths.PushPinRegular) }
    val Import by lazy { ph(PhosphorPaths.TrayArrowDownRegular) }
    val Backup by lazy { ph(PhosphorPaths.CloudArrowUpRegular) }
    val Restore by lazy { ph(PhosphorPaths.CloudArrowDownRegular) }

    // ── Updates and About (Phase 10) ──
    /** Arrow up in a circle: a newer version of the app. */
    val Update by lazy { ph(PhosphorPaths.ArrowCircleUpRegular) }
    /** Badge with a tick: up to date / verified. */
    val Verified by lazy { ph(PhosphorPaths.SealCheckRegular) }
    /** Shield with a tick: your data and privacy. */
    val Privacy by lazy { ph(PhosphorPaths.ShieldCheckRegular) }
    /** Two scripts: songs in Sinhala (and other languages). */
    val Languages by lazy { ph(PhosphorPaths.TranslateRegular) }
    /** Scales: legal notice. */
    val Legal by lazy { ph(PhosphorPaths.ScalesRegular) }
    /** </>: open-source licences. */
    val Code by lazy { ph(PhosphorPaths.CodeRegular) }
    val Copy by lazy { ph(PhosphorPaths.CopyRegular) }
    /** Hidden developer options. */
    val Wrench by lazy { ph(PhosphorPaths.WrenchRegular) }
    // Link rows on About (only shown when a link is filled in).
    val Website by lazy { ph(PhosphorPaths.GlobeSimpleRegular) }
    val GitHub by lazy { ph(PhosphorPaths.GithubLogoRegular) }
    val Instagram by lazy { ph(PhosphorPaths.InstagramLogoRegular) }
    val Email by lazy { ph(PhosphorPaths.EnvelopeSimpleRegular) }
}

// ─────────────────────────── builders ───────────────────────────

private val Ink = SolidColor(Color.Black) // replaced by the tint when drawn

/** A Phosphor icon (drawn on its 256 × 256 grid, shown at 24 dp unless sized). */
private fun ph(pathData: String): ImageVector =
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 256f, viewportHeight = 256f)
        .addPath(pathData = addPathNodes(pathData), fill = Ink)
        .build()

/*
 * Transport shapes on a 24 × 24 grid. Each is filled AND outlined with a 2.6-wide
 * round-joined stroke of the same colour, which turns every sharp corner into a soft,
 * rounded one (no sharp squares). PlayPause.kt morphs between the same play and pause shapes.
 */
internal const val TransportStroke = 2.6f
private const val PlayShape = "M8.4,6.4L18.2,12L8.4,17.6Z"
private const val PauseShape = "M7,6.4H9.2V17.6H7ZM14.8,6.4H17V17.6H14.8Z"
private const val NextShape = "M5.6,6.8L14,12L5.6,17.2Z"
private const val PreviousShape = "M18.4,6.8L10,12L18.4,17.2Z"

private fun rounded(shape: String, bar: String? = null): ImageVector {
    val b = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(
            pathData = addPathNodes(shape),
            fill = Ink,
            stroke = Ink,
            strokeLineWidth = TransportStroke,
            strokeLineJoin = StrokeJoin.Round,
        )
    if (bar != null) {
        b.addPath(pathData = addPathNodes(bar), stroke = Ink, strokeLineWidth = 2.8f, strokeLineCap = StrokeCap.Round)
    }
    return b.build()
}

/** A rounded rectangle path on the 24 grid. */
private fun roundRect(x: Float, y: Float, w: Float, h: Float, r: Float): String =
    "M${x + r},${y}H${x + w - r}A$r,$r,0,0,1,${x + w},${y + r}V${y + h - r}A$r,$r,0,0,1,${x + w - r},${y + h}" +
        "H${x + r}A$r,$r,0,0,1,$x,${y + h - r}V${y + r}A$r,$r,0,0,1,${x + r},${y}Z"

/**
 * LYRIX's own Library mark (drawn for this app): three upright bars like spines on a
 * shelf, the right-hand one leaning 14° against the others. Outline = 1.5 lines (the
 * same weight as the Phosphor regular icons); filled = the same bars, solid.
 */
private fun library(filled: Boolean): ImageVector {
    val inset = if (filled) 0f else Line / 2f // outline: keep the stroke inside the same footprint
    fun bar(x: Float) = roundRect(x + inset, 4.5f + inset, 4f - 2 * inset, 15f - 2 * inset, 1.2f)
    fun ImageVector.Builder.draw(path: String) =
        if (filled) addPath(addPathNodes(path), fill = Ink)
        else addPath(addPathNodes(path), stroke = Ink, strokeLineWidth = Line, strokeLineJoin = StrokeJoin.Round)
    val b = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
    b.draw(bar(2.5f))
    b.draw(bar(8.5f))
    // The leaning bar pivots on its bottom-left corner, so its foot stays on the "shelf".
    b.addGroup(rotate = 14f, pivotX = 14.5f, pivotY = 19.5f)
    b.draw(bar(14.5f))
    b.clearGroup()
    return b.build()
}

/** "M x,y A r,r 0 0 1 x2,y2": an arc of a circle from [fromDeg] to [toDeg] (0° = right, clockwise). */
private fun arc(cx: Float, cy: Float, r: Float, fromDeg: Float, toDeg: Float): String {
    fun pt(deg: Float): String {
        val a = Math.toRadians(deg.toDouble())
        return "${cx + r * cos(a).toFloat()},${cy + r * sin(a).toFloat()}"
    }
    val large = if (toDeg - fromDeg > 180f) 1 else 0
    return "M${pt(fromDeg)}A$r,$r,0,$large,1,${pt(toDeg)}"
}

/** A full circle as two half arcs. */
private fun circle(cx: Float, cy: Float, r: Float): String =
    "M${cx - r},${cy}A$r,$r,0,1,1,${cx + r},${cy}A$r,$r,0,1,1,${cx - r},${cy}Z"

// The record sits left of centre; the echo / bars sit on its right. 1.5 = Phosphor's regular line width at 24 dp.
private const val DiscX = 9f
private const val DiscY = 12f
private const val Line = 1.5f

/** Slowed + reverb OFF: record outline, its label, one groove glint, and two echo arcs rippling out to the right. */
private fun slowedOff(): ImageVector =
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes(circle(DiscX, DiscY, 7f)), stroke = Ink, strokeLineWidth = Line)
        .addPath(addPathNodes(circle(DiscX, DiscY, 2.1f)), stroke = Ink, strokeLineWidth = Line)
        .addPath(addPathNodes(arc(DiscX, DiscY, 4.6f, 195f, 250f)), stroke = Ink, strokeLineWidth = Line, strokeLineCap = StrokeCap.Round)
        .addPath(addPathNodes(arc(DiscX, DiscY, 10f, -38f, 38f)), stroke = Ink, strokeLineWidth = Line, strokeLineCap = StrokeCap.Round)
        .addPath(addPathNodes(arc(DiscX, DiscY, 13f, -32f, 32f)), stroke = Ink, strokeLineWidth = Line, strokeLineCap = StrokeCap.Round)
        .build()

/**
 * Slowed + reverb ON: a solid record (with one groove ring and the label hole cut out,
 * a spindle dot in the middle) and three tiny equaliser bars on its right.
 */
private fun slowedOn(): ImageVector =
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(
            // Nested circles with even-odd filling: disc, groove (cut), ring, label hole (cut), spindle.
            pathData = addPathNodes(
                circle(DiscX, DiscY, 7.75f) + circle(DiscX, DiscY, 5.4f) + circle(DiscX, DiscY, 4.7f) +
                    circle(DiscX, DiscY, 2.3f) + circle(DiscX, DiscY, 0.9f),
            ),
            fill = Ink,
            pathFillType = PathFillType.EvenOdd,
        )
        .addPath(
            addPathNodes("M18.9,10.4V13.6M21,8.2V15.8M23,10.9V13.1"),
            stroke = Ink,
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
        )
        .build()
