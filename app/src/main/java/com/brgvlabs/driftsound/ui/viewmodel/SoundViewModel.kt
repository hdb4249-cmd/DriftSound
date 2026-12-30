package com.brgvlabs.driftsound.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.brgvlabs.driftsound.R
import com.brgvlabs.driftsound.ads.StudioPassPolicy
import com.brgvlabs.driftsound.data.db.AppDatabase
import com.brgvlabs.driftsound.data.model.CustomMix
import com.brgvlabs.driftsound.data.model.SoundEntity
import com.brgvlabs.driftsound.data.model.SynthPreset
import com.brgvlabs.driftsound.data.model.UsageSession
import com.brgvlabs.driftsound.data.preferences.MAX_WARM_EYE_CARE_TINT
import com.brgvlabs.driftsound.data.preferences.SleepAppearanceSettings
import com.brgvlabs.driftsound.data.preferences.SleepGradientTheme
import com.brgvlabs.driftsound.data.preferences.SleepPreferencesStore
import com.brgvlabs.driftsound.data.repository.SleepAudioQualityFilter
import com.brgvlabs.driftsound.data.repository.SoundRepository
import com.brgvlabs.driftsound.data.repository.SoundRepositoryImpl
import com.brgvlabs.driftsound.dsp.SynthNoiseColor
import com.brgvlabs.driftsound.playback.ActiveSoundState
import com.brgvlabs.driftsound.playback.ExoPlayerMixer
import com.brgvlabs.driftsound.playback.PlaybackSessionManager
import com.brgvlabs.driftsound.playback.SoundPlayerEngine
import com.brgvlabs.driftsound.ui.components.CuratedVisualBackdrop
import com.brgvlabs.driftsound.ui.components.CuratedVisualBackdrops
import com.brgvlabs.driftsound.ui.components.VisualScene
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

typealias SynthUiState = com.brgvlabs.driftsound.playback.SynthUiState

@OptIn(ExperimentalCoroutinesApi::class)
class SoundViewModel(application: Application) : AndroidViewModel(application) {

    private val soundDao = AppDatabase.getInstance(application).soundDao()
    val repository: SoundRepository = SoundRepositoryImpl(application, soundDao)
    private val preferencesStore = SleepPreferencesStore(application)
    private val sessionManager = PlaybackSessionManager.getInstance(application)
    val playerEngine: SoundPlayerEngine = sessionManager.playerEngine
    private val retriedCorruptSoundIds = mutableSetOf<String>()

    val allCategories = listOf(
        "All",
        "Favorites",
        "Instrumental",
        "Sleep Music",
        "Live Radio",
        "Rain",
        "Water",
        "Ocean",
        "Thunder",
        "Forest",
        "Campfire",
        "Night Crickets",
        "Ambient",
        "Binaural",
        "White Noise",
        "Pink Noise",
        "Brown Noise",
        "Fan",
        "City Ambience",
        "Train"
    )

    private val _selectedCategory = MutableStateFlow("All")
    val selectedCategory: StateFlow<String> = _selectedCategory.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedTags = MutableStateFlow<Set<String>>(emptySet())
    val selectedTags: StateFlow<Set<String>> = _selectedTags.asStateFlow()

    private val loadingLock = Any()
    private val loadingRefCounts = HashMap<String, Int>()
    private val _loadingSoundIds = MutableStateFlow<Set<String>>(emptySet())
    val loadingSoundIds: StateFlow<Set<String>> = _loadingSoundIds.asStateFlow()

    private val _isDiscoveringOnline = MutableStateFlow(false)
    val isDiscoveringOnline: StateFlow<Boolean> = _isDiscoveringOnline.asStateFlow()

    private val _statusBannerMessage = MutableStateFlow<String?>(null)
    val statusBannerMessage: StateFlow<String?> = _statusBannerMessage.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private val _selectedVisualScene = MutableStateFlow(VisualScene.AUTO)
    val selectedVisualScene: StateFlow<VisualScene> = _selectedVisualScene.asStateFlow()

    private val _visualIntensity = MutableStateFlow(0.85f)
    val visualIntensity: StateFlow<Float> = _visualIntensity.asStateFlow()

    private val _breathingGuideEnabled = MutableStateFlow(false)
    val breathingGuideEnabled: StateFlow<Boolean> = _breathingGuideEnabled.asStateFlow()

    private val _showPhotoBackdrop = MutableStateFlow(false)
    val showPhotoBackdrop: StateFlow<Boolean> = _showPhotoBackdrop.asStateFlow()

    private val _curatedBackdrops = MutableStateFlow(CuratedVisualBackdrops.backdropsForScene(VisualScene.AUTO))
    val curatedBackdrops: StateFlow<List<CuratedVisualBackdrop>> = _curatedBackdrops.asStateFlow()

