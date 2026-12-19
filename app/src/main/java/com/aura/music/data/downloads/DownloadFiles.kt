package com.aura.music.data.downloads

import android.content.Context
import java.io.File

/**
 * Where downloads live: the app's private storage (no other app can read them, and
 * they are removed with the app). Not the cache folder, so Android never deletes
 * them to free space and "Clear cache" leaves them alone.
 *
 *   files/downloads/audio/<id>.webm|m4a   finished songs
 *   files/downloads/audio/<id>.part       half-finished ones
 *   files/downloads/art/<id>.jpg          their covers
 */
class DownloadFiles(context: Context) {
    private val root = File(context.applicationContext.filesDir, "downloads")
    private val audioDir = File(root, "audio")
    private val artDir = File(root, "art")

    fun part(songId: String): File = File(audioDir, "${safe(songId)}.part")
    fun audio(fileName: String): File = File(audioDir, fileName)
    fun audioName(songId: String, extension: String): String = "${safe(songId)}.$extension"
    fun art(songId: String): File = File(artDir, "${safe(songId)}.jpg")

    /** Free space on the phone's internal storage, in bytes. */
    fun usableSpace(): Long = root.apply { mkdirs() }.usableSpace

    /** Bytes used by everything downloaded (finished, half-finished and covers). */
    fun totalBytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** Deletes all files of one song. */
    fun deleteSong(songId: String, fileName: String?) {
        part(songId).delete()
        fileName?.let { audio(it).delete() }
        art(songId).delete()
    }

    fun deleteAll() {
        root.deleteRecursively()
    }

    /** Video ids only use letters, digits, "-" and "_"; anything else is replaced to be safe. */
    private fun safe(id: String) = id.replace(Regex("[^A-Za-z0-9_-]"), "_")
}
