package com.aura.music.data.update

import android.content.Context
import android.util.Log
import com.aura.music.data.SettingsRepository
import com.aura.music.util.NetworkMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Why an update step failed, in words the owner understands (see UpdateUi). */
enum class UpdateProblem {
    NoInternet,
    /** "Download updates on Wi-Fi only" is on and the phone is on mobile data. */
    WifiOnly,
    LowStorage,
    /** The file didn't match update.json (damaged or changed). */
    HashMismatch,
    /** Not signed by the same key as the installed LYRIX. */
    SignatureMismatch,
    InstallCancelled,
    /** "Install unknown apps" isn't allowed for LYRIX. */
    PermissionDenied,
    /** The update server answered with something unusable, or Android refused for another reason. */
    ServerProblem,
    InstallFailed,
}

/** Which step a Retry repeats. */
enum class UpdateStep { Check, Download, Install }

sealed interface UpdateStatus {
    /** Nothing happening (see [UpdateRepository.lastCheckedAt] for when it last looked). */
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    data class UpToDate(val checkedAt: Long) : UpdateStatus
    data class Available(val manifest: UpdateManifest) : UpdateStatus
    data class Downloading(val manifest: UpdateManifest, val done: Long, val total: Long) : UpdateStatus
    data class Verifying(val manifest: UpdateManifest) : UpdateStatus
    /** Verified and waiting for the owner's OK to hand it to Android. */
    data class ReadyToInstall(val manifest: UpdateManifest) : UpdateStatus
    /** Waiting for "Install unknown apps" to be allowed. */
    data class NeedsPermission(val manifest: UpdateManifest) : UpdateStatus
    /** Android's confirm screen is up (or about to be). */
    data class Installing(val manifest: UpdateManifest) : UpdateStatus
    data class Failed(val problem: UpdateProblem, val step: UpdateStep, val manifest: UpdateManifest?) : UpdateStatus
}

/** Where a check came from: automatic checks are quiet and respect "Skip this version". */
enum class CheckKind { Manual, OnOpen, Background }

/**
 * Finds, downloads, verifies and installs new versions of LYRIX (Phase 10).
 * No account, no tracking: the only request is a plain download of update.json and the APK.
 */
