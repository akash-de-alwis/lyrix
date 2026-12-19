package com.aura.music.data

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import com.aura.music.AuraActivity
import com.aura.music.util.LauncherIcons

/**
 * "Match app icon to palette": swaps which launcher alias is enabled (see [LauncherIcons]).
 *
 * - Never while the app is open: only once it has been in the background for [BACKGROUND_DELAY_MS]
 *   (coming back cancels it), and then for whatever palette is chosen at that moment, so changing
 *   palette several times leads to one switch, to the last choice.
 * - At most one switch every [MIN_GAP_MS] (remembered across restarts); a switch that is too soon
 *   waits for the rest of the gap (if the app is still in the background then).
 * - On every app start the state is checked and repaired: if no alias or several are enabled,
 *   the default LYRIX icon is enabled first and then the others disabled.
 *
 * All PackageManager work runs on its own small thread, so it never slows the app's start.
 * Logcat tag "AuraIcon".
 */
class LauncherIconSwitcher(private val app: Application, private val settings: SettingsRepository) {
    private val packageManager = app.packageManager
    private val thread = HandlerThread("launcher-icon").apply { start() }
    private val worker = Handler(thread.looper)
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // Touched only on the main thread (activity callbacks).
    private var startedActivities = 0

    @Volatile private var inBackground = false

    private val switchIfStillAway = Runnable { switchIfAway() }

    fun start() {
        worker.post { repair() }
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivities++
                inBackground = false
                worker.removeCallbacks(switchIfStillAway)
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivities = (startedActivities - 1).coerceAtLeast(0)
                // A rotation stops and restarts the activity: that is not leaving the app.
                if (startedActivities == 0 && !activity.isChangingConfigurations) {
                    inBackground = true
                    worker.removeCallbacks(switchIfStillAway)
                    worker.postDelayed(switchIfStillAway, BACKGROUND_DELAY_MS)
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private fun component(alias: String) =
        ComponentName(app.packageName, "${AuraActivity::class.java.`package`!!.name}.$alias")

    /** The aliases that are switched on right now ("default" = as written in the manifest). */
    private fun enabledNow(): Set<String> = LauncherIcons.all.filterTo(mutableSetOf()) { alias ->
        when (packageManager.getComponentEnabledSetting(component(alias))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> alias == LauncherIcons.DEFAULT_ALIAS
            else -> false
        }
    }

    private fun run(steps: List<LauncherIcons.Step>) {
        // In order: the new icon is switched on before any old one is switched off.
        for (step in steps) {
            packageManager.setComponentEnabledSetting(
                component(step.alias),
                if (step.enable) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
    }

    private fun repair() {
        runCatching {
            val enabled = enabledNow()
            val steps = LauncherIcons.repairPlan(enabled)
            if (steps.isNotEmpty()) {
                Log.w(TAG, "repairing launcher icons: enabled were $enabled")
                run(steps)
            }
        }.onFailure { Log.e(TAG, "launcher icon check failed", it) }
    }

    private fun switchIfAway() {
        if (!inBackground) return
        runCatching {
            // Read on this thread: waits briefly if the settings aren't loaded yet (never guesses).
            val now = settings.currentBlocking()
            val target = LauncherIcons.aliasFor(now.paletteId, now.matchIconToPalette)
            val enabled = enabledNow()
            val steps = LauncherIcons.switchPlan(enabled, target)
            if (steps.isEmpty()) return
            val since = System.currentTimeMillis() - prefs.getLong(LAST_SWITCH, 0L)
            if (since in 0 until MIN_GAP_MS) {
                Log.i(TAG, "launcher icon: last switch ${since} ms ago, waiting ${MIN_GAP_MS - since} ms before -> $target")
                worker.postDelayed(switchIfStillAway, MIN_GAP_MS - since)
                return
            }
            val started = SystemClock.uptimeMillis()
            lastSwitchUptime = SystemClock.uptimeMillis()
            run(steps)
            prefs.edit().putLong(LAST_SWITCH, System.currentTimeMillis()).apply()
            Log.i(TAG, "launcher icon $enabled -> $target in ${SystemClock.uptimeMillis() - started} ms")
        }.onFailure { Log.e(TAG, "launcher icon switch failed", it) }
    }

    companion object {
        /** When this process last switched the icon (uptime ms), 0 = never. */
        @Volatile private var lastSwitchUptime = 0L

        /**
         * True when Android removed the app's task because its launcher icon was just switched
         * (switching off the alias a task was opened with removes that task from Recents). This is
         * NOT the owner swiping the app away, so the music must keep playing.
         */
        fun taskRemovedBySwitch(context: Context, rootIntent: android.content.Intent?): Boolean {
            if (lastSwitchUptime != 0L && SystemClock.uptimeMillis() - lastSwitchUptime < MIN_GAP_MS) return true
            val component = rootIntent?.component ?: return false
            val alias = component.className.substringAfterLast('.')
            if (alias !in LauncherIcons.all) return false
            return context.packageManager.getComponentEnabledSetting(component) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }

        private const val TAG = "AuraIcon"
        private const val PREFS = "launcher_icon"
        private const val LAST_SWITCH = "last_switch_ms"

        /** How long the app must have been away before the icon changes (a quick look elsewhere doesn't count). */
        private const val BACKGROUND_DELAY_MS = 2_000L

        /** Never more than one switch in this time. */
        private const val MIN_GAP_MS = 10_000L
    }
}
