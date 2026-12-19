package com.aura.music.ui.theme

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import androidx.annotation.FontRes
import androidx.annotation.RequiresApi
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import com.aura.music.R
import android.graphics.fonts.Font as PlatformFont
import android.graphics.fonts.FontFamily as PlatformFontFamily
import android.graphics.fonts.FontStyle as PlatformFontStyle

// ─────────────────────────────────────────────────────────────────────────────
// Fonts and text styles.
//
// English uses "Plus Jakarta Sans". Sinhala uses "Noto Sans Sinhala". Both are
// bundled inside the app (res/font), so text looks the same on every phone.
//
// Tricky part: one line of text can mix English and Sinhala ("සිංහල Mix").
// Compose can only pick ONE font per text style, so we build an Android
// "typeface with a fallback": it tries the English font first, and for any
// letter it doesn't have (all Sinhala letters) it uses the bundled Sinhala font.
// That fallback builder exists on Android 10+. On Android 8–9 the English font
// is used and Sinhala comes from the phone's own built-in Sinhala font.
// ─────────────────────────────────────────────────────────────────────────────

/** One weight (e.g. Bold) of our English + Sinhala font pair. */
private class DualScriptFont(
    @param:FontRes val latinRes: Int,
    @param:FontRes val sinhalaRes: Int,
    override val weight: FontWeight,
) : AndroidFont(FontLoadingStrategy.Blocking, DualScriptLoader, FontVariation.Settings()) {
    override val style: FontStyle = FontStyle.Normal
}

private object DualScriptLoader : AndroidFont.TypefaceLoader {
    private val cache = HashMap<Int, Typeface>()

    override fun loadBlocking(context: Context, font: AndroidFont): Typeface? {
        val f = font as DualScriptFont
        synchronized(cache) { cache[f.weight.weight]?.let { return it } }
        val typeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { buildWithSinhalaFallback(context, f) }.getOrNull()
        } else {
            null
        } ?: ResourcesCompat.getFont(context, f.latinRes)
        if (typeface != null) synchronized(cache) { cache[f.weight.weight] = typeface }
        return typeface
    }

    override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface? =
        loadBlocking(context, font)
}

@RequiresApi(Build.VERSION_CODES.Q)
private fun buildWithSinhalaFallback(context: Context, font: DualScriptFont): Typeface {
    val res = context.resources
    val w = font.weight.weight
    val latin = PlatformFontFamily.Builder(PlatformFont.Builder(res, font.latinRes).setWeight(w).build()).build()
    val sinhala = PlatformFontFamily.Builder(PlatformFont.Builder(res, font.sinhalaRes).setWeight(w).build()).build()
    return Typeface.CustomFallbackBuilder(latin)
        .addCustomFallback(sinhala)
        .setSystemFallback("sans-serif") // emoji and any other script
        .setStyle(PlatformFontStyle(w, PlatformFontStyle.FONT_SLANT_UPRIGHT))
        .build()
}

// Balancing the two scripts (Phase 9H, tuned from side-by-side renders at 12–28 sp):
// at the same weight, Noto Sans Sinhala's thin, round strokes look a step LIGHTER than
// Plus Jakarta Sans, so every weight uses the next heavier Sinhala file (Regular text gets
// Sinhala Medium, Bold gets ExtraBold…). Size is left at 1.0: Sinhala letters are already
// taller than English lowercase (612 vs 536 font units), and a 4% boost made them look
// bigger than the English. Both fonts sit on the same baseline, so mixed lines line up.
val AuraFontFamily = FontFamily(
    DualScriptFont(R.font.plus_jakarta_sans_regular, R.font.noto_sans_sinhala_medium, FontWeight.Normal),
    DualScriptFont(R.font.plus_jakarta_sans_medium, R.font.noto_sans_sinhala_semibold, FontWeight.Medium),
    DualScriptFont(R.font.plus_jakarta_sans_semibold, R.font.noto_sans_sinhala_bold, FontWeight.SemiBold),
    DualScriptFont(R.font.plus_jakarta_sans_bold, R.font.noto_sans_sinhala_extrabold, FontWeight.Bold),
    DualScriptFont(R.font.plus_jakarta_sans_extrabold, R.font.noto_sans_sinhala_extrabold, FontWeight.ExtraBold),
)

// Sinhala vowel signs sit well above and below the line (Noto Sans Sinhala reaches 1.07×
// the size above the baseline and 0.33× below it), so every style gets a line height of
// at least 1.4× the text size.
// "Trim.None" keeps that space at the top and bottom so nothing gets clipped.
private fun style(size: Int, lineHeight: Int, weight: FontWeight, letterSpacing: Double = 0.0) = TextStyle(
    fontFamily = AuraFontFamily,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = letterSpacing.sp,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

val AuraTypography = Typography(
    displayLarge = style(48, 68, FontWeight.ExtraBold, -1.0),
    displayMedium = style(40, 56, FontWeight.ExtraBold, -0.8),
    displaySmall = style(34, 48, FontWeight.ExtraBold, -0.6),
    headlineLarge = style(30, 42, FontWeight.Bold, -0.5),
    headlineMedium = style(26, 37, FontWeight.Bold, -0.4),
    headlineSmall = style(22, 31, FontWeight.Bold, -0.2),
    titleLarge = style(20, 28, FontWeight.Bold, -0.2),
    titleMedium = style(16, 23, FontWeight.SemiBold),
    titleSmall = style(14, 20, FontWeight.SemiBold),
    bodyLarge = style(16, 24, FontWeight.Normal),
    bodyMedium = style(14, 20, FontWeight.Normal),
    bodySmall = style(12, 18, FontWeight.Normal),
    labelLarge = style(14, 20, FontWeight.SemiBold),
    labelMedium = style(12, 17, FontWeight.SemiBold),
    labelSmall = style(11, 16, FontWeight.Medium, 0.2),
)
