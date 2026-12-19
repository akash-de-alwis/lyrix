package com.aura.music.ui.importer

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.data.importer.AddedFile
import com.aura.music.data.importer.ImportRepository
import com.aura.music.data.importer.NotAPlaylistFileException
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.ImportItem
import com.aura.music.domain.model.ImportJob
import com.aura.music.ui.UiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The Import screen: picking CSV files, and the list of imports with their progress. */
class ImportViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application
    private val repository = application.appGraph.imports

    val jobs: StateFlow<UiState<List<ImportJob>>> = repository.jobs()
        .map<List<ImportJob>, UiState<List<ImportJob>>> { UiState.Success(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    /** Why lookups are paused right now (no internet / YouTube asked us to slow down). */
    val waiting: StateFlow<ErrorKind?> = repository.waiting

    private val _reading = MutableStateFlow(false)
    val reading: StateFlow<Boolean> = _reading.asStateFlow()

    /** Short messages ("x isn't an Exportify file", "Finding the songs of 2 playlists…"). */
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    fun addFiles(uris: List<Uri>) {
        if (uris.isEmpty() || _reading.value) return
        viewModelScope.launch {
            _reading.value = true
            try {
                val files = withContext(Dispatchers.IO) { uris.mapNotNull { readFile(it) } }
                if (files.size < uris.size) _messages.tryEmit(app.getString(R.string.import_read_failed))
                val results = repository.addFiles(files)
                results.filterIsInstance<AddedFile.Rejected>().forEach { r ->
                    val msg = when (r.reason) {
                        NotAPlaylistFileException.Reason.NotCsv -> R.string.import_rejected_not_csv
                        NotAPlaylistFileException.Reason.NoSongs -> R.string.import_rejected_empty
                        NotAPlaylistFileException.Reason.TooBig -> R.string.import_rejected_big
                    }
                    _messages.tryEmit(app.getString(msg, r.fileName))
                }
                val added = results.count { it is AddedFile.Added }
                if (added > 0) _messages.tryEmit(app.resources.getQuantityString(R.plurals.import_added, added, added))
            } finally {
                _reading.value = false
            }
        }
    }

    fun delete(jobId: Long) {
        viewModelScope.launch { repository.delete(jobId) }
    }

    /** The file's name and text, or null if it can't be read (or is far too big for a playlist). */
    private fun readFile(uri: Uri): Pair<String, String>? = try {
        val resolver = app.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment ?: "playlist.csv"
        val bytes = resolver.openInputStream(uri)?.use { input ->
            // Read at most a little more than the limit, so a huge wrong file can't fill the memory.
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (out.size() <= MAX_FILE_BYTES) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
        if (bytes == null || bytes.size > MAX_FILE_BYTES) null else name to bytes.toString(Charsets.UTF_8)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private companion object {
        /** 10,000 songs with every Exportify column is about 10 MB. */
        const val MAX_FILE_BYTES = 20 * 1024 * 1024
    }
}

/** The review screen for one imported playlist. */
class ImportReviewViewModel(private val repository: ImportRepository, private val jobId: Long) : ViewModel() {
    /** Success(null) = the import was removed. */
    val job: StateFlow<UiState<ImportJob?>> = repository.job(jobId)
        .map<ImportJob?, UiState<ImportJob?>> { UiState.Success(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    val items: StateFlow<List<ImportItem>?> = repository.items(jobId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _saved = MutableSharedFlow<Pair<Long, String>>(extraBufferCapacity = 1)

    /** Fires (playlist id, name) once the playlist has been saved. */
    val saved: SharedFlow<Pair<Long, String>> = _saved.asSharedFlow()

    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()

    fun choose(position: Int, candidateId: String?) {
        viewModelScope.launch { repository.choose(jobId, position, candidateId) }
    }

    fun useBestGuesses() {
        viewModelScope.launch { repository.useBestGuesses(jobId) }
    }

    fun retryFailed() {
        viewModelScope.launch { repository.retryFailed(jobId) }
    }

    fun save(name: String) {
        if (_saving.value) return
        viewModelScope.launch {
            _saving.value = true
            try {
                val id = repository.save(jobId, name)
                _saved.tryEmit(id to name.trim())
            } finally {
                _saving.value = false
            }
        }
    }
}
