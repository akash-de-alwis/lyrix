package com.aura.music.ui.profile

import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aura.music.AppGraph
import com.aura.music.R
import com.aura.music.data.profile.BadPhotoException
import com.aura.music.data.profile.SuggestedArtists
import com.aura.music.domain.model.ArtistSuggestions
import com.aura.music.domain.model.ErrorKind
import com.aura.music.domain.model.Nickname
import com.aura.music.domain.model.PhotoCrop
import com.aura.music.domain.model.PickedArtist
import com.aura.music.domain.model.Profile
import com.aura.music.domain.model.SearchFilter
import com.aura.music.domain.model.SearchResults
import com.aura.music.domain.model.musicErrorKind
import com.aura.music.domain.model.toPick
import com.aura.music.ui.UiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/** The pages of the first-run setup, in order. ("Look" = Choose your look, Phase 12: Classic or Glass.) */
enum class SetupStep { Welcome, Nickname, Photo, Look, Taste, Artists, AllSet }

/** What "All set" is doing: making the first mixes, done, or nothing to do (and why). */
enum class MixesStep { Building, Ready, Offline, Failed, NothingChosen }

/**
 * The profile while it is being edited, shared by the setup and by Edit profile. Nothing is saved
 * for real until [finishSetup] / [saveEdits]. Everything typed or chosen is also put in
 * [saved], Android's safe box, so it survives turning the phone and the app being closed in the
 * background.
 */
class ProfileEditorViewModel(private val graph: AppGraph, private val saved: SavedStateHandle) : ViewModel() {
    private val photos = graph.profile.photos

    /** The profile as it was when this was opened: what Skip goes back to, and what "changed" is measured against. */
    val original: Profile = saved.get<String>(ORIGINAL)?.let(::decode) ?: graph.profile.current.also { saved[ORIGINAL] = encode(it) }

    private val _draft = MutableStateFlow(saved.get<String>(DRAFT)?.let(::decode) ?: original)
    val draft: StateFlow<Profile> = _draft.asStateFlow()

    private val _step = MutableStateFlow(SetupStep.entries[(saved[STEP] ?: 0).coerceIn(0, SetupStep.entries.lastIndex)])
    val step: StateFlow<SetupStep> = _step.asStateFlow()

    private val _messages = MutableSharedFlow<Int>(extraBufferCapacity = 4)

    /** Short messages to show (string resources). */
    val messages: SharedFlow<Int> = _messages.asSharedFlow()

    val hasChanges: Boolean
        get() = _draft.value.let { Nickname.clean(it.nickname) != original.nickname || it.photo != original.photo || !it.sameInterests(original) }

    private fun change(transform: (Profile) -> Profile) {
        _draft.update(transform)
        saved[DRAFT] = encode(_draft.value)
    }

    // ------------------------------------------------------------------ steps

    fun go(step: SetupStep) {
        if (step == _step.value) return
        _step.value = step
        saved[STEP] = step.ordinal
        if (step == SetupStep.AllSet) finishSetup()
    }

    fun next() = go(SetupStep.entries[(_step.value.ordinal + 1).coerceAtMost(SetupStep.entries.lastIndex)])

    fun back() = go(SetupStep.entries[(_step.value.ordinal - 1).coerceAtLeast(0)])

    /** Skip: leaves this step as it was before the setup was opened (on the first run: empty), and goes on. */
    fun skip() {
        change {
            when (_step.value) {
                SetupStep.Nickname -> it.copy(nickname = original.nickname)
                SetupStep.Photo -> it.copy(photo = original.photo)
                SetupStep.Taste -> it.copy(languages = original.languages, genres = original.genres)
                SetupStep.Artists -> it.copy(artists = original.artists)
                else -> it
            }
        }
        next()
    }

    // --------------------------------------------------------------- nickname

    fun setNickname(text: String) = change { it.copy(nickname = text) }

    // ------------------------------------------------------------------ photo

    private val _cropping = MutableStateFlow<Bitmap?>(null)

    /** The picture on the crop page, or null when it's closed. */
    val cropping: StateFlow<Bitmap?> = _cropping.asStateFlow()

    private val _photoBusy = MutableStateFlow(false)
    val photoBusy: StateFlow<Boolean> = _photoBusy.asStateFlow()

    /** [uri] is null when the photo picker was closed without choosing. */
    fun photoPicked(uri: Uri?) {
        if (uri == null) say(R.string.photo_none_chosen) else photoWork {
            _cropping.value = photos.open(uri)
            saved[CROPPING] = true
        }
    }

    fun noPhotoPicker() = say(R.string.photo_no_picker)

    fun saveCrop(crop: PhotoCrop) {
        val source = _cropping.value ?: return
        photoWork {
            val name = photos.saveCropped(source, crop.within(source.width, source.height))
            change { it.copy(photo = name) }
            closeCrop()
        }
    }

    fun closeCrop() {
        _cropping.value = null
        saved[CROPPING] = false
    }

    fun removePhoto() = change { it.copy(photo = null) }

    private fun photoWork(block: suspend () -> Unit) {
        if (_photoBusy.value) return
        viewModelScope.launch {
            _photoBusy.value = true
            try {
                block()
            } catch (e: BadPhotoException) {
                say(R.string.photo_bad)
            } finally {
                _photoBusy.value = false
            }
        }
    }

    private fun say(@StringRes text: Int) {
        _messages.tryEmit(text)
    }

    // -------------------------------------------------- languages and genres

    fun toggleLanguage(id: String) = change { it.copy(languages = it.languages.toggled(id)) }

    fun toggleGenre(id: String) = change { it.copy(genres = it.genres.toggled(id)) }

    private fun List<String>.toggled(id: String) = if (id in this) this - id else this + id

