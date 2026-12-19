package com.aura.music.ui.theme

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aura.music.R
import com.aura.music.util.SinhalaRuns
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Side-by-side renders for tuning how Sinhala sits next to English (Phase 9H).
 * Each block: one size (12/14/18/24/28 sp) in Regular and Bold; in each line the
 * Sinhala parts use a different variant:
 *   A = today (Noto Sans Sinhala at the same weight and size)
 *   B = one weight step heavier, same size
 *   C = one weight step heavier, 4% larger
 * Saved to /sdcard/Download/text-showcase/tuning-<n>.png
 */
@RunWith(AndroidJUnit4::class)
class SinhalaTuningTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val same = FontFamily(
        Font(R.font.noto_sans_sinhala_regular, FontWeight.Normal),
        Font(R.font.noto_sans_sinhala_medium, FontWeight.Medium),
        Font(R.font.noto_sans_sinhala_semibold, FontWeight.SemiBold),
        Font(R.font.noto_sans_sinhala_bold, FontWeight.Bold),
        Font(R.font.noto_sans_sinhala_extrabold, FontWeight.ExtraBold),
    )
    private val heavier = FontFamily(
        Font(R.font.noto_sans_sinhala_medium, FontWeight.Normal),
        Font(R.font.noto_sans_sinhala_semibold, FontWeight.Medium),
        Font(R.font.noto_sans_sinhala_bold, FontWeight.SemiBold),
        Font(R.font.noto_sans_sinhala_extrabold, FontWeight.Bold),
        Font(R.font.noto_sans_sinhala_extrabold, FontWeight.ExtraBold),
    )

    private fun styled(text: String, family: FontFamily, scale: Float): AnnotatedString = buildAnnotatedString {
        append(text)
        SinhalaRuns.find(text).forEach { addStyle(SpanStyle(fontFamily = family, fontSize = scale.em), it.first, it.last + 1) }
    }

    private fun page(n: Int, sizes: List<Int>) {
        rule.setContent {
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxSize().background(Color(0xFF0A0A0A)).padding(12.dp),
            ) {
                for (size in sizes) {
                    for (weight in listOf(FontWeight.Normal, FontWeight.Bold)) {
                        val style = TextStyle(
                            color = Color.White,
                            fontFamily = AuraFontFamily,
                            fontWeight = weight,
                            fontSize = size.sp,
                            lineHeight = (size * 1.45f).sp,
                        )
                        val tag = "${size}${if (weight == FontWeight.Bold) "B" else "R"}"
                        BasicText(styled("$tag A ගම්මානේ Costa · Snapback බැන්ඩනා", same, 1f), style = style, maxLines = 1)
                        BasicText(styled("$tag B ගම්මානේ Costa · Snapback බැන්ඩනා", heavier, 1f), style = style, maxLines = 1)
                        BasicText(styled("$tag C ගම්මානේ Costa · Snapback බැන්ඩනා", heavier, 1.04f), style = style, maxLines = 1)
                        BasicText(styled("$tag B සඳ එළියේ ඔබ · Blinding Lights", heavier, 1f), style = style, maxLines = 1)
                    }
                }
            }
        }
        rule.waitForIdle()
        Thread.sleep(1_500)
        val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
        ui.executeShellCommand("mkdir -p /sdcard/Download/text-showcase").close()
        ui.executeShellCommand("screencap -p /sdcard/Download/text-showcase/tuning-$n.png").close()
        Thread.sleep(800)
    }

    @Test
    fun small() = page(1, listOf(12, 14, 18))

    @Test
    fun large() = page(2, listOf(24, 28))
}
