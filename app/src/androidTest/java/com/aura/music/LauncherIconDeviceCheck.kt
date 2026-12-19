package com.aura.music

import android.content.ComponentName
import android.content.pm.PackageManager
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aura.music.util.LauncherIcons
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 11B on-device check of the launcher-icon repair (not part of the normal test run; start
 * each by name with `am instrument -e class com.aura.music.LauncherIconDeviceCheck#name -e confirm yes`).
 * adb's shell may not change LYRIX's components, but this test runs inside LYRIX's own process, so
 * it can put the icons into a broken state on purpose. The next app start must repair it
 * (logcat tag AuraIcon). Without `-e confirm yes` nothing is changed.
 *
 *  - [breakTwoEnabled]: switches on the default AND the Rose icon.
 *  - [breakNoneEnabled]: switches every icon off (the app vanishes from the launcher).
 *  - [logState]: logs which icons are switched on.
 *  - [setLook]: chooses the palette in `-e palette <id>` (and `-e match true|false` for the icon
 *    switch, `-e reduce true|false` for Reduce animations), so screenshots of every palette don't
 *    depend on tapping through Settings. Waits until it is saved.
 */
@RunWith(AndroidJUnit4::class)
class LauncherIconDeviceCheck {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val confirmed get() = InstrumentationRegistry.getArguments().getString("confirm") == "yes"

    private fun component(alias: String) = ComponentName(context.packageName, "com.aura.music.$alias")

    private fun set(alias: String, on: Boolean) = context.packageManager.setComponentEnabledSetting(
        component(alias),
        if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.DONT_KILL_APP,
    )

    @Test
    fun breakTwoEnabled() {
        if (!confirmed) return
        set(LauncherIcons.DEFAULT_ALIAS, true)
        set("LauncherRose", true)
        logState()
    }

    @Test
    fun breakNoneEnabled() {
        if (!confirmed) return
        LauncherIcons.all.forEach { set(it, false) }
        logState()
    }

    @Test
    fun logState() {
        val on = LauncherIcons.all.filter { alias ->
            when (context.packageManager.getComponentEnabledSetting(component(alias))) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> alias == LauncherIcons.DEFAULT_ALIAS
                else -> false
            }
        }
        Log.i("AuraIcon", "device check: enabled icons = $on")
    }

    @Test
    fun setLook() {
        val args = InstrumentationRegistry.getArguments()
        val settings = context.appGraph.settings
        settings.currentBlocking()
        settings.update { s ->
            var n = s
            args.getString("palette")?.let { n = n.copy(paletteId = it) }
            args.getString("match")?.let { n = n.copy(matchIconToPalette = it == "true", iconSwitchExplained = true) }
            args.getString("reduce")?.let { n = n.copy(reduceAnimations = it == "true") }
            // Phase 12B screenshots: -e style Classic|Glass, -e intensity Subtle|Medium|Strong.
            args.getString("style")?.let { v -> n = n.copy(appStyle = com.aura.music.domain.model.AppStyle.valueOf(v)) }
            args.getString("intensity")?.let { v -> n = n.copy(glassIntensity = com.aura.music.domain.model.GlassIntensity.valueOf(v)) }
            n
        }
        // The settings are saved a moment later (at most a few times a second).
        Thread.sleep(1_500)
        Log.i("AuraIcon", "device check: look = ${settings.current.paletteId}, match = ${settings.current.matchIconToPalette}, reduce = ${settings.current.reduceAnimations}, style = ${settings.current.appStyle} ${settings.current.glassIntensity}")
    }
}
