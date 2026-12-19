package com.aura.music.ui.settings

import android.app.Application
import android.net.Uri
import com.aura.music.ui.components.AuraDialog
import com.aura.music.ui.components.LocalNotices
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aura.music.R
import com.aura.music.appGraph
import com.aura.music.data.backup.AuraBackup
import com.aura.music.data.backup.BackupRepository
import com.aura.music.data.backup.NotABackupException
import com.aura.music.ui.theme.AuraIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** Backing up to a file the owner picks, and restoring from one. */
class BackupViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application
    private val repository = application.appGraph.backup

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** A backup that was read and is waiting for "Restore" to be confirmed. */
    private val _pending = MutableStateFlow<AuraBackup?>(null)
    val pending: StateFlow<AuraBackup?> = _pending.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /** Writes the backup into the file the owner just created (Downloads, Drive…). */
    fun saveTo(uri: Uri) = work {
        try {
            val text = repository.encode(repository.create())
            withContext(Dispatchers.IO) {
                app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    ?: error("Can't write")
            }
            _messages.tryEmit(app.getString(R.string.backup_saved))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _messages.tryEmit(app.getString(R.string.backup_failed))
        }
    }

    /** Reads a backup file and asks for confirmation (see [pending]). */
    fun open(uri: Uri) = work {
        try {
            val text = withContext(Dispatchers.IO) {
                app.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            } ?: throw NotABackupException()
            _pending.value = repository.decode(text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _messages.tryEmit(app.getString(R.string.backup_not_valid))
        }
    }

    fun confirmRestore() {
        val backup = _pending.value ?: return
        _pending.value = null
        work {
            val r = repository.restore(backup)
            if (r.interestsChanged) app.appGraph.rebuildMixes()
            _messages.tryEmit(app.getString(R.string.restore_done, r.likesAdded, r.playlistsCreated, r.songsAdded))
        }
    }

    fun cancelRestore() {
        _pending.value = null
    }

    private fun work(block: suspend () -> Unit) = viewModelScope.launch {
        _busy.value = true
        try {
            block()
        } finally {
            _busy.value = false
        }
    }
}

/** The "Back up" and "Restore from backup" rows, with their file pickers and the confirm dialog. */
@Composable
fun BackupRows() {
    val viewModel: BackupViewModel = viewModel()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val pending by viewModel.pending.collectAsStateWithLifecycle()
    val notices = LocalNotices.current
    // "Save as…" (the owner chooses where: Downloads, Google Drive…) and "Open…".
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) viewModel.saveTo(uri)
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.open(uri)
    }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { notices.show(it, long = true) }
    }
    val working = stringResource(R.string.backup_working)

    NavRow(
        icon = AuraIcons.Backup,
        title = stringResource(R.string.backup_create),
        subtitle = if (busy) working else stringResource(R.string.backup_create_hint),
        onClick = { if (!busy) create.launch(BackupRepository.fileName()) },
    )
    CardDivider()
    NavRow(
        icon = AuraIcons.Restore,
        title = stringResource(R.string.backup_restore),
        subtitle = stringResource(R.string.backup_restore_hint),
        // Any file: phones and cloud drives don't always label .json files as JSON.
        onClick = { if (!busy) open.launch(arrayOf("*/*")) },
    )

    pending?.let { backup ->
        val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(backup.createdAt))
        AuraDialog(
            title = stringResource(R.string.restore_title),
            message = stringResource(
                R.string.restore_message,
                date,
                pluralStringResource(R.plurals.backup_playlists, backup.playlists.size, backup.playlists.size),
                pluralStringResource(R.plurals.backup_likes, backup.likedSongs.size, backup.likedSongs.size),
            ),
            confirmLabel = stringResource(R.string.restore_action),
            onConfirm = viewModel::confirmRestore,
            onDismiss = viewModel::cancelRestore,
        )
    }
}
