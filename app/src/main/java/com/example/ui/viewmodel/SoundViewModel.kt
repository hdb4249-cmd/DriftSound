package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.db.AppDatabase
import com.example.data.model.CustomMix
import com.example.data.model.SoundEntity
import com.example.data.model.SynthPreset
import com.example.data.model.UsageSession
import com.example.data.preferences.SleepAppearanceSettings
import com.example.data.preferences.SleepGradientTheme
import com.example.data.preferences.SleepPreferencesStore
import com.example.data.repository.SleepAudioQualityFilter
import com.example.data.repository.SoundRepository
import com.example.data.repository.SoundRepositoryImpl
import com.example.dsp.RealtimeNoiseSynthesizer
import com.example.dsp.SynthNoiseColor
import com.example.playback.ActiveSoundState
import com.example.playback.ExoPlayerMixer
import com.example.playback.SoundPlayerEngine
import com.example.ui.components.CuratedVisualBackdrop
import com.example.ui.components.CuratedVisualBackdrops
import com.example.ui.components.VisualScene
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

data class SynthUiState(
    val isPlaying: Boolean = false,
    val noiseColor: SynthNoiseColor = SynthNoiseColor.PINK,
    val highPassHz: Float = 60f,
    val lowPassHz: Float = 2800f,
    val volume: Float = 0.75f
)

private data class ActiveSessionMeta(
    val soundId: String,
    val soundName: String,
    val category: String,
    val startedAtMillis: Long
)

class SoundViewModel(application: Application) : AndroidViewModel(application) {

    private val soundDao = AppDatabase.getInstance(application).soundDao()
    val repository: SoundRepository = SoundRepositoryImpl(application, soundDao)
    private val preferencesStore = SleepPreferencesStore(application)
    val playerEngine: SoundPlayerEngine = ExoPlayerMixer(application, viewModelScope)
    private var synthCreated = false
    private val noiseSynthesizer: RealtimeNoiseSynthesizer by lazy {
        synthCreated = true
        RealtimeNoiseSynthesizer()
    }
    private val activeSessionStarts = mutableMapOf<String, ActiveSessionMeta>()
    private val retriedCorruptSoundIds = mutableSetOf<String>()
    @Volatile
    private var pendingTimerCompletion = false

    val allCategories = listOf(
        "All",
        "Instrumental",
        "Sleep Music",
        "Live Radio",
        "Rain",
        "Ocean",
        "Thunder",
        "Forest",
        "White Noise",
        "Pink Noise",
        "Brown Noise",
        "Fan",
        "Campfire",
        "Night Crickets",
        "City Ambience",
        "Train",
        "Favorites"
    )

    private val _selectedCategory = MutableStateFlow("All")
    val selectedCategory: StateFlow<String> = _selectedCategory.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedTags = MutableStateFlow<Set<String>>(emptySet())
    val selectedTags: StateFlow<Set<String>> = _selectedTags.asStateFlow()

    private val _loadingSoundIds = MutableStateFlow<Set<String>>(emptySet())
    val loadingSoundIds: StateFlow<Set<String>> = _loadingSoundIds.asStateFlow()

    private val _isDiscoveringOnline = MutableStateFlow(false)
    val isDiscoveringOnline: StateFlow<Boolean> = _isDiscoveringOnline.asStateFlow()

    private val _statusBannerMessage = MutableStateFlow<String?>(null)
    val statusBannerMessage: StateFlow<String?> = _statusBannerMessage.asStateFlow()

    private val _selectedVisualScene = MutableStateFlow(VisualScene.AUTO)
    val selectedVisualScene: StateFlow<VisualScene> = _selectedVisualScene.asStateFlow()

    private val _visualIntensity = MutableStateFlow(0.85f)
    val visualIntensity: StateFlow<Float> = _visualIntensity.asStateFlow()

    private val _breathingGuideEnabled = MutableStateFlow(false)
    val breathingGuideEnabled: StateFlow<Boolean> = _breathingGuideEnabled.asStateFlow()

    private val _showPhotoBackdrop = MutableStateFlow(false)
    val showPhotoBackdrop: StateFlow<Boolean> = _showPhotoBackdrop.asStateFlow()

    private val _nightDimLevel = MutableStateFlow(0.20f)
    val nightDimLevel: StateFlow<Float> = _nightDimLevel.asStateFlow()

