package com.aura.music.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aura.music.data.SettingsRepository
import com.aura.music.data.StorageRepository
import com.aura.music.data.StorageUsage
import com.aura.music.data.downloads.DownloadRepository
import com.aura.music.domain.model.AppSettings
import com.aura.music.ui.UiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The Settings screen: the saved choices, the storage numbers, and "Clear cache". */
class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val storageRepository: StorageRepository,
    private val downloads: DownloadRepository,
) : ViewModel() {

    /** null for a moment while the saved settings load. */
    val settings: StateFlow<AppSettings?> = settingsRepository.settings

    private val _storage = MutableStateFlow<UiState<StorageUsage>>(UiState.Loading)
    val storage: StateFlow<UiState<StorageUsage>> = _storage.asStateFlow()

    private val _clearing = MutableStateFlow(false)
    val clearing: StateFlow<Boolean> = _clearing.asStateFlow()

    /** Bytes freed by the last "Clear cache" (shown as a short message). */
    private val _cleared = MutableSharedFlow<Long>(extraBufferCapacity = 1)
    val cleared: SharedFlow<Long> = _cleared.asSharedFlow()

    init {
        refreshStorage()
    }

    fun update(transform: (AppSettings) -> AppSettings) = settingsRepository.update(transform)

    fun refreshStorage() {
        viewModelScope.launch {
            if (_storage.value !is UiState.Success) _storage.value = UiState.Loading
            _storage.value = try {
                UiState.Success(storageRepository.usage())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(e.message)
            }
        }
    }

    private val _deletingDownloads = MutableStateFlow(false)
    val deletingDownloads: StateFlow<Boolean> = _deletingDownloads.asStateFlow()

    /** Fires once all downloads are deleted (shown as a short message). */
    private val _downloadsDeleted = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val downloadsDeleted: SharedFlow<Unit> = _downloadsDeleted.asSharedFlow()

    fun deleteAllDownloads() {
        if (_deletingDownloads.value) return
        viewModelScope.launch {
            _deletingDownloads.value = true
            runCatching { downloads.deleteAll() }
            _deletingDownloads.value = false
            _downloadsDeleted.tryEmit(Unit)
            refreshStorage()
        }
    }

    fun clearCache() {
        if (_clearing.value) return
        viewModelScope.launch {
            _clearing.value = true
            val freed = runCatching { storageRepository.clearCache() }.getOrDefault(0L)
            _clearing.value = false
            _cleared.tryEmit(freed)
            refreshStorage()
        }
    }
}
