package com.aura.music

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import android.content.Context
import android.telephony.TelephonyManager
import com.aura.music.data.browse.BrowseRepository
import com.aura.music.data.CachedHomeRepository
import com.aura.music.data.LastQueueRepository
import com.aura.music.data.artist.ArtistAboutRepository
import com.aura.music.data.artist.WikipediaClient
import com.aura.music.data.backup.BackupRepository
import com.aura.music.data.importer.ImportRepository
import com.aura.music.data.loudness.LoudnessRepository
import com.aura.music.data.loudness.LoudnessScanScheduler
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import com.aura.music.data.profile.ArtistPicksRepository
import com.aura.music.data.profile.ProfilePhotos
import com.aura.music.data.profile.ProfileRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.aura.music.data.importer.ImportScheduler
import com.aura.music.data.recommend.RadioRepository
import com.aura.music.data.recommend.SmartMixRepository
import com.aura.music.data.LibraryEnricher
import com.aura.music.data.RoomLibraryRepository
import com.aura.music.data.SettingsRepository
import com.aura.music.data.SoundEffectsRepository
import com.aura.music.data.StorageRepository
import com.aura.music.data.lyrics.LrcLibClient
import com.aura.music.data.lyrics.LyricsRepository
import com.aura.music.data.YouTubeMusicRepository
import com.aura.music.data.local.AuraDatabase
import com.aura.music.data.local.DownloadDao
import com.aura.music.data.downloads.DownloadFiles
import com.aura.music.data.downloads.DownloadNotifications
import com.aura.music.data.downloads.DownloadRepository
import com.aura.music.data.downloads.DownloadScheduler
import com.aura.music.data.youtube.OkHttpDownloader
import com.aura.music.data.youtube.StreamResolver
import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.domain.HomeRepository
import com.aura.music.domain.LibraryRepository
import com.aura.music.domain.MusicRepository
import com.aura.music.player.PlayerConnection
import com.aura.music.player.QueueContinuation
import com.aura.music.player.SleepTimer
import com.aura.music.player.effects.EqualizerCatalog
import com.aura.music.player.YouTubeStreamInterceptor
import com.aura.music.ui.player.ArtworkColorLoader
import com.aura.music.util.NetworkMonitor
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * The app's shared building blocks, created once and handed to whoever needs
 * them (screens, the playback service). Each is only built the first time it is used.
 */
class AppGraph(context: Context) {
    private val appContext = context.applicationContext

    val network = NetworkMonitor(appContext)

    /** One shared network client, so connections to YouTube are reused. */
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    val youtube: YouTubeClient by lazy { YouTubeClient(OkHttpDownloader(http), countryCode(appContext)) }

    /** Settings-screen choices (crossfade, quality, Wi-Fi only, equalizer…), shared with the player. */
    val settings: SettingsRepository by lazy { SettingsRepository(appContext) }

    /** Picks each song's stream by the quality setting (Low on mobile data if "save data" is on). */
    val streamResolver: StreamResolver by lazy {
        StreamResolver(youtube, quality = { settings.currentBlocking().qualityFor(onMobileData = network.isOnMobileData()) })
    }

    /** Network client used only for downloading audio; it speaks YouTube's media-server dialect. */
    val streamHttp: OkHttpClient by lazy {
        http.newBuilder().addInterceptor(YouTubeStreamInterceptor()).build()
    }

    /** Search, suggestions, artist and album pages (YouTube). */
    val music: MusicRepository by lazy { YouTubeMusicRepository(youtube, network) }

    /** Search's Browse all categories: tile covers and category pages. */
    val browse: BrowseRepository by lazy { BrowseRepository(music, database.browseArtwork(), network) }

    val player: PlayerConnection by lazy { PlayerConnection(appContext, streamResolver) }

    /** The on-phone database: likes, playlists, history, recent searches, Home cache. */
    val database: AuraDatabase by lazy { AuraDatabase.build(appContext) }

    val library: LibraryRepository by lazy { RoomLibraryRepository(database) }

    /** Home's YouTube rows, saved for a few hours so Home opens instantly. */
    val home: HomeRepository by lazy { CachedHomeRepository(youtube, database.feed(), network) }

    /** Looks up artist pictures and albums for the Library in the background. */
    val enricher: LibraryEnricher by lazy { LibraryEnricher(youtube, database, network) }

    /** Slowed + reverb settings, shared by the screens and the background player, saved on the phone. */
    val soundEffects: SoundEffectsRepository by lazy { SoundEffectsRepository(appContext) }

    /** The queue saved when the app was swiped away, shown paused when it opens again. */
    val lastQueue: LastQueueRepository by lazy { LastQueueRepository(appContext) }

    /** Synced lyrics from LRCLIB, saved on the phone. */
    val lyrics: LyricsRepository by lazy { LyricsRepository(LrcLibClient(http), database.lyrics(), network) }

    /** Storage used, and "Clear cache". */
    val storage: StorageRepository by lazy { StorageRepository(appContext, lyrics, downloadFiles) }

    // Offline downloads (Phase 7).
    val downloadDao: DownloadDao by lazy { database.downloads() }
    val downloadFiles: DownloadFiles by lazy { DownloadFiles(appContext) }
    val downloadNotifications: DownloadNotifications by lazy { DownloadNotifications(appContext) }

    /** Downloaded songs: the list, progress, and pause/resume/cancel. */
    val downloads: DownloadRepository by lazy {
        DownloadRepository(downloadDao, downloadFiles, settings, DownloadScheduler(appContext))
    }