class UpdateRepository(
    private val context: Context,
    http: OkHttpClient,
    private val settings: SettingsRepository,
    private val network: NetworkMonitor,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val store = UpdateStore(context)
    private val verifier = ApkVerifier(context)
    private val installer = UpdateInstaller(context)

    /** Short timeouts for the tiny manifest; downloads get a longer read timeout. */
    private val manifestClient = http.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()
    private val downloader = UpdateDownloader(
        http.newBuilder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build(),
        File(context.cacheDir, "updates"),
    )

    val installedVersionCode: Int = ApkVerifier.installedVersionCode(context)
    val installedVersionName: String = ApkVerifier.installedVersionName(context)

    private val _status = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    val status: StateFlow<UpdateStatus> = _status.asStateFlow()

    private val memory = store.memory.stateIn(scope, SharingStarted.Eagerly, null)
    val lastCheckedAt: StateFlow<Long> = memory.filterNotNull().map { it.lastCheckAt }.distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, 0L)

    /** The newest manifest seen (cached), for the "please update" banner on Home. */
    val latestKnown: StateFlow<UpdateManifest?> = memory.filterNotNull().map { m -> m.lastManifestJson?.let(UpdateRules::parse) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /** Installed version is below the newest version's minimum: show the persistent banner. */
    val mustUpdate: StateFlow<Boolean> = latestKnown.map { UpdateRules.mustUpdate(it, installedVersionCode) }
        .stateIn(scope, SharingStarted.Eagerly, false)

    val developerOptions: StateFlow<Boolean> = memory.filterNotNull().map { it.developerOptions }
        .stateIn(scope, SharingStarted.Eagerly, false)
    val manifestOverride: StateFlow<String?> = memory.filterNotNull().map { it.manifestOverride }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /** Ask the app to show the update sheet (from a notification, a banner, About). */
    private val _sheetRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val sheetRequests: SharedFlow<Unit> = _sheetRequests.asSharedFlow()
    fun requestSheet() {
        // After a restart the newer version is only remembered: show it as available again.
        val known = latestKnown.value
        if (_status.value is UpdateStatus.Idle && known != null && UpdateRules.isNewer(known, installedVersionCode)) {
            _status.value = UpdateStatus.Available(known)
        }
        _sheetRequests.tryEmit(Unit)
    }

    /** "What's new in <version>": set once after an update, until the sheet was shown. */
    private val _whatsNew = MutableStateFlow<ChangelogEntry?>(null)
    val whatsNew: StateFlow<ChangelogEntry?> = _whatsNew.asStateFlow()
    fun whatsNewShown() { _whatsNew.value = null }

    private var job: Job? = null

    // ------------------------------------------------------------------ start

    /** Called when the app's screen opens: "What's new", tidy-up, schedule, and the 12-hour check. */
    fun onAppOpened() {
        scope.launch {
            val mem = store.read()
            val previous = mem.lastRunVersionCode
            val cached = mem.lastManifestJson?.let(UpdateRules::parse)
            if (previous != installedVersionCode) {
                store.ran(installedVersionCode)
                // Only after an update (not a fresh install): show the notes for this version once.
                // The bundled CHANGELOG.md comes first; the update's own notes are the fallback.
                if (previous in 1 until installedVersionCode) {
                    _whatsNew.value = Changelog.notesFor(Changelog.load(context), installedVersionName)
                        ?: cached?.takeIf { it.versionCode == installedVersionCode && it.releaseNotes.isNotEmpty() }
                            ?.let { ChangelogEntry(it.versionName, null, it.releaseNotes) }
                }
            }
            // An APK for this (or an older) version is no longer needed.
            downloader.cleanUp(keep = cached?.takeIf { it.versionCode > installedVersionCode })

            val s = settings.settings.filterNotNull().first()
            UpdateCheckWorker.schedule(context, s.autoUpdateChecks)
            if (s.autoUpdateChecks && UpdateRules.autoCheckDue(mem.lastCheckAt, System.currentTimeMillis())) {
                check(CheckKind.OnOpen)
            }
        }
        // Follow the "Automatic update checks" switch.
        scope.launch {
            settings.settings.filterNotNull().map { it.autoUpdateChecks }.distinctUntilChanged().collect {
                UpdateCheckWorker.schedule(context, it)
            }
        }
    }

    // ------------------------------------------------------------------ check

    /** Looks for a newer version. Manual checks always show the result. */
    fun checkNow() { if (!isBusy()) { job = scope.launch { check(CheckKind.Manual) } } }

    private fun isBusy() = when (_status.value) {
        is UpdateStatus.Checking, is UpdateStatus.Downloading, is UpdateStatus.Verifying, is UpdateStatus.Installing -> true
        else -> false
    }

    /**
     * Fetches update.json and decides. Returns the manifest when there is something to offer.
     * Quiet checks don't show "Checking…" or errors, and leave an update that is already
     * downloading or waiting alone.
     */
    suspend fun check(kind: CheckKind): UpdateManifest? {
        val quiet = kind != CheckKind.Manual
        val before = _status.value
        if (quiet && before !is UpdateStatus.Idle && before !is UpdateStatus.UpToDate && before !is UpdateStatus.Failed) return null
        if (!quiet) _status.value = UpdateStatus.Checking
        val mem = store.read()
        val primary = mem.manifestOverride?.takeIf(UpdateRules::isSafeUrl) ?: UpdateConfig.DEFAULT_MANIFEST_URL
        val knownMirrors = mem.lastManifestJson?.let(UpdateRules::parse)?.mirrors.orEmpty()
        val result = fetchManifest(UpdateRules.manifestUrls(primary, knownMirrors))
        val now = System.currentTimeMillis()
        return result.fold(
            onSuccess = { (manifest, raw) ->
                store.checked(now, raw)
                if (UpdateRules.shouldOffer(manifest, installedVersionCode, mem.skippedVersionCode, manual = !quiet)) {
                    if (!quiet || _status.value !is UpdateStatus.Available) _status.value = UpdateStatus.Available(manifest)
                    manifest
                } else {
                    if (!quiet || _status.value is UpdateStatus.Idle) _status.value = UpdateStatus.UpToDate(now)
                    null
                }
            },
            onFailure = { e ->
                Log.w(UpdateInstaller.TAG, "update check failed", e)
                if (!quiet) {
                    val problem = if (!network.isOnline() || e is java.net.UnknownHostException || e is java.net.ConnectException ||
                        e is java.net.SocketTimeoutException
                    ) UpdateProblem.NoInternet else UpdateProblem.ServerProblem
                    _status.value = UpdateStatus.Failed(problem, UpdateStep.Check, null)
                }
                null
            },
        )
    }

    private suspend fun fetchManifest(urls: List<String>): Result<Pair<UpdateManifest, String>> = withContext(Dispatchers.IO) {
        var last: Throwable = IOException("no address")
        for (url in urls) {
            try {
                val request = Request.Builder().url(url).header("Cache-Control", "no-cache").build()
                manifestClient.newCall(request).execute().use { r ->
                    if (!UpdateRules.isSafeUrl(r.request.url.toString())) throw IOException("not https")
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    val bytes = r.body.source().apply { request(UpdateConfig.MAX_MANIFEST_BYTES + 1L) }.buffer
                    if (bytes.size > UpdateConfig.MAX_MANIFEST_BYTES) throw IOException("manifest too big")
                    val text = bytes.readUtf8()
                    val manifest = UpdateRules.parse(text) ?: throw IOException("bad manifest")
                    return@withContext Result.success(manifest to text)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                last = e
            }
        }
        Result.failure(last)
    }

    // ------------------------------------------------------------------ sheet buttons

    /** Later: keep it for another time (About still shows it). */
    fun later() = Unit

    fun skip(manifest: UpdateManifest) {
        scope.launch { store.skip(manifest.versionCode) }
        if (_status.value.let { it is UpdateStatus.Available || it is UpdateStatus.Failed }) {
            _status.value = UpdateStatus.UpToDate(System.currentTimeMillis())
        }
    }

    /** Update now: download (respecting Wi-Fi only unless [allowMobileData]), verify, then install. */
    fun startUpdate(manifest: UpdateManifest, allowMobileData: Boolean = false) {
        if (isBusy()) return
        job = scope.launch {
            if (!network.isOnline() && downloader.downloadedBytes(manifest) < manifest.sizeBytes) {
                _status.value = UpdateStatus.Failed(UpdateProblem.NoInternet, UpdateStep.Download, manifest); return@launch
            }
            if (!allowMobileData && settings.currentBlocking().updateWifiOnly && network.isOnMobileData() &&
                downloader.downloadedBytes(manifest) < manifest.sizeBytes
            ) {
                _status.value = UpdateStatus.Failed(UpdateProblem.WifiOnly, UpdateStep.Download, manifest); return@launch
            }
            _status.value = UpdateStatus.Downloading(manifest, downloader.downloadedBytes(manifest), manifest.sizeBytes)
            val file = try {
                downloader.download(manifest) { done, total -> _status.value = UpdateStatus.Downloading(manifest, done, total) }
            } catch (e: UpdateDownloadException) {
                Log.w(UpdateInstaller.TAG, "download failed", e)
                val problem = when (e.reason) {
                    DownloadStop.LowStorage -> UpdateProblem.LowStorage
                    DownloadStop.NoInternet -> UpdateProblem.NoInternet
                    DownloadStop.ServerProblem -> if (network.isOnline()) UpdateProblem.ServerProblem else UpdateProblem.NoInternet
                }
                _status.value = UpdateStatus.Failed(problem, UpdateStep.Download, manifest)
                return@launch
            }
            _status.value = UpdateStatus.Verifying(manifest)
            when (verifier.verify(file, manifest)) {
                ApkVerifier.Result.Ok -> {
                    _status.value = UpdateStatus.ReadyToInstall(manifest)
                    install(manifest)
                }
                ApkVerifier.Result.HashMismatch -> {
                    file.delete() // a damaged file is never kept
                    _status.value = UpdateStatus.Failed(UpdateProblem.HashMismatch, UpdateStep.Download, manifest)
                }
                ApkVerifier.Result.SignatureMismatch, ApkVerifier.Result.NotThisApp -> {
                    file.delete()
                    _status.value = UpdateStatus.Failed(UpdateProblem.SignatureMismatch, UpdateStep.Download, manifest)
                }
            }
        }
    }

    /** Hands the verified file to Android (asks for the install permission first if needed). */
    fun install(manifest: UpdateManifest) {
        val file = downloader.finalFile(manifest)
        if (!file.isFile) { startUpdate(manifest); return }
        if (!installer.canInstall()) {
            _status.value = UpdateStatus.NeedsPermission(manifest)
            return
        }
        _status.value = UpdateStatus.Installing(manifest)
        if (!installer.install(file)) _status.value = UpdateStatus.Failed(UpdateProblem.InstallFailed, UpdateStep.Install, manifest)
    }

    fun permissionSettingsIntent() = installer.permissionSettingsIntent()

    /** Back from the "Install unknown apps" screen: continue, or explain that it's still off. */
    fun permissionScreenClosed() {
        val s = _status.value as? UpdateStatus.NeedsPermission ?: return
        if (installer.canInstall()) install(s.manifest)
        else _status.value = UpdateStatus.Failed(UpdateProblem.PermissionDenied, UpdateStep.Install, s.manifest)
    }

    /** When the APK was handed to the phone's installer app (ACTION_VIEW fallback), else 0. */
    @Volatile private var handedOverAt = 0L

    /** ACTION_VIEW fallback: no result comes back. Back in the app = it wasn't installed. */
    fun installHandedOver() { handedOverAt = System.currentTimeMillis() }

    /**
     * The app came back to the front. Only matters for the ACTION_VIEW fallback (a session
     * reports its own result): if LYRIX is still running a moment later, it wasn't installed.
     */
    fun returnedToApp() {
        val s = _status.value as? UpdateStatus.Installing ?: return
        if (handedOverAt == 0L || System.currentTimeMillis() - handedOverAt < 1_000) return
        handedOverAt = 0L
        // Give the installer's result a moment to arrive first.
        scope.launch {
            kotlinx.coroutines.delay(1_500)
            if (_status.value == s) _status.value = UpdateStatus.Failed(UpdateProblem.InstallCancelled, UpdateStep.Install, s.manifest)
        }
    }

    fun installFinished(outcome: InstallOutcome) {
        val manifest = when (val s = _status.value) {
            is UpdateStatus.Installing -> s.manifest
            is UpdateStatus.ReadyToInstall -> s.manifest
            is UpdateStatus.Failed -> s.manifest
            else -> latestKnown.value
        }
        _status.value = when (outcome) {
            InstallOutcome.Success -> UpdateStatus.UpToDate(System.currentTimeMillis())
            InstallOutcome.Cancelled -> UpdateStatus.Failed(UpdateProblem.InstallCancelled, UpdateStep.Install, manifest)
            InstallOutcome.LowStorage -> UpdateStatus.Failed(UpdateProblem.LowStorage, UpdateStep.Install, manifest)
            InstallOutcome.Conflict -> UpdateStatus.Failed(UpdateProblem.SignatureMismatch, UpdateStep.Install, manifest)
            InstallOutcome.Blocked, is InstallOutcome.Failed -> UpdateStatus.Failed(UpdateProblem.InstallFailed, UpdateStep.Install, manifest)
        }
    }

    /** Retry the step that failed. */
    fun retry(allowMobileData: Boolean = false) {
        val s = _status.value as? UpdateStatus.Failed ?: return
        when {
            s.step == UpdateStep.Check || s.manifest == null -> checkNow()
            s.step == UpdateStep.Install -> install(s.manifest)
            else -> startUpdate(s.manifest, allowMobileData)
        }
    }

    /** Stops a running download (the part already downloaded is kept for later). */
    fun cancelDownload() {
        val s = _status.value as? UpdateStatus.Downloading ?: return
        job?.cancel()
        _status.value = UpdateStatus.Available(s.manifest)
    }

    // ------------------------------------------------------------------ developer options

    fun setDeveloperOptions(on: Boolean) { scope.launch { store.setDeveloperOptions(on) } }

    /** Saves another update.json address (https only); null/blank = back to the built-in one. */
    fun setManifestOverride(url: String?): Boolean {
        val clean = url?.trim().orEmpty()
        if (clean.isNotEmpty() && !UpdateRules.isSafeUrl(clean)) return false
        scope.launch { store.setOverride(clean.ifEmpty { null }) }
        // What the old address said no longer counts (unless an update is on its way right now).
        if (!isBusy()) _status.value = UpdateStatus.Idle
        return true
    }
}
