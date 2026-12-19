package com.aura.music.data

import com.aura.music.data.local.FeedDao
import com.aura.music.data.local.FeedSongEntity
import com.aura.music.data.local.toSong
import com.aura.music.data.youtube.YouTubeClient
import com.aura.music.data.youtube.classifyError
import com.aura.music.domain.HomeRepository
import com.aura.music.domain.HomeSection
import com.aura.music.domain.SectionState
import com.aura.music.domain.model.Song
import com.aura.music.util.NetworkMonitor
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

/**
 * Home's YouTube sections, saved in the database. Home shows the saved copy
 * at once (even offline) and only fetches again when it is more than
 * [MAX_AGE_MS] old, or when the owner pulls down to refresh.
 */
class CachedHomeRepository(
    private val youtube: YouTubeClient,
    private val dao: FeedDao,
    private val network: NetworkMonitor,
    private val now: () -> Long = System::currentTimeMillis,
    private val today: () -> LocalDate = LocalDate::now,
) : HomeRepository {

    /** Per section: is it loading right now, and did the last try fail. */
    private val status = MutableStateFlow(HomeSection.entries.associateWith { SectionState() })
    private val refreshing = Mutex()

    override fun sections(): Flow<Map<HomeSection, SectionState>> = combine(dao.observeAll(), status) { rows, live ->
        val bySection = rows.groupBy { it.section }
        HomeSection.entries.associateWith { section ->
            val saved = bySection[section.name].orEmpty()
            live.getValue(section).copy(songs = saved.map { it.toSong() }, fetchedAt = saved.maxOfOrNull { it.fetchedAt } ?: 0)
        }
    }

    override suspend fun refresh(force: Boolean) {
        // A second refresh while one is running just waits for the first.
        refreshing.withLock {
            coroutineScope {
                HomeSection.entries.map { section ->
                    async {
                        val age = now() - (dao.fetchedAt(section.name) ?: 0)
                        if (force || age > MAX_AGE_MS) load(section)
                    }
                }.forEach { it.await() }
            }
        }
    }

    private suspend fun load(section: HomeSection) {
        setStatus(section) { it.copy(isLoading = true) }
        try {
            val songs = fetch(section)
            if (songs.isNotEmpty()) {
                val time = now()
                dao.replace(
                    section.name,
                    songs.mapIndexed { i, s -> FeedSongEntity(section.name, i, s.id, s.title, s.artist, s.durationMs, s.artworkUrl, time) },
                )
            }
            setStatus(section) { SectionState() }
        } catch (e: CancellationException) {
            setStatus(section) { SectionState() }
            throw e
        } catch (e: Exception) {
            android.util.Log.w("AuraHome", "Home row ${section.name} failed", e)
            val kind = classifyError(e, network.isOnline())
            setStatus(section) { SectionState(error = kind) }
        }
    }

    private suspend fun fetch(section: HomeSection): List<Song> {
        val date = today()
        val year = date.year
        val month = date.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        return when (section) {
            HomeSection.Trending -> youtube.trending()
            // "new sinhala songs" plus this year, as YouTube Music songs and as dated videos.
            HomeSection.NewSinhala -> youtube.newSongs(
                musicQueries = listOf("new sinhala songs $year"),
                videoQueries = listOf("new sinhala songs $year", "sinhala new song $month $year official music video"),
                maxAgeDays = 120,
                englishOnly = false,
                requireOfficial = false,
            )
            HomeSection.NewReleases -> youtube.newSongs(
                musicQueries = emptyList(),
                videoQueries = listOf(
                    "new english songs official music video $year",
                    "new pop songs $month $year official video",
                    "new english song $month $year official video",
                ),
                maxAgeDays = 75,
                englishOnly = true,
                requireOfficial = true,
                // Searched as if from the US so the results are English-language releases.
                country = "US",
            )
        }
    }

    private fun setStatus(section: HomeSection, change: (SectionState) -> SectionState) =
        status.update { it + (section to change(it.getValue(section))) }

    companion object {
        /** Saved Home sections are reused for up to 3 hours. */
        const val MAX_AGE_MS = 3 * 60 * 60 * 1000L
    }
}
