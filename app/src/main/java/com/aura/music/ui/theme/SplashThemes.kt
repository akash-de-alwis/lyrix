package com.aura.music.ui.theme

import android.os.Build
import androidx.annotation.RequiresApi
import com.aura.music.R

/** The splash screen theme Android should use at the next start, for this palette. */
@RequiresApi(Build.VERSION_CODES.S)
fun splashThemeFor(paletteId: String, pureBlack: Boolean): Int = when (paletteId) {
    "emerald" -> if (pureBlack) R.style.Theme_Aura_Starting_Emerald_Black else R.style.Theme_Aura_Starting_Emerald
    "crimson" -> if (pureBlack) R.style.Theme_Aura_Starting_Crimson_Black else R.style.Theme_Aura_Starting_Crimson
    "cobalt" -> if (pureBlack) R.style.Theme_Aura_Starting_Cobalt_Black else R.style.Theme_Aura_Starting_Cobalt
    "neon_pop" -> if (pureBlack) R.style.Theme_Aura_Starting_NeonPop_Black else R.style.Theme_Aura_Starting_NeonPop
    "sunset" -> if (pureBlack) R.style.Theme_Aura_Starting_Sunset_Black else R.style.Theme_Aura_Starting_Sunset
    "ocean" -> if (pureBlack) R.style.Theme_Aura_Starting_Ocean_Black else R.style.Theme_Aura_Starting_Ocean
    "amber" -> if (pureBlack) R.style.Theme_Aura_Starting_Amber_Black else R.style.Theme_Aura_Starting_Amber
    "rose" -> if (pureBlack) R.style.Theme_Aura_Starting_Rose_Black else R.style.Theme_Aura_Starting_Rose
    AuraPalettes.MATERIAL_YOU -> if (pureBlack) R.style.Theme_Aura_Starting_MaterialYou_Black else R.style.Theme_Aura_Starting_MaterialYou
    else -> if (pureBlack) R.style.Theme_Aura_Starting_Black else R.style.Theme_Aura_Starting
}
