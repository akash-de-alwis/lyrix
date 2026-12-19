package com.aura.music

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.graphics.drawable.toDrawable
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.ui.AuraRoot
import com.aura.music.ui.components.LocalStartupGate
import com.aura.music.ui.components.StartupGate
import com.aura.music.ui.components.SPLASH_FADE_MS
import com.aura.music.ui.components.SPLASH_HANDOFF_DELAY_MS
import com.aura.music.ui.components.SplashHandover
import com.aura.music.ui.components.StartupLogo
import kotlinx.coroutines.flow.MutableStateFlow
import com.aura.music.ui.theme.LocalReduceMotion
import com.aura.music.ui.theme.AuraPalettes
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.splashThemeFor
import com.aura.music.ui.theme.GlassLook
import com.aura.music.ui.theme.rememberSystemGlassBlockers
import com.aura.music.ui.components.StyleCrossfade

// The only activity. Every screen in the app is a Compose screen drawn inside it.
// The launcher never opens it by this name: it opens one of the launcher aliases in the manifest
// (".MainActivity" = the default icon, ".LauncherEmerald" … = palette icons), which all point here.
class AuraActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Splash screen: the original logo, still, on the palette's near-black (Android 12+ remembers
        // which palette; older phones show the default).
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // The saved palette and profile take a few milliseconds to read: keep the splash until
        // then, so the app never flashes the default colours (or Home before the setup) first.
        val settings = appGraph.settings.settings
        val profile = appGraph.profile.state
        splash.setKeepOnScreenCondition { settings.value == null || profile.value == null }

        // The splash leaves as soon as the first screen is ready (nothing holds it longer). Under it,
        // Compose already draws the same logo in the same place in the palette's colours
        // (StartupLogo), so the splash fading away shows the logo changing colour; that logo then
        // stays only while the first screen is still loading.
        val coldStart = savedInstanceState == null
        val handover = MutableStateFlow<SplashHandover?>(null)
        splash.setOnExitAnimationListener { provider ->
            val icon = SplashHandover(provider.iconView.width.takeIf { it > 0 })
            handover.value = icon
            provider.view.animate()
                .alpha(0f)
                .setStartDelay(SPLASH_HANDOFF_DELAY_MS)
                .setDuration(SPLASH_FADE_MS)
                .withEndAction {
                    provider.remove()
                    handover.value = icon.copy(gone = true)
                }
                .start()
        }

        // Draw behind the status and navigation bars, with light icons on our dark theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        // Updates (Phase 10): "What's new" after an update, and the check at most every 12 hours.
        appGraph.updates.onAppOpened()
        if (coldStart) handleUpdateIntent(intent)

        setContent {
            val saved = settings.collectAsStateWithLifecycle().value ?: return@setContent
            val setupDone = profile.collectAsStateWithLifecycle().value?.setupDone ?: return@setContent
            // (A new wallpaper changes the configuration, which refreshes Material You.)
            val configuration = LocalConfiguration.current
            val palette = remember(saved.paletteId, saved.pureBlack, configuration) {
                AuraPalettes.byId(saved.paletteId, this).let { if (saved.pureBlack) it.pureBlack() else it }
            }
            LaunchedEffect(palette) {
                // The system bars are see-through, so they show the page. This is what sits behind
                // the page itself (seen for a moment when the keyboard or the app opens).
                window.setBackgroundDrawable(palette.background.toArgb().toDrawable())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    splashScreen.setSplashScreenTheme(splashThemeFor(palette.id, saved.pureBlack))
                }
            }
            // Classic or Glass, and what this phone allows right now (battery saver, animations off).
            val blockers = rememberSystemGlassBlockers()
            val look = remember(saved.appStyle, saved.glassIntensity, saved.reduceTransparency, saved.pureBlack, blockers) {
                GlassLook.resolve(
                    style = saved.appStyle,
                    intensity = saved.glassIntensity,
                    reduceTransparency = saved.reduceTransparency,
                    pureBlack = saved.pureBlack,
                    sdk = Build.VERSION.SDK_INT,
                    batterySaver = blockers.batterySaver,
                    animationsOff = blockers.animationsOff,
                )
            }
            StyleCrossfade(look, saved.reduceAnimations) { shownLook ->
            AuraTheme(palette, reduceMotion = saved.reduceAnimations, glass = shownLook) {
                // Only at a cold start (not after a rotation): the logo while the first screen loads.
                var startup by remember { mutableStateOf(if (coldStart) StartupGate() else null) }
                CompositionLocalProvider(LocalStartupGate provides startup, LocalReduceMotion provides saved.reduceAnimations) {
                    Box(Modifier.fillMaxSize()) {
                        AuraRoot(setupDone, saved.reduceAnimations)
                        startup?.let { gate ->
                            StartupLogo(gate, handover, saved.reduceAnimations, onGone = { startup = null })
                        }
                    }
                }
            }
            }
        }
    }

    // Tapping the "Update available" notification while LYRIX is already open.
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleUpdateIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // Back from Android's install screen or the "Install unknown apps" setting.
        appGraph.updates.permissionScreenClosed()
        appGraph.updates.returnedToApp()
    }

    private fun handleUpdateIntent(intent: android.content.Intent?) {
        if (intent?.action == com.aura.music.data.update.UpdateNotifications.ACTION_OPEN_UPDATE) {
            com.aura.music.data.update.UpdateNotifications(this).clear()
            appGraph.updates.requestSheet()
            appGraph.updates.checkNow()
        }
    }
}
