package com.aura.music.data

import android.content.Context
import coil3.SingletonImageLoader
import com.aura.music.data.downloads.DownloadFiles
import com.aura.music.data.local.AuraDatabase
import com.aura.music.data.lyrics.LyricsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** How much room the app takes on the phone, in bytes. */
data class StorageUsage(
    /** Song covers and artist pictures saved for faster loading. */
    val imagesBytes: Long,
    /** Saved lyrics. */
    val lyricsBytes: Long,
    /** Other temporary files. */
    val otherCacheBytes: Long,
    /** Likes, playlists, history and settings. Never touched by "Clear cache". */
    val libraryBytes: Long,
    /** Downloaded songs and their covers. Never touched by "Clear cache". */
    val downloadsBytes: Long = 0L,
    /** Free space left on the phone. */
    val freeBytes: Long = 0L,
) {
    val cacheBytes: Long get() = imagesBytes + lyricsBytes + otherCacheBytes
    val totalBytes: Long get() = cacheBytes + libraryBytes + downloadsBytes
}

/**
 * Measures the app's storage and empties its cache. "Cache" only means things
 * that are fetched again by themselves when needed (pictures, lyrics, temporary
 * files); the owner's likes, playlists and history are never deleted here.
 */
class StorageRepository(
    context: Context,
    private val lyrics: LyricsRepository,
    private val downloads: DownloadFiles,
) {
    private val appContext = context.applicationContext

    suspend fun usage(): StorageUsage = withContext(Dispatchers.IO) {
        val imageCache = SingletonImageLoader.get(appContext).diskCache
        val imagesBytes = imageCache?.size ?: 0L
        val imageDir = imageCache?.directory?.toFile()?.canonicalFile
        val cacheDirBytes = sizeOf(appContext.cacheDir, skip = imageDir) + sizeOf(appContext.codeCacheDir)
        val dbFile = appContext.getDatabasePath(AuraDatabase.NAME)
        val dbBytes = listOf("", "-wal", "-shm", "-journal").sumOf { File(dbFile.path + it).length() }
        val settingsBytes = sizeOf(File(appContext.filesDir, "datastore"))
        // (Downloads live in files/downloads and are counted on their own.)
        StorageUsage(
            imagesBytes = imagesBytes,
            lyricsBytes = runCatching { lyrics.approximateBytes() }.getOrDefault(0L),
            otherCacheBytes = cacheDirBytes,
            libraryBytes = dbBytes + settingsBytes,
            downloadsBytes = downloads.totalBytes(),
            freeBytes = downloads.usableSpace(),
        )
    }

    /** Empties the cache. Returns roughly how many bytes were freed. */
    suspend fun clearCache(): Long = withContext(Dispatchers.IO) {
        val before = usage()
        val loader = SingletonImageLoader.get(appContext)
        loader.memoryCache?.clear()
        loader.diskCache?.clear()
        val imageDir = loader.diskCache?.directory?.toFile()?.canonicalFile
        // Everything else in the cache folder (but not the picture cache's own folder,
        // which Coil manages itself and has just emptied).
        appContext.cacheDir.listFiles()?.forEach { file ->
            if (file.canonicalFile != imageDir) file.deleteRecursively()
        }
        lyrics.clear()
        (before.cacheBytes - usage().cacheBytes).coerceAtLeast(0L)
    }

    private fun sizeOf(file: File, skip: File? = null): Long {
        if (!file.exists()) return 0L
        if (skip != null && file.canonicalFile == skip) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { sizeOf(it, skip) } ?: 0L
    }
}