    /** The sleep timer (shown by the screens, carried out by the player). */
    val sleepTimer: SleepTimer by lazy { SleepTimer() }

    /** What the phone's equalizer offers (bands, presets), for the equalizer screen. */
    val equalizerCatalog: EqualizerCatalog by lazy { EqualizerCatalog(appContext) }

    /** "About the artist" in the full player (YouTube profile + Wikipedia summary). */
    val artistAbout: ArtistAboutRepository by lazy { ArtistAboutRepository(youtube, WikipediaClient(http)) }

    /** Songs like a song (YouTube Music's radio): autoplay, "Start radio" and the Home mixes. */
    val radio: RadioRepository by lazy { RadioRepository(youtube, network) }

    /** Where more songs come from when the queue ends and "Keep playing" is on: the last song's radio. */
    val queueContinuation: QueueContinuation get() = radio.autoplay

    /** Home's Daily Mixes and "Because you listened to…" rows, built on the phone once a day. */
    val smartMixes: SmartMixRepository by lazy { SmartMixRepository(database, radio, network, youtube, browse, profile) }

    /** The owner's nickname, photo and interests (only on this phone). */
    val profile: ProfileRepository by lazy { ProfileRepository(appContext, ProfilePhotos(appContext)) }

    /** The artists suggested in the setup and in Edit profile. */
    val artistPicks: ArtistPicksRepository by lazy { ArtistPicksRepository(appContext, youtube, network) }

    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** New interests: remake the Home mixes from them, even if the screen that asked is closed meanwhile. */
    fun rebuildMixes(): Job {
        mixJob?.cancel() // still busy with the previous choices
        return background.launch { smartMixes.rebuild() }.also { mixJob = it }
    }

    private var mixJob: Job? = null

    /** Each song's measured loudness and the volume normaliser's shared state (Phase 11A). */
    val loudness: LoudnessRepository by lazy { LoudnessRepository(database.loudness()) }

    /** Reel creator: songs made ready for a reel (download or a temporary copy), and the export itself. */
    val reelMusic: com.aura.music.data.reel.ReelMusicRepository by lazy {
        com.aura.music.data.reel.ReelMusicRepository(appContext, downloads, youtube, streamHttp, loudness) { network.online.value }
    }
    val reelExporter: com.aura.music.data.reel.ReelExporter by lazy { com.aura.music.data.reel.ReelExporter(appContext) }

    private val loudnessScan by lazy { LoudnessScanScheduler(appContext) }

    /**
     * Downloaded songs get their loudness measured from the file in the background,
     * whenever a download finishes (and once at start for older downloads).
     */
    fun watchDownloadsForLoudness() {
        background.launch {
            downloads.all.filterNotNull()
                .map { list -> list.count { it.isDone } }
                .distinctUntilChanged()
                .collect { done -> if (done > 0) loudnessScan.schedule() }
        }
    }

    /** Importing Spotify playlists from Exportify CSV files. */
    val imports: ImportRepository by lazy { ImportRepository(database, ImportScheduler(appContext)) }

    /** Backing up likes, playlists, the profile and settings to one file, and restoring them. */
    val backup: BackupRepository by lazy {
        val version = runCatching { appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName }.getOrNull().orEmpty()
        BackupRepository(database, settings, soundEffects, profile, version, loudness)
    }

    /** New versions of LYRIX: check, download, verify, install (Phase 10). */
    val updates: com.aura.music.data.update.UpdateRepository by lazy {
        com.aura.music.data.update.UpdateRepository(appContext, http, settings, network)
    }

    /** Reads background colours out of cover art for the player (and remembers them). */
    val artworkColors: ArtworkColorLoader by lazy { ArtworkColorLoader(appContext) }

    private fun countryCode(context: Context): String {
        // The SIM / mobile network country is the best guess of where the owner is;
        // fall back to the phone's language setting.
        val tm = context.getSystemService(TelephonyManager::class.java)
        val fromPhone = listOfNotNull(tm?.networkCountryIso, tm?.simCountryIso).firstOrNull { it.length == 2 }
        val fromLocale = Locale.getDefault().country.takeIf { it.length == 2 }
        return (fromPhone ?: fromLocale ?: "LK").uppercase(Locale.ROOT)
    }
}

class AuraApplication : Application(), SingletonImageLoader.Factory {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.watchDownloadsForLoudness()
        // Home-screen icon: checked on every start, switched only while the app is in the background.
        com.aura.music.data.LauncherIconSwitcher(this, graph.settings).start()
    }

    /**
     * The picture loader used by every screen. One addition to the standard one:
     * covers of downloaded songs are read from the phone, so they show offline.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(DownloadedArtworkInterceptor { url -> graph.downloads.localArtworkFor(url) }) }
            .build()
}

/** Swaps a cover's web link for its saved copy when the song is downloaded. */
private class DownloadedArtworkInterceptor(private val localFor: (String) -> java.io.File?) : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val url = chain.request.data as? String
        val local = url?.takeIf { it.startsWith("http") }?.let(localFor)
            ?: return chain.proceed()
        return chain.withRequest(chain.request.newBuilder().data(local).build()).proceed()
    }
}

/** Shortcut to the shared [AppGraph] from anywhere that has a Context. */
val Context.appGraph: AppGraph get() = (applicationContext as AuraApplication).graph