    private val _curatedBackdrops = MutableStateFlow(CuratedVisualBackdrops.backdropsForScene(VisualScene.AUTO))
    val curatedBackdrops: StateFlow<List<CuratedVisualBackdrop>> = _curatedBackdrops.asStateFlow()

    private val _currentBackdropIndex = MutableStateFlow(0)
    val currentBackdropIndex: StateFlow<Int> = _currentBackdropIndex.asStateFlow()

    private val _synthState = MutableStateFlow(SynthUiState())
    val synthState: StateFlow<SynthUiState> = _synthState.asStateFlow()

    private val _isSleepModeActive = MutableStateFlow(false)
    val isSleepModeActive: StateFlow<Boolean> = _isSleepModeActive.asStateFlow()

    val appearanceSettings: StateFlow<SleepAppearanceSettings> = preferencesStore.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = SleepAppearanceSettings()
        )

    val synthPresets: StateFlow<List<SynthPreset>> = repository.getAllSynthPresets()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _searchAudioResults = MutableStateFlow<List<SoundEntity>>(emptyList())
    private var searchDebounceJob: Job? = null
    private var mixLaunchJob: Job? = null

    val allSounds: StateFlow<List<SoundEntity>> = repository.getAllSounds()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = SoundRepositoryImpl.CORE_SOUNDS
        )

    val filteredSounds: StateFlow<List<SoundEntity>> = combine(
        allSounds,
        _searchAudioResults,
        _selectedCategory,
        _searchQuery,
        _selectedTags
    ) { localSounds, remoteSearchResults, category, query, activeTags ->
        val localById = localSounds.associateBy { it.id }
        val trimmedQuery = query.trim()

        val pool = if (trimmedQuery.isBlank() && activeTags.isEmpty()) {
            if (remoteSearchResults.isEmpty()) {
                localSounds
            } else {
                val syncedRemote = remoteSearchResults.map { remote -> localById[remote.id] ?: remote }
                (localSounds + syncedRemote).distinctBy { it.id }
            }
        } else {
            val localMatches = localSounds.filter { sound ->
                val matchesQuery = trimmedQuery.isBlank() ||
                    sound.displayName.contains(trimmedQuery, ignoreCase = true) ||
                    sound.category.contains(trimmedQuery, ignoreCase = true) ||
                    sound.license.contains(trimmedQuery, ignoreCase = true) ||
                    (sound.attributionText?.contains(trimmedQuery, ignoreCase = true) == true)
                val matchesTags = SleepAudioQualityFilter.matchesAnyTag(sound, activeTags)
                matchesQuery && matchesTags
            }
            val syncedRemote = remoteSearchResults
                .map { remote -> localById[remote.id] ?: remote }
                .filter { sound ->
                    SleepAudioQualityFilter.matchesAnyTag(sound, activeTags)
                }
            (localMatches + syncedRemote).distinctBy { it.id }
        }

        pool.filter { sound ->
            when (category) {
                "All" -> true
                "Favorites" -> sound.isFavorite
                else -> sound.category.equals(category, ignoreCase = true)
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SoundRepositoryImpl.CORE_SOUNDS
    )

    val activeMix: StateFlow<Map<String, ActiveSoundState>> = playerEngine.activeMixState
    val isPlaying: StateFlow<Boolean> = playerEngine.isPlaying
    val timerRemainingSeconds: StateFlow<Long> = playerEngine.remainingTimerSeconds

    val customMixes: StateFlow<List<CustomMix>> = repository.getAllCustomMixes()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val weekWindowStartMillis: Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, -6)
    }.timeInMillis

    val weeklyUsageSessions: StateFlow<List<UsageSession>> =
        repository.getUsageSessionsSince(weekWindowStartMillis)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    val recentUsageSessions: StateFlow<List<UsageSession>> =
        repository.getRecentUsageSessions(limit = 50)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    init {
        playerEngine.setOnExternalStopAll {
            val completedByTimer = pendingTimerCompletion
            flushSynthSession(completedWithTimer = completedByTimer)
            if (activeSessionStarts.keys.none { it != SYNTH_SESSION_ID }) {
                pendingTimerCompletion = false
            }
            if (synthCreated) {
                noiseSynthesizer.stop()
            }
            _synthState.value = _synthState.value.copy(isPlaying = false)
        }
        playerEngine.setOnSleepTimerFinished {
            pendingTimerCompletion = true
            _isSleepModeActive.value = false
        }
        playerEngine.setOnPlaybackError { failedSound ->
            viewModelScope.launch {
                // Immediately purge any corrupt/partial cached file so bad audio can NEVER persist
                repository.invalidateCachedAudio(failedSound)

                if (failedSound.source == "generated" && retriedCorruptSoundIds.add(failedSound.id)) {
                    val recovered = runCatching {
                        val freshFile = repository.prepareSoundFile(failedSound.copy(localFilePath = null))
                        playerEngine.toggleSound(
                            failedSound.copy(localFilePath = freshFile.absolutePath),
                            freshFile
                        )
                    }.isSuccess
                    if (recovered) {
                        _statusBannerMessage.value = "Refreshed audio for ${failedSound.displayName}"
                        return@launch
                    }
                }

                _statusBannerMessage.value = if (failedSound.source == "generated") {
                    "Could not play ${failedSound.displayName} — tap again to retry"
                } else {
                    "Stream unavailable for \"${failedSound.displayName}\" — try another track"
                }
            }
        }

        viewModelScope.launch {
            playerEngine.activeMixState.collect { currentMix ->
                val now = System.currentTimeMillis()
                val activeIds = currentMix.keys

                // Record sessions for any sounds that just stopped
                val stoppedIds = activeSessionStarts.keys
                    .filter { it != SYNTH_SESSION_ID && it !in activeIds }
                val completedByTimer = pendingTimerCompletion
                stoppedIds.forEach { stoppedId ->
                    activeSessionStarts.remove(stoppedId)?.let { meta ->
                        val durationSec = ((now - meta.startedAtMillis) / 1000L).coerceAtLeast(0L)
                        if (durationSec >= MIN_LOGGED_SESSION_SECONDS) {
                            repository.recordUsageSession(
                                UsageSession(
                                    soundId = meta.soundId,
                                    soundName = meta.soundName,
                                    category = meta.category,
                                    startedAtMillis = meta.startedAtMillis,
                                    durationSeconds = durationSec,
                                    completedWithTimer = completedByTimer
                                )
                            )
                        }
                    }
                }
                if (activeIds.isEmpty()) {
                    pendingTimerCompletion = false
                }

                // Start tracking newly playing sounds
                currentMix.forEach { (id, state) ->
                    if (!activeSessionStarts.containsKey(id)) {
                        activeSessionStarts[id] = ActiveSessionMeta(
                            soundId = state.sound.id,
                            soundName = state.sound.displayName,
                            category = state.sound.category,
                            startedAtMillis = now
                        )
                    }
                }
            }
        }

        viewModelScope.launch {
            playerEngine.masterFadeMultiplier.collect { mult ->
                if (synthCreated) {
                    noiseSynthesizer.masterFadeMultiplier = mult
                }
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            repository.initializeCatalog()
            // Defer remote suggestion warm-up until after first frames settle, and skip if already cached
            if (!repository.hasRemoteSuggestions()) {
                delay(2500L)
                repository.fetchCuratedSuggestions()
            }
        }
    }

    companion object {
        private const val SYNTH_SESSION_ID = "dsp_realtime_synth"
        private const val MIN_LOGGED_SESSION_SECONDS = 2L
    }

    private fun startOrRotateSynthSession(color: SynthNoiseColor) {
        val existing = activeSessionStarts[SYNTH_SESSION_ID]
        val nextName = "${color.label} Synth"
        val nextCategory = "${color.label} Noise"
        if (existing != null && existing.soundName == nextName) return
        if (existing != null) {
            flushSynthSession(completedWithTimer = false)
        }
        activeSessionStarts[SYNTH_SESSION_ID] = ActiveSessionMeta(
            soundId = SYNTH_SESSION_ID,
            soundName = nextName,
            category = nextCategory,
            startedAtMillis = System.currentTimeMillis()
        )
    }

    private fun flushSynthSession(completedWithTimer: Boolean, scope: CoroutineScope = viewModelScope) {
        val meta = activeSessionStarts.remove(SYNTH_SESSION_ID) ?: return
        val durationSec = ((System.currentTimeMillis() - meta.startedAtMillis) / 1000L).coerceAtLeast(0L)
        if (durationSec >= MIN_LOGGED_SESSION_SECONDS) {
            scope.launch {
                repository.recordUsageSession(
                    UsageSession(
                        soundId = meta.soundId,
                        soundName = meta.soundName,
                        category = meta.category,
                        startedAtMillis = meta.startedAtMillis,
                        durationSeconds = durationSec,
                        completedWithTimer = completedWithTimer
                    )
                )
            }
        }
    }

    // --- Custom DSP Noise Synthesizer Controls ---

    fun toggleSynthPlayback() {
        val current = _synthState.value
        if (current.isPlaying) {
            flushSynthSession(completedWithTimer = false)
            noiseSynthesizer.stop()
            _synthState.value = current.copy(isPlaying = false)
            playerEngine.setExternalSynthStatus(false, null)
        } else {
            applySynthParamsToEngine(current)
            noiseSynthesizer.start()
            startOrRotateSynthSession(current.noiseColor)
            val updated = current.copy(isPlaying = true)
            _synthState.value = updated
            playerEngine.setExternalSynthStatus(true, formatSynthSummary(updated))
        }
    }

    fun setSynthNoiseColor(color: SynthNoiseColor) {
        val updated = _synthState.value.copy(noiseColor = color)
        _synthState.value = updated
        noiseSynthesizer.noiseColor = color
        if (updated.isPlaying) {
            startOrRotateSynthSession(color)
            playerEngine.setExternalSynthStatus(true, formatSynthSummary(updated))
        }
    }

    fun setSynthHighPassHz(hz: Float) {
        val clampedHpf = hz.coerceIn(20f, 2000f)
        val current = _synthState.value
        val adjustedLpf = current.lowPassHz.coerceAtLeast((clampedHpf * 1.25f).coerceAtLeast(200f))
        val updated = current.copy(highPassHz = clampedHpf, lowPassHz = adjustedLpf)
        _synthState.value = updated
        noiseSynthesizer.highPassHz = clampedHpf
        noiseSynthesizer.lowPassHz = adjustedLpf
        if (updated.isPlaying) {
            playerEngine.setExternalSynthStatus(true, formatSynthSummary(updated))
        }
    }

    fun setSynthLowPassHz(hz: Float) {
        val clampedLpf = hz.coerceIn(200f, 16000f)
        val current = _synthState.value
        val adjustedHpf = current.highPassHz.coerceAtMost((clampedLpf / 1.25f).coerceAtLeast(20f))
        val updated = current.copy(highPassHz = adjustedHpf, lowPassHz = clampedLpf)
        _synthState.value = updated
        noiseSynthesizer.highPassHz = adjustedHpf
        noiseSynthesizer.lowPassHz = clampedLpf
        if (updated.isPlaying) {
            playerEngine.setExternalSynthStatus(true, formatSynthSummary(updated))
        }
    }

    fun setSynthVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _synthState.value = _synthState.value.copy(volume = clamped)
        noiseSynthesizer.volume = clamped
    }

    fun applySynthFrequencyProfile(
        color: SynthNoiseColor,
        hpfHz: Float,
        lpfHz: Float,
        autoStart: Boolean = true
    ) {
        val safeHpf = hpfHz.coerceIn(20f, 2000f)
        val safeLpf = lpfHz.coerceIn((safeHpf * 1.25f).coerceAtLeast(200f), 16000f)
        val shouldPlay = autoStart || _synthState.value.isPlaying
        val updated = _synthState.value.copy(
            noiseColor = color,
            highPassHz = safeHpf,
            lowPassHz = safeLpf,
            isPlaying = shouldPlay
        )
        _synthState.value = updated
        applySynthParamsToEngine(updated)
        if (shouldPlay && !noiseSynthesizer.isRunning()) {
            noiseSynthesizer.start()
        }
        if (shouldPlay) {
            startOrRotateSynthSession(color)
            playerEngine.setExternalSynthStatus(true, formatSynthSummary(updated))
        }
    }

    fun saveCustomSynthPreset(name: String) {
        val s = _synthState.value
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.saveSynthPreset(
                SynthPreset(
                    name = trimmed,
                    noiseColor = s.noiseColor.name,
                    highPassHz = s.highPassHz,
                    lowPassHz = s.lowPassHz,
                    volume = s.volume
                )
            )
        }
    }

    fun applyCustomSynthPreset(preset: SynthPreset) {
        val color = runCatching { SynthNoiseColor.valueOf(preset.noiseColor) }
            .getOrDefault(SynthNoiseColor.PINK)
        setSynthVolume(preset.volume)
        applySynthFrequencyProfile(
            color = color,
            hpfHz = preset.highPassHz,
            lpfHz = preset.lowPassHz,
            autoStart = true
        )
    }

    fun deleteCustomSynthPreset(presetId: Int) {
        viewModelScope.launch {
            repository.deleteSynthPreset(presetId)
        }
    }

    private fun applySynthParamsToEngine(state: SynthUiState) {
        noiseSynthesizer.noiseColor = state.noiseColor
        noiseSynthesizer.highPassHz = state.highPassHz
        noiseSynthesizer.lowPassHz = state.lowPassHz
        noiseSynthesizer.volume = state.volume
    }

    private fun formatSynthSummary(state: SynthUiState): String {
        return "${state.noiseColor.label} Synth (${formatHz(state.highPassHz)}–${formatHz(state.lowPassHz)})"
    }

    private fun formatHz(hz: Float): String {
        return if (hz >= 1000f) {
            String.format(java.util.Locale.US, "%.1fkHz", hz / 1000f)
        } else {
            "${hz.toInt()}Hz"
        }
    }

    // --- Catalog, Search & Playback ---

    fun selectCategory(category: String) {
        _selectedCategory.value = category
    }

    fun toggleSearchTag(tagId: String) {
        val current = _selectedTags.value
        val next = if (tagId in current) current - tagId else current + tagId
        _selectedTags.value = next

        // When filtering by tag, switch category to All so matching tracks across categories appear immediately
        if (next.isNotEmpty() && _selectedCategory.value != "All") {
            _selectedCategory.value = "All"
        }

        searchDebounceJob?.cancel()
        if (next.isEmpty() && _searchQuery.value.isBlank()) {
            _searchAudioResults.value = emptyList()
            _isDiscoveringOnline.value = false
            _statusBannerMessage.value = null
            return
        }

        if (next.isNotEmpty()) {
            val combinedQuery = listOf(
                _searchQuery.value.trim(),
                SleepAudioQualityFilter.buildOnlineQueryForTags(next)
            ).filter { it.isNotBlank() }.joinToString(" ")
            searchDebounceJob = viewModelScope.launch {
                delay(420L)
                executeGlobalAudioSearch(combinedQuery)
            }
        }
    }

    fun clearSearchTags() {
        _selectedTags.value = emptySet()
        if (_searchQuery.value.isBlank()) {
            searchDebounceJob?.cancel()
            _searchAudioResults.value = emptyList()
            _isDiscoveringOnline.value = false
            _statusBannerMessage.value = null
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
        searchDebounceJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty() && _selectedTags.value.isEmpty()) {
            _searchAudioResults.value = emptyList()
            _isDiscoveringOnline.value = false
            _statusBannerMessage.value = null
            return
        }
        if (trimmed.length >= 2) {
            val queryWithTags = if (_selectedTags.value.isNotEmpty()) {
                "$trimmed ${SleepAudioQualityFilter.buildOnlineQueryForTags(_selectedTags.value)}"
            } else {
                trimmed
            }
            searchDebounceJob = viewModelScope.launch {
                delay(550L)
                executeGlobalAudioSearch(queryWithTags)
            }
        }
    }

    fun discoverGlobalSounds(customQuery: String? = null) {
        searchDebounceJob?.cancel()
        val term = (customQuery ?: _searchQuery.value).trim()
            .ifBlank {
                if (_selectedTags.value.isNotEmpty()) {
                    SleepAudioQualityFilter.buildOnlineQueryForTags(_selectedTags.value)
                } else if (_selectedCategory.value != "All" && _selectedCategory.value != "Favorites") {
                    _selectedCategory.value
                } else {
                    "slow sleep instrumental piano rain"
                }
            }
        searchDebounceJob = viewModelScope.launch {
            executeGlobalAudioSearch(term, explicitTrigger = true)
        }
    }

    private suspend fun executeGlobalAudioSearch(term: String, explicitTrigger: Boolean = false) {
        _isDiscoveringOnline.value = true
        _statusBannerMessage.value = null
        val fetched = repository.searchGlobalAudio(term)
        if (explicitTrigger || _searchQuery.value.isNotBlank() || _selectedTags.value.isNotEmpty()) {
            _searchAudioResults.value = fetched
        }
        _isDiscoveringOnline.value = false
        _statusBannerMessage.value = if (fetched.isNotEmpty()) {
            "Sleep-Safe Filter: ${fetched.size} soothing long-form & 24/7 sleep tracks"
        } else {
            "Showing soothing offline soundscapes (connect online for more sleep tracks)"
        }
    }

    fun clearStatusMessage() {
        _statusBannerMessage.value = null
    }

    fun selectVisualScene(scene: VisualScene) {
        _selectedVisualScene.value = scene
        _curatedBackdrops.value = CuratedVisualBackdrops.backdropsForScene(scene)
        _currentBackdropIndex.value = 0
    }

    fun toggleBreathingGuide() {
        val currentlyActive = _breathingGuideEnabled.value || _selectedVisualScene.value == VisualScene.BREATHING
        if (currentlyActive) {
            _breathingGuideEnabled.value = false
            if (_selectedVisualScene.value == VisualScene.BREATHING) {
                selectVisualScene(VisualScene.AUTO)
            }
        } else {
            _breathingGuideEnabled.value = true
        }
    }

    fun setBreathingGuideEnabled(enabled: Boolean) {
        _breathingGuideEnabled.value = enabled
    }

    fun setPhotoBackdropEnabled(enabled: Boolean) {
        _showPhotoBackdrop.value = enabled
    }

    fun togglePhotoBackdrop() {
        setPhotoBackdropEnabled(!_showPhotoBackdrop.value)
    }

    fun setVisualIntensity(value: Float) {
        _visualIntensity.value = value.coerceIn(0.15f, 1.0f)
    }

    fun setNightDimLevel(value: Float) {
        val clamped = value.coerceIn(0.0f, 0.9f)
        _nightDimLevel.value = clamped
        setNightBrightness((1.0f - clamped).coerceIn(0.15f, 1.0f))
    }

    fun setOledPureBlack(enabled: Boolean) {
        viewModelScope.launch {
            preferencesStore.setOledPureBlack(enabled)
        }
    }

    fun setAnimatedGradientEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesStore.setAnimatedGradientEnabled(enabled)
        }
    }

    fun setNightBrightness(brightness: Float) {
        val clamped = brightness.coerceIn(0.15f, 1.0f)
        _nightDimLevel.value = (1.0f - clamped).coerceIn(0.0f, 0.85f)
        viewModelScope.launch {
            preferencesStore.setNightBrightness(clamped)
        }
    }

    fun setWarmEyeCareTint(tint: Float) {
        val clamped = tint.coerceIn(0.0f, 0.65f)
        viewModelScope.launch {
            preferencesStore.setWarmEyeCareTint(clamped)
        }
    }

    fun setSleepGradientTheme(theme: SleepGradientTheme) {
        viewModelScope.launch {
            preferencesStore.setGradientTheme(theme)
        }
    }

    fun setSleepModeActive(active: Boolean) {
        _isSleepModeActive.value = active
    }

    fun cycleVisualBackdrop() {
        val list = _curatedBackdrops.value
        if (list.size > 1) {
            _currentBackdropIndex.value = (_currentBackdropIndex.value + 1) % list.size
        }
    }

    private suspend fun startConfiguredSound(sound: SoundEntity) {
        if (sound.source == "generated") {
            val file = repository.prepareSoundFile(sound)
            playerEngine.toggleSound(sound, file)
        } else if (!sound.previewUrl.isNullOrBlank()) {
            playerEngine.toggleRemoteStream(
                sound = sound,
                streamUrl = sound.previewUrl,
                loop = sound.source != "radiobrowser"
            )
        } else {
            val file = repository.prepareSoundFile(sound)
            playerEngine.toggleSound(sound, file)
        }
    }

    fun toggleSoundPlayback(sound: SoundEntity) {
        if (_loadingSoundIds.value.contains(sound.id)) return
        retriedCorruptSoundIds.remove(sound.id)
        if (activeMix.value.containsKey(sound.id)) {
            playerEngine.stopSound(sound.id)
            return
        }

        viewModelScope.launch {
            _loadingSoundIds.value = _loadingSoundIds.value + sound.id
            try {
                repository.saveSound(sound)
                startConfiguredSound(sound)
            } catch (_: Exception) {
                repository.invalidateCachedAudio(sound)
                _statusBannerMessage.value = "Could not play ${sound.displayName} — tap again to retry"
            } finally {
                _loadingSoundIds.value = _loadingSoundIds.value - sound.id
            }
        }
    }

    fun playQuickPreset(soundIds: List<String>) {
        mixLaunchJob?.cancel()
        mixLaunchJob = viewModelScope.launch {
            playerEngine.stopAll()
            soundIds.take(ExoPlayerMixer.MAX_CONCURRENT_SOUNDS).forEach { id ->
                val sound = allSounds.value.find { it.id == id } ?: repository.getSoundById(id)
                if (sound != null) {
                    runCatching { startConfiguredSound(sound) }
                }
            }
        }
    }

    fun updateSoundVolume(soundId: String, volume: Float) {
        playerEngine.setSoundVolume(soundId, volume)
    }

    fun stopSound(soundId: String) {
        playerEngine.stopSound(soundId)
    }

    fun stopAllPlayback() {
        mixLaunchJob?.cancel()
        playerEngine.stopAll()
    }

    fun toggleFavorite(sound: SoundEntity) {
        viewModelScope.launch {
            repository.toggleFavorite(sound)
        }
    }

    fun setSleepTimer(minutes: Int) {
        playerEngine.startSleepTimer(minutes)
    }

    fun cancelSleepTimer() {
        playerEngine.cancelSleepTimer()
    }

    fun saveCurrentMix(mixName: String) {
        val currentActive = activeMix.value.values.map { Pair(it.sound, it.volume) }
        if (currentActive.isNotEmpty()) {
            viewModelScope.launch {
                repository.saveCustomMix(mixName, currentActive)
            }
        }
    }

    fun playCustomMix(mix: CustomMix) {
        val ids = mix.soundIdsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val volumes = mix.volumesCsv.split(",").mapNotNull { it.toFloatOrNull() }

        mixLaunchJob?.cancel()
        mixLaunchJob = viewModelScope.launch {
            playerEngine.stopAll()
            ids.take(ExoPlayerMixer.MAX_CONCURRENT_SOUNDS).forEachIndexed { index, id ->
                val sound = allSounds.value.find { it.id == id } ?: repository.getSoundById(id)
                if (sound != null) {
                    val vol = volumes.getOrElse(index) { sound.defaultVolume }.coerceIn(0f, 1f)
                    val configured = sound.copy(defaultVolume = vol)
                    runCatching { startConfiguredSound(configured) }
                }
            }
        }
    }

    fun deleteCustomMix(mixId: Int) {
        viewModelScope.launch {
            repository.deleteCustomMix(mixId)
        }
    }

    fun clearUsageHistory() {
        viewModelScope.launch {
            repository.clearUsageHistory()
        }
    }

    fun clearCache() {
        mixLaunchJob?.cancel()
        searchDebounceJob?.cancel()
        viewModelScope.launch {
            playerEngine.stopAll()
            retriedCorruptSoundIds.clear()
            _searchAudioResults.value = emptyList()
            repository.clearCache()
            repository.initializeCatalog()
        }
    }

    override fun onCleared() {
        val now = System.currentTimeMillis()
        val pending = activeSessionStarts.values.toList()
        activeSessionStarts.clear()
        if (pending.isNotEmpty()) {
            val ioScope = CoroutineScope(Dispatchers.IO)
            ioScope.launch {
                pending.forEach { meta ->
                    val durationSec = ((now - meta.startedAtMillis) / 1000L).coerceAtLeast(0L)
                    if (durationSec >= MIN_LOGGED_SESSION_SECONDS) {
                        repository.recordUsageSession(
                            UsageSession(
                                soundId = meta.soundId,
                                soundName = meta.soundName,
                                category = meta.category,
                                startedAtMillis = meta.startedAtMillis,
                                durationSeconds = durationSec,
                                completedWithTimer = false
                            )
                        )
                    }
                }
            }
        }
        super.onCleared()
        if (synthCreated) {
            noiseSynthesizer.release()
        }
        playerEngine.release()
    }
}
