package com.aura.music.util

/**
 * Which launcher alias (AndroidManifest.xml) shows which home-screen icon, and how to move from
 * one to another safely. Pure logic: [com.aura.music.data.LauncherIconSwitcher] does the switching.
 *
 * Safety rules:
 * - Exactly ONE alias may be enabled, otherwise the app has no icon (or two).
 * - When switching, the new alias is enabled FIRST and only then are the others disabled, so
 *   there is never a moment with no icon at all.
 * - If the state is ever wrong (none or several enabled), it is repaired to the default icon.
 */
object LauncherIcons {
    /** The default LYRIX icon. Named like the activity before Phase 11B so old home-screen icons keep working. */
    const val DEFAULT_ALIAS = "MainActivity"

    /** Palette id → alias name. LYRIX and Material You use the default alias (Material You via Android's themed icons). */
    val aliasByPalette: Map<String, String> = linkedMapOf(
        "emerald" to "LauncherEmerald",
        "crimson" to "LauncherCrimson",
        "cobalt" to "LauncherCobalt",
        "neon_pop" to "LauncherNeonPop",
        "sunset" to "LauncherSunset",
        "ocean" to "LauncherOcean",
        "amber" to "LauncherAmber",
        "rose" to "LauncherRose",
    )

    /** Every launcher alias, default first. */
    val all: List<String> = listOf(DEFAULT_ALIAS) + aliasByPalette.values

    /** The alias that should be enabled for these settings. */
    fun aliasFor(paletteId: String, matchPalette: Boolean): String =
        if (matchPalette) aliasByPalette[paletteId] ?: DEFAULT_ALIAS else DEFAULT_ALIAS

    /** One change: switch [alias] on or off. */
    data class Step(val alias: String, val enable: Boolean)

    /**
     * The steps to go from [enabled] (the aliases switched on now) to only [target]: enable the
     * target first, then disable every other one. Empty when it is already exactly right.
     */
    fun switchPlan(enabled: Set<String>, target: String): List<Step> {
        if (enabled == setOf(target)) return emptyList()
        val steps = mutableListOf<Step>()
        if (target !in enabled) steps += Step(target, enable = true)
        all.filter { it != target && it in enabled }.forEach { steps += Step(it, enable = false) }
        return steps
    }

    /**
     * At every start: if not exactly one alias is enabled, go back to the default icon (enable it
     * first, then disable the rest). Otherwise nothing.
     */
    fun repairPlan(enabled: Set<String>): List<Step> =
        if (enabled.size == 1 && enabled.single() in all) emptyList() else switchPlan(enabled, DEFAULT_ALIAS)
}