    // ---------------------------------------------------------------- artists

    private val _suggested = MutableStateFlow<SuggestedArtists?>(null)

    /** The suggested artists; null until the page has been opened. */
    val suggested: StateFlow<SuggestedArtists?> = _suggested.asStateFlow()

    /** Artists chosen earlier or found by searching: shown in front of the suggestions, and they stay put when unticked. */
    private val _extra = MutableStateFlow(_draft.value.artists)
    val extraArtists: StateFlow<List<PickedArtist>> = _extra.asStateFlow()

    private var suggestedFor: List<String>? = null
    private var suggestJob: Job? = null

    /** Called whenever the artist page opens: suggestions for the languages and genres chosen now. */
    fun loadArtists(retry: Boolean = false) {
        val names = ArtistSuggestions.namesFor(_draft.value.languages, _draft.value.genres)
        if (!retry && names == suggestedFor && _suggested.value?.error == null) return
        suggestedFor = names
        _suggested.value = SuggestedArtists(names.map { null })
        suggestJob?.cancel()
        suggestJob = viewModelScope.launch { graph.artistPicks.suggestions(names).collect { _suggested.value = it } }
    }

    fun toggleArtist(artist: PickedArtist) {
        val chosen = _draft.value.artists
        when {
            chosen.any { it.key == artist.key } -> change { it.copy(artists = chosen.filter { a -> a.key != artist.key }) }
            chosen.size >= MAX_ARTISTS -> say(R.string.artists_too_many)
            else -> {
                change { it.copy(artists = chosen + artist) }
                val known = _extra.value + _suggested.value?.spots.orEmpty().filterNotNull()
                if (known.none { it.key == artist.key }) _extra.update { listOf(artist) + it }
            }
        }
    }

    private val _artistQuery = MutableStateFlow(saved[QUERY] ?: "")
    val artistQuery: StateFlow<String> = _artistQuery.asStateFlow()

    private val _artistResults = MutableStateFlow<UiState<List<PickedArtist>>?>(null)

    /** What the artist search found; null while the box is empty. */
    val artistResults: StateFlow<UiState<List<PickedArtist>>?> = _artistResults.asStateFlow()
    private var searchJob: Job? = null

    /** Searches once typing pauses ([now] = straight away: the keyboard's Search key, or Try again). */
    fun searchArtists(text: String, now: Boolean = false) {
        val same = text.trim() == _artistQuery.value.trim()
        _artistQuery.value = text
        saved[QUERY] = text
        if (same && !now && _artistResults.value != null) return
        searchJob?.cancel()
        if (text.isBlank()) {
            _artistResults.value = null
            return
        }
        _artistResults.value = UiState.Loading
        searchJob = viewModelScope.launch {
            if (!now) delay(SEARCH_DELAY_MS)
            _artistResults.value = try {
                val found = graph.music.search(text.trim(), SearchFilter.Artists) as? SearchResults.Artists
                UiState.Success(found?.items.orEmpty().map { it.toPick() }.distinctBy { it.key })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(e.message, e.musicErrorKind() ?: ErrorKind.Unknown)
            }
        }
    }

    // ----------------------------------------------------------------- saving

    private val _mixes = MutableStateFlow(MixesStep.Building)

    /** What the "All set" page says. */
    val mixes: StateFlow<MixesStep> = _mixes.asStateFlow()
    private var finishJob: Job? = null

    private fun finalProfile(freshChoice: Boolean): Profile {
        val d = _draft.value
        return d.copy(
            nickname = Nickname.clean(d.nickname),
            chosenAt = if (d.hasInterests && freshChoice) System.currentTimeMillis() else original.chosenAt,
        )
    }

    /** "All set": saves the profile (the setup won't show by itself again) and makes the first mixes. */
    private fun finishSetup() {
        finishJob?.cancel()
        _mixes.value = MixesStep.Building
        finishJob = viewModelScope.launch {
            val profile = finalProfile(freshChoice = true)
            graph.profile.save(profile, finishSetup = true, cleanUp = false)
            _mixes.value = when {
                !profile.hasInterests -> MixesStep.NothingChosen
                !graph.network.isOnline() -> MixesStep.Offline
                else -> {
                    graph.rebuildMixes().join()
                    if (graph.smartMixes.status.value.error == null) MixesStep.Ready else MixesStep.Failed
                }
            }
        }
    }

    /** Edit profile → Save. */
    fun saveEdits(then: () -> Unit) {
        viewModelScope.launch {
            val newChoices = !_draft.value.sameInterests(original)
            graph.profile.save(finalProfile(freshChoice = newChoices))
            if (newChoices) graph.rebuildMixes()
            then()
        }
    }

    /** The setup or Edit profile is closing: removes photos that were cropped but not kept. */
    fun closing() {
        photos.deleteAllExcept(graph.profile.current.photo)
    }

    init {
        // Android closed the app while a picture was being cropped, or on the last page: carry on there.
        if (saved.get<Boolean>(CROPPING) == true) viewModelScope.launch { _cropping.value = photos.reopen() }
        if (_step.value == SetupStep.AllSet) finishSetup()
        if (_artistQuery.value.isNotBlank()) searchArtists(_artistQuery.value, now = true)
    }

    private companion object {
        const val ORIGINAL = "original"
        const val DRAFT = "draft"
        const val STEP = "step"
        const val CROPPING = "cropping"
        const val QUERY = "artistQuery"
        const val SEARCH_DELAY_MS = 400L
        const val MAX_ARTISTS = 50

        fun encode(profile: Profile): String = Json.encodeToString(profile)
        fun decode(text: String): Profile? = runCatching { Json.decodeFromString<Profile>(text) }.getOrNull()
    }
}