    private val _currentBackdropIndex = MutableStateFlow(0)
    val currentBackdropIndex: StateFlow<Int> = _currentBackdropIndex.asStateFlow()

    val synthState: StateFlow<SynthUiState> = sessionManager.synthState

    private val _isSleepModeActive = MutableStateFlow(false)
    val isSleepModeActive: StateFlow<Boolean> = _isSleepModeActive.asStateFlow()

    private val _showSplash = MutableStateFlow(true)
    val showSplash: StateFlow<Boolean> = _showSplash.asStateFlow()

    fun markSplashFinished() {
        _showSplash.value = false
    }

    fun skipSplash() {
        _showSplash.value = false
    }

    fun shouldShowSplashForLaunch(fromNotification: Boolean, isStateRestored: Boolean): Boolean {
        return com.brgvlabs.driftsound.ui.components.shouldShowSplashForLaunch(
            fromNotification = fromNotification,
            isStateRestored = isStateRestored
        )
    }

    private val _pendingBrightness = MutableStateFlow<Float?>(null)
    private val _pendingWarmTint = MutableStateFlow<Float?>(null)
    private val _pendingVisualIntensity = MutableStateFlow<Float?>(null)

    val appearanceSettings: StateFlow<SleepAppearanceSettings> = combine(
        preferencesStore.settingsFlow,
        _pendingBrightness,
        _pendingWarmTint,
        _pendingVisualIntensity
    ) { base, brightnessOverride, warmOverride, intensityOverride ->
        base.copy(
            nightBrightness = brightnessOverride ?: base.nightBrightness,
            warmEyeCareTint = warmOverride ?: base.warmEyeCareTint,
            visualIntensity = intensityOverride ?: base.visualIntensity
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SleepAppearanceSettings()
    )

    private val _studioPassUntilMillis = MutableStateFlow(0L)
    private val _studioPassNowMillis = MutableStateFlow(System.currentTimeMillis())

    val studioPassRemainingMillis: StateFlow<Long> = combine(
        _studioPassUntilMillis,
        _studioPassNowMillis
    ) { untilMillis, nowMillis ->
        StudioPassPolicy.remainingStudioPassMillis(untilMillis, nowMillis)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = 0L
    )

    val isStudioPassActive: StateFlow<Boolean> = combine(
        _studioPassUntilMillis,
        _studioPassNowMillis
    ) { untilMillis, nowMillis ->
        StudioPassPolicy.isStudioPassActive(untilMillis, nowMillis)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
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
    private var startupPrewarmJob: Job? = null
    private var brightnessPersistJob: Job? = null
    private var warmTintPersistJob: Job? = null
    private var visualIntensityPersistJob: Job? = null
    private var masterVolumePersistJob: Job? = null
    private val activeCacheJobs = ConcurrentHashMap<String, Job>()
    private val activeToggleJobs = ConcurrentHashMap<String, Job>()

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
            val matchesQueryAndTags: (SoundEntity) -> Boolean = { sound ->
                val matchesQuery = trimmedQuery.isBlank() ||
                    sound.displayName.contains(trimmedQuery, ignoreCase = true) ||
                    sound.category.contains(trimmedQuery, ignoreCase = true) ||
                    sound.license.contains(trimmedQuery, ignoreCase = true) ||
                    (sound.attributionText?.contains(trimmedQuery, ignoreCase = true) == true)
                val matchesTags = SleepAudioQualityFilter.matchesAnyTag(sound, activeTags)
                matchesQuery && matchesTags
            }
            val localMatches = localSounds.filter(matchesQueryAndTags)
            val syncedRemote = remoteSearchResults
                .map { remote -> localById[remote.id] ?: remote }
                .filter(matchesQueryAndTags)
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

    val remoteSearchResultCount: StateFlow<Int> = combine(
        _searchAudioResults,
        filteredSounds
    ) { remoteResults, visibleSounds ->
        if (remoteResults.isEmpty()) {
            0
        } else {
            val remoteIds = remoteResults.asSequence().map { it.id }.toHashSet()
            visibleSounds.count { it.id in remoteIds }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = 0
    )

    val activeMix: StateFlow<Map<String, ActiveSoundState>> = playerEngine.activeMixState
    val isPlaying: StateFlow<Boolean> = playerEngine.isPlaying
    val isPaused: StateFlow<Boolean> = playerEngine.isPaused
    val isTransientlyPaused: StateFlow<Boolean> = playerEngine.isTransientlyPaused
    val userMasterVolume: StateFlow<Float> = playerEngine.userMasterVolume
    val timerRemainingSeconds: StateFlow<Long> = playerEngine.remainingTimerSeconds

    val customMixes: StateFlow<List<CustomMix>> = repository.getAllCustomMixes()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _weekWindowStartMillis = MutableStateFlow(computeWeekWindowStartMillis())
    val weekWindowStartMillis: StateFlow<Long> = _weekWindowStartMillis.asStateFlow()

    val weeklyUsageSessions: StateFlow<List<UsageSession>> = _weekWindowStartMillis
        .flatMapLatest { startMillis -> repository.getUsageSessionsSince(startMillis) }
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

    @Volatile
    private var masterVolumeHydrated = false

    @Volatile
    private var waveLfoHydrated = false

    init {
        viewModelScope.launch {
            preferencesStore.settingsFlow.collect { settings ->
                val scene = runCatching { VisualScene.valueOf(settings.visualSceneName) }
                    .getOrDefault(VisualScene.AUTO)
                if (_selectedVisualScene.value != scene) {
                    _selectedVisualScene.value = scene
                    _curatedBackdrops.value = CuratedVisualBackdrops.backdropsForScene(scene)
                    _currentBackdropIndex.value = 0
                }
                if (_pendingVisualIntensity.value == null) {
                    _visualIntensity.value = settings.visualIntensity
                }
                _breathingGuideEnabled.value = settings.breathingGuideEnabled
                _showPhotoBackdrop.value = settings.showPhotoBackdrop
                playerEngine.setTimerFadeOutSeconds(settings.timerFadeOutSeconds)
                playerEngine.setPauseTimerWhenAudioPaused(settings.pauseTimerWhenAudioPaused)
                if (!masterVolumeHydrated) {
                    masterVolumeHydrated = true
                    playerEngine.setMasterVolume(settings.userMasterVolume)
                }
                if (!waveLfoHydrated) {
                    waveLfoHydrated = true
                    sessionManager.setSynthWaveLfoEnabled(settings.synthWaveLfoEnabled)
                }
            }
        }

        viewModelScope.launch {
            preferencesStore.studioPassUntilMillisFlow.collect { untilMillis ->
                _studioPassUntilMillis.value = untilMillis
                _studioPassNowMillis.value = System.currentTimeMillis()
            }
        }

        viewModelScope.launch {
            while (currentCoroutineContext().isActive) {
                delay(30_000L)
                _studioPassNowMillis.value = System.currentTimeMillis()
            }
        }

        viewModelScope.launch {
            sessionManager.sleepTimerFinishedEvents.collect {
                _isSleepModeActive.value = false
            }
        }

        viewModelScope.launch {
            sessionManager.playbackErrorEvents.collect { failedSound ->
                try {
                    repository.invalidateCachedAudio(failedSound)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }

                if (failedSound.source == "generated" && retriedCorruptSoundIds.add(failedSound.id)) {
                    val recovered = try {
                        val freshFile = repository.prepareSoundFile(failedSound.copy(localFilePath = null))
                        playerEngine.toggleSound(
                            failedSound.copy(localFilePath = freshFile.absolutePath),
                            freshFile
                        )
                        true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                    if (recovered) {
                        _snackbarEvents.tryEmit(
                            getApplication<Application>().getString(
                                R.string.status_audio_refreshed,
                                failedSound.displayName
                            )
                        )
                        return@collect
                    }
                }

                _snackbarEvents.tryEmit(
                    if (failedSound.source == "generated") {
                        getApplication<Application>().getString(
                            R.string.status_could_not_play,
                            failedSound.displayName
                        )
                    } else {
                        getApplication<Application>().getString(
                            R.string.status_stream_unavailable,
                            failedSound.displayName
                        )
                    }
                )
            }
        }

        startupPrewarmJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                repository.initializeCatalog()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep app usable even if initial catalog seeding encounters a transient IO error
            }
            // Defer remote suggestion warm-up until after first frames settle, and skip if already cached
            try {
                if (!repository.hasRemoteSuggestions()) {
                    delay(2500L)
                    repository.fetchCuratedSuggestions()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Remote suggestion warm-up is best-effort
            }
            // Silently pre-warm the top 2 starter tracks so first tap plays instantaneously
            try {
                delay(4000L)
                listOf("inst_slow_piano", "ambient_gentle_rain").forEach { starterId ->
                    val starter = repository.getSoundById(starterId)
                    if (starter != null && starter.source == "generated") {
                        repository.prepareSoundFile(starter)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Background pre-warm is best-effort
            }
        }
    }

    private fun computeWeekWindowStartMillis(): Long {
        return Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, -6)
        }.timeInMillis
    }

    fun refreshStatsWindow() {
        val currentStart = computeWeekWindowStartMillis()
        if (_weekWindowStartMillis.value != currentStart) {
            _weekWindowStartMillis.value = currentStart
        }
    }

    // --- Custom DSP Noise Synthesizer Controls ---

    fun toggleSynthPlayback() = sessionManager.toggleSynthPlayback()

    fun setSynthNoiseColor(color: SynthNoiseColor) = sessionManager.setSynthNoiseColor(color)

    fun setSynthHighPassHz(hz: Float) = sessionManager.setSynthHighPassHz(hz)

    fun setSynthLowPassHz(hz: Float) = sessionManager.setSynthLowPassHz(hz)

    fun commitSynthNotificationUpdate() = sessionManager.commitSynthNotificationUpdate()

    fun setSynthVolume(volume: Float) = sessionManager.setSynthVolume(volume)

    fun setSynthWaveLfoEnabled(enabled: Boolean) {
        waveLfoHydrated = true
        sessionManager.setSynthWaveLfoEnabled(enabled)
        viewModelScope.launch {
            preferencesStore.setSynthWaveLfoEnabled(enabled)
        }
    }

    fun applySynthFrequencyProfile(
        color: SynthNoiseColor,
        hpfHz: Float,
        lpfHz: Float,
        autoStart: Boolean = true
    ) = sessionManager.applySynthFrequencyProfile(color, hpfHz, lpfHz, autoStart)

    fun saveCustomSynthPreset(name: String) {
        val s = synthState.value
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            try {
                repository.saveSynthPreset(
                    SynthPreset(
                        name = trimmed,
                        noiseColor = s.noiseColor.name,
                        highPassHz = s.highPassHz,
                        lowPassHz = s.lowPassHz,
                        volume = s.volume,
                        waveLfoEnabled = s.waveLfoEnabled
                    )
                )
                _snackbarEvents.tryEmit(
                    getApplication<Application>().getString(R.string.snackbar_preset_saved, trimmed)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _snackbarEvents.tryEmit(
                    getApplication<Application>().getString(R.string.snackbar_preset_save_failed)
                )
            }
        }
    }

    fun applyCustomSynthPreset(preset: SynthPreset) {
        val color = runCatching { SynthNoiseColor.valueOf(preset.noiseColor) }
            .getOrDefault(SynthNoiseColor.PINK)
        val safeVolume = if (preset.volume.isFinite()) preset.volume else 0.75f
        val safeHpf = if (preset.highPassHz.isFinite()) preset.highPassHz else 60f
        val safeLpf = if (preset.lowPassHz.isFinite()) preset.lowPassHz else 2800f
        setSynthVolume(safeVolume)
        setSynthWaveLfoEnabled(preset.waveLfoEnabled)
        applySynthFrequencyProfile(
            color = color,
            hpfHz = safeHpf,
            lpfHz = safeLpf,
            autoStart = true
        )
    }

    fun deleteCustomSynthPreset(presetId: Int) {
        viewModelScope.launch {
            repository.deleteSynthPreset(presetId)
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
        val trimmedQuery = _searchQuery.value.trim()
        if (next.isEmpty() && trimmedQuery.length < 2) {
            _searchAudioResults.value = emptyList()
            _isDiscoveringOnline.value = false
            _statusBannerMessage.value = null
            return
        }

        if (next.isNotEmpty()) {
            val effectiveQuery = trimmedQuery.takeIf { it.length >= 2 }.orEmpty()
            val combinedQuery = listOf(
                effectiveQuery,
                SleepAudioQualityFilter.buildOnlineQueryForTags(next)
            ).filter { it.isNotBlank() }.joinToString(" ")
            searchDebounceJob = viewModelScope.launch {
                delay(420L)
                executeGlobalAudioSearch(combinedQuery)
            }
        } else if (trimmedQuery.length >= 2) {
            searchDebounceJob = viewModelScope.launch {
                delay(320L)
                executeGlobalAudioSearch(trimmedQuery)
            }
        }
    }

    fun clearSearchTags() {
        _selectedTags.value = emptySet()
        searchDebounceJob?.cancel()
        val trimmedQuery = _searchQuery.value.trim()
        if (trimmedQuery.length < 2) {
            _searchAudioResults.value = emptyList()
            _isDiscoveringOnline.value = false
            _statusBannerMessage.value = null
        } else {
            searchDebounceJob = viewModelScope.launch {
                delay(280L)
                executeGlobalAudioSearch(trimmedQuery)
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
        searchDebounceJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _searchAudioResults.value = emptyList()
            _isDiscoveringOnline.value = false
            _statusBannerMessage.value = null
            if (_selectedTags.value.isNotEmpty()) {
                val tagQuery = SleepAudioQualityFilter.buildOnlineQueryForTags(_selectedTags.value)
                searchDebounceJob = viewModelScope.launch {
                    delay(420L)
                    executeGlobalAudioSearch(tagQuery)
                }
            }
            return
        }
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

    fun clearRemoteSearchResults() {
        searchDebounceJob?.cancel()
        _searchAudioResults.value = emptyList()
        _isDiscoveringOnline.value = false
        _statusBannerMessage.value = null
    }

    private suspend fun executeGlobalAudioSearch(term: String, explicitTrigger: Boolean = false) {
        _isDiscoveringOnline.value = true
        _statusBannerMessage.value = null
        val result = try {
            repository.searchGlobalAudioWithStatus(term)
        } catch (e: CancellationException) {
            throw e
        }
        if (!currentCoroutineContext().isActive) return
        if (explicitTrigger || _searchQuery.value.isNotBlank() || _selectedTags.value.isNotEmpty()) {
            _searchAudioResults.value = result.sounds
        }
        _isDiscoveringOnline.value = false
        _statusBannerMessage.value = when {
            result.sounds.isNotEmpty() -> getApplication<Application>().resources.getQuantityString(
                R.plurals.status_sleep_safe_results,
                result.sounds.size,
                result.sounds.size
            )
            result.hadNetworkFailure -> getApplication<Application>().getString(
                R.string.status_offline_fallback
            )
            else -> getApplication<Application>().getString(
                R.string.status_search_no_matches
            )
        }
    }

    fun clearStatusMessage() {
        _statusBannerMessage.value = null
    }

    fun selectVisualScene(scene: VisualScene) {
        _selectedVisualScene.value = scene
        _curatedBackdrops.value = CuratedVisualBackdrops.backdropsForScene(scene)
        _currentBackdropIndex.value = 0
        viewModelScope.launch {
            preferencesStore.setVisualSceneName(scene.name)
        }
    }

    fun toggleBreathingGuide() {
        val currentlyActive = _breathingGuideEnabled.value || _selectedVisualScene.value == VisualScene.BREATHING
        if (currentlyActive) {
            setBreathingGuideEnabled(false)
            if (_selectedVisualScene.value == VisualScene.BREATHING) {
                selectVisualScene(VisualScene.AUTO)
            }
        } else {
            setBreathingGuideEnabled(true)
        }
    }

    fun setBreathingGuideEnabled(enabled: Boolean) {
        _breathingGuideEnabled.value = enabled
        viewModelScope.launch {
            preferencesStore.setBreathingGuideEnabled(enabled)
        }
    }

    fun setPhotoBackdropEnabled(enabled: Boolean) {
        _showPhotoBackdrop.value = enabled
        viewModelScope.launch {
            preferencesStore.setShowPhotoBackdrop(enabled)
        }
    }

    fun togglePhotoBackdrop() {
        setPhotoBackdropEnabled(!_showPhotoBackdrop.value)
    }

    fun setVisualIntensity(value: Float) {
        if (!value.isFinite()) return
        val clamped = value.coerceIn(0.15f, 1.0f)
        _visualIntensity.value = clamped
        _pendingVisualIntensity.value = clamped
        visualIntensityPersistJob?.cancel()
        visualIntensityPersistJob = viewModelScope.launch {
            delay(180L)
            preferencesStore.setVisualIntensity(clamped)
            if (_pendingVisualIntensity.value == clamped) {
                _pendingVisualIntensity.value = null
            }
        }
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
        if (!brightness.isFinite()) return
        val clamped = brightness.coerceIn(0.15f, 1.0f)
        _pendingBrightness.value = clamped
        brightnessPersistJob?.cancel()
        brightnessPersistJob = viewModelScope.launch {
            delay(180L)
            preferencesStore.setNightBrightness(clamped)
            if (_pendingBrightness.value == clamped) {
                _pendingBrightness.value = null
            }
        }
    }

    fun setWarmEyeCareTint(tint: Float) {
        if (!tint.isFinite()) return
        val clamped = tint.coerceIn(0.0f, MAX_WARM_EYE_CARE_TINT)
        _pendingWarmTint.value = clamped
        warmTintPersistJob?.cancel()
        warmTintPersistJob = viewModelScope.launch {
            delay(180L)
            preferencesStore.setWarmEyeCareTint(clamped)
            if (_pendingWarmTint.value == clamped) {
                _pendingWarmTint.value = null
            }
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

    suspend fun shouldPromptForNotificationPermission(): Boolean {
        return !preferencesStore.hasShownNotificationPrompt()
    }

    fun markNotificationPromptShown() {
        viewModelScope.launch {
            preferencesStore.markNotificationPromptShown()
        }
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
            playerEngine.toggleSound(sound.copy(localFilePath = file.absolutePath), file)
            return
        }

        if (sound.source != "radiobrowser") {
            val cached = repository.getValidCachedFile(sound)
            if (cached != null) {
                playerEngine.toggleSound(sound.copy(localFilePath = cached.absolutePath), cached)
                return
            }
        }

        if (!sound.previewUrl.isNullOrBlank()) {
            playerEngine.toggleRemoteStream(
                sound = sound,
                streamUrl = sound.previewUrl,
                loop = sound.source != "radiobrowser"
            )
            // Cache non-radio remote tracks in the background so subsequent plays are instant & offline-ready
            if (sound.source != "radiobrowser" && activeCacheJobs[sound.id]?.isActive != true) {
                val job = viewModelScope.launch(Dispatchers.IO) {
                    try {
                        repository.cacheRemoteAudioIfMissing(sound)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
                activeCacheJobs[sound.id] = job
                job.invokeOnCompletion {
                    activeCacheJobs.remove(sound.id, job)
                }
            }
        } else {
            val file = repository.prepareSoundFile(sound)
            playerEngine.toggleSound(sound.copy(localFilePath = file.absolutePath), file)
        }
    }

    fun toggleSoundPlayback(sound: SoundEntity) {
        if (_loadingSoundIds.value.contains(sound.id)) return
        retriedCorruptSoundIds.remove(sound.id)
        if (activeMix.value.containsKey(sound.id)) {
            activeToggleJobs.remove(sound.id)?.cancel()
            playerEngine.stopSound(sound.id)
            return
        }

        val job = viewModelScope.launch {
            beginLoading(listOf(sound.id))
            try {
                repository.saveSound(sound)
                startConfiguredSound(sound)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                repository.invalidateCachedAudio(sound)
                _snackbarEvents.tryEmit(
                    getApplication<Application>().getString(
                        R.string.status_could_not_play,
                        sound.displayName
                    )
                )
            } finally {
                endLoading(listOf(sound.id))
            }
        }
        activeToggleJobs[sound.id] = job
        job.invokeOnCompletion {
            activeToggleJobs.remove(sound.id, job)
        }
    }

    private fun beginLoading(ids: Collection<String>) {
        if (ids.isEmpty()) return
        synchronized(loadingLock) {
            ids.forEach { id -> loadingRefCounts[id] = (loadingRefCounts[id] ?: 0) + 1 }
            _loadingSoundIds.value = loadingRefCounts.keys.toSet()
        }
    }

    private fun endLoading(ids: Collection<String>) {
        if (ids.isEmpty()) return
        synchronized(loadingLock) {
            ids.forEach { id ->
                val next = (loadingRefCounts[id] ?: 0) - 1
                if (next <= 0) loadingRefCounts.remove(id) else loadingRefCounts[id] = next
            }
            _loadingSoundIds.value = loadingRefCounts.keys.toSet()
        }
    }

    private fun cancelActiveToggleJobs() {
        activeToggleJobs.values.forEach { it.cancel() }
        activeToggleJobs.clear()
    }

    fun playQuickPreset(soundIds: List<String>) {
        playQuickPresetWithVolumes(soundIds.map { it to null })
    }

    private sealed class PreparedMixTrack {
        data class Local(val sound: SoundEntity, val file: java.io.File) : PreparedMixTrack()
        data class Remote(val sound: SoundEntity, val url: String, val loop: Boolean) : PreparedMixTrack()
    }

    private suspend fun prepareAndStartMixSounds(found: List<SoundEntity>, missingCount: Int) {
        var loadedCount = 0
        var failedCount = missingCount

        playerEngine.clearTracksForMixSwitch()
        val pendingIds = found.map { it.id }.toMutableSet()
        beginLoading(pendingIds)
        val preparedTracks: List<PreparedMixTrack?> = try {
            coroutineScope {
                found.map { sound ->
                    async(Dispatchers.IO) {
                        val prepared = try {
                            when {
                                sound.source == "generated" -> {
                                    val file = repository.prepareSoundFile(sound)
                                    PreparedMixTrack.Local(sound.copy(localFilePath = file.absolutePath), file)
                                }
                                sound.source != "radiobrowser" -> {
                                    val cached = repository.getValidCachedFile(sound)
                                    when {
                                        cached != null -> PreparedMixTrack.Local(
                                            sound.copy(localFilePath = cached.absolutePath),
                                            cached
                                        )
                                        !sound.previewUrl.isNullOrBlank() -> PreparedMixTrack.Remote(
                                            sound = sound,
                                            url = sound.previewUrl,
                                            loop = true
                                        )
                                        else -> {
                                            val file = repository.prepareSoundFile(sound)
                                            PreparedMixTrack.Local(sound.copy(localFilePath = file.absolutePath), file)
                                        }
                                    }
                                }
                                !sound.previewUrl.isNullOrBlank() -> PreparedMixTrack.Remote(
                                    sound = sound,
                                    url = sound.previewUrl,
                                    loop = false
                                )
                                else -> {
                                    val file = repository.prepareSoundFile(sound)
                                    PreparedMixTrack.Local(sound.copy(localFilePath = file.absolutePath), file)
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        val removed = synchronized(pendingIds) { pendingIds.remove(sound.id) }
                        if (removed) {
                            endLoading(listOf(sound.id))
                        }
                        prepared
                    }
                }.awaitAll()
            }
        } finally {
            val remaining = synchronized(pendingIds) {
                val copy = pendingIds.toList()
                pendingIds.clear()
                copy
            }
            if (remaining.isNotEmpty()) {
                endLoading(remaining)
            }
        }

        preparedTracks.forEach { track ->
            if (track == null) {
                failedCount++
                return@forEach
            }
            try {
                when (track) {
                    is PreparedMixTrack.Local -> playerEngine.toggleSound(track.sound, track.file)
                    is PreparedMixTrack.Remote -> {
                        playerEngine.toggleRemoteStream(track.sound, track.url, loop = track.loop)
                        if (track.sound.source != "radiobrowser" && activeCacheJobs[track.sound.id]?.isActive != true) {
                            val cacheJob = viewModelScope.launch(Dispatchers.IO) {
                                try {
                                    repository.cacheRemoteAudioIfMissing(track.sound)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                }
                            }
                            activeCacheJobs[track.sound.id] = cacheJob
                            cacheJob.invokeOnCompletion {
                                activeCacheJobs.remove(track.sound.id, cacheJob)
                            }
                        }
                    }
                }
                loadedCount++
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failedCount++
            }
        }

        if (loadedCount == 0 && playerEngine.activeMixState.value.isEmpty() && !synthState.value.isPlaying) {
            playerEngine.stopAll()
        }
        emitMixLoadOutcome(loadedCount, failedCount)
    }

    fun playQuickPresetWithVolumes(tracks: List<Pair<String, Float?>>) {
        mixLaunchJob?.cancel()
        cancelActiveToggleJobs()
        val targetEntries = tracks
            .distinctBy { it.first }
            .take(ExoPlayerMixer.MAX_CONCURRENT_SOUNDS)
        mixLaunchJob = viewModelScope.launch {
            val resolved = targetEntries.map { (id, vol) ->
                val sound = allSounds.value.find { it.id == id } ?: repository.getSoundById(id)
                sound?.let {
                    if (vol != null && vol.isFinite()) {
                        it.copy(defaultVolume = vol.coerceIn(0f, 1f))
                    } else {
                        it
                    }
                }
            }
            val found = resolved.filterNotNull()
            if (found.isEmpty()) {
                _snackbarEvents.tryEmit(
                    getApplication<Application>().getString(R.string.snackbar_mix_load_failed)
                )
                return@launch
            }
            prepareAndStartMixSounds(found = found, missingCount = resolved.size - found.size)
        }
    }

    private fun emitMixLoadOutcome(loadedCount: Int, failedCount: Int) {
        if (failedCount <= 0) return
        val message = if (loadedCount == 0) {
            getApplication<Application>().getString(R.string.snackbar_mix_load_failed)
        } else {
            getApplication<Application>().resources.getQuantityString(
                R.plurals.snackbar_mix_partial_load,
                loadedCount,
                loadedCount,
                failedCount
            )
        }
        _snackbarEvents.tryEmit(message)
    }

    fun updateSoundVolume(soundId: String, volume: Float) {
        playerEngine.setSoundVolume(soundId, volume)
    }

    fun setMasterVolume(volume: Float) {
        if (!volume.isFinite()) return
        val clamped = volume.coerceIn(0.0f, 1.0f)
        masterVolumeHydrated = true
        playerEngine.setMasterVolume(clamped)
        masterVolumePersistJob?.cancel()
        masterVolumePersistJob = viewModelScope.launch {
            delay(180L)
            preferencesStore.setUserMasterVolume(clamped)
        }
    }

    fun togglePauseResume() {
        if (isPaused.value) {
            playerEngine.resumeAll()
        } else {
            playerEngine.pauseAll()
        }
    }

    fun stopSound(soundId: String) {
        activeToggleJobs.remove(soundId)?.cancel()
        playerEngine.stopSound(soundId)
    }

    fun stopAllPlayback() {
        mixLaunchJob?.cancel()
        cancelActiveToggleJobs()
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

    fun extendSleepTimer(additionalMinutes: Int = 15) {
        playerEngine.extendSleepTimer(additionalMinutes)
    }

    fun setTimerFadeOutSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(15, 120)
        playerEngine.setTimerFadeOutSeconds(clamped)
        viewModelScope.launch {
            preferencesStore.setTimerFadeOutSeconds(clamped)
        }
    }

    fun setPauseTimerWhenAudioPaused(enabled: Boolean) {
        playerEngine.setPauseTimerWhenAudioPaused(enabled)
        viewModelScope.launch {
            preferencesStore.setPauseTimerWhenAudioPaused(enabled)
        }
    }

    fun cancelSleepTimer() {
        playerEngine.cancelSleepTimer()
    }

    fun grantStudioPass24Hours() {
        val now = System.currentTimeMillis()
        val grantedUntil = StudioPassPolicy.computeGrantedPassUntil(now)
        _studioPassUntilMillis.value = grantedUntil
        _studioPassNowMillis.value = now
        viewModelScope.launch {
            preferencesStore.grantStudioPass24Hours(now)
        }
    }

    fun refreshStudioPassState() {
        _studioPassNowMillis.value = System.currentTimeMillis()
    }

    fun saveCurrentMix(mixName: String) {
        val trimmed = mixName.trim()
        val currentActive = activeMix.value.values.map { Pair(it.sound, it.volume) }
        if (trimmed.isNotEmpty() && currentActive.isNotEmpty()) {
            viewModelScope.launch {
                try {
                    repository.saveCustomMix(trimmed, currentActive)
                    _snackbarEvents.tryEmit(
                        getApplication<Application>().getString(R.string.snackbar_mix_saved, trimmed)
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    _snackbarEvents.tryEmit(
                        getApplication<Application>().getString(R.string.snackbar_mix_save_failed)
                    )
                }
            }
        }
    }

    fun playCustomMix(mix: CustomMix) {
        val rawIds = SoundRepositoryImpl.decodeCustomMixIds(mix.soundIdsCsv)
        val rawVolumes = mix.volumesCsv.split(",").map { it.trim().toFloatOrNull() }
        val entries = rawIds
            .mapIndexed { index, id -> id to rawVolumes.getOrNull(index) }
            .distinctBy { it.first }
            .take(ExoPlayerMixer.MAX_CONCURRENT_SOUNDS)

        mixLaunchJob?.cancel()
        cancelActiveToggleJobs()
        mixLaunchJob = viewModelScope.launch {
            val resolved = entries.map { (id, parsedVol) ->
                val sound = allSounds.value.find { it.id == id } ?: repository.getSoundById(id)
                sound to parsedVol
            }
            val found = resolved.mapNotNull { (sound, parsedVol) ->
                sound?.let {
                    val fallbackVol = it.defaultVolume.takeIf { v -> v.isFinite() } ?: 0.8f
                    val vol = (parsedVol?.takeIf { v -> v.isFinite() } ?: fallbackVol).coerceIn(0f, 1f)
                    it.copy(defaultVolume = vol)
                }
            }
            if (found.isEmpty()) {
                _snackbarEvents.tryEmit(
                    getApplication<Application>().getString(R.string.snackbar_mix_load_failed)
                )
                return@launch
            }
            prepareAndStartMixSounds(found = found, missingCount = resolved.size - found.size)
        }
    }

    fun deleteCustomMix(mixId: Int) {
        viewModelScope.launch {
            repository.deleteCustomMix(mixId)
        }
    }

    fun clearUsageHistory() {
        viewModelScope.launch {
            sessionManager.resetActiveSessionCheckpoints()
            repository.clearUsageHistory()
        }
    }

    fun clearCache(onComplete: ((Boolean) -> Unit)? = null) {
        startupPrewarmJob?.cancel()
        startupPrewarmJob = null
        mixLaunchJob?.cancel()
        searchDebounceJob?.cancel()
        cancelActiveToggleJobs()
        activeCacheJobs.values.forEach { it.cancel() }
        activeCacheJobs.clear()
        _isDiscoveringOnline.value = false
        _statusBannerMessage.value = null
        viewModelScope.launch {
            var succeeded = false
            try {
                playerEngine.stopAll()
                retriedCorruptSoundIds.clear()
                _searchAudioResults.value = emptyList()
                repository.clearCache()
                repository.initializeCatalog()
                succeeded = true
            } catch (_: Exception) {
                _snackbarEvents.tryEmit(
                    getApplication<Application>().getString(R.string.status_cache_reset_error)
                )
            } finally {
                onComplete?.invoke(succeeded)
            }
        }
    }

    override fun onCleared() {
        // Playback engine, synth, sleep timer, and session persistence are owned by PlaybackSessionManager
        // so background sleep audio continues smoothly even if the Activity/ViewModel is destroyed.
        super.onCleared()
    }
}
