package com.brgvlabs.driftsound.data.repository

import android.content.Context
import com.brgvlabs.driftsound.data.dao.SoundDao
import com.brgvlabs.driftsound.data.model.CustomMix
import com.brgvlabs.driftsound.data.model.SoundEntity
import com.brgvlabs.driftsound.data.model.SynthPreset
import com.brgvlabs.driftsound.data.model.UsageSession
import com.brgvlabs.driftsound.data.network.AudioNetworkClient
import com.brgvlabs.driftsound.dsp.NoiseGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class GlobalSearchResult(
    val sounds: List<SoundEntity>,
    val hadNetworkFailure: Boolean
)

interface SoundRepository {
    fun getAllSounds(): Flow<List<SoundEntity>>
    fun getSoundsByCategory(category: String): Flow<List<SoundEntity>>
    fun getFavoriteSounds(): Flow<List<SoundEntity>>
    fun getAllCustomMixes(): Flow<List<CustomMix>>

    suspend fun initializeCatalog()
    suspend fun hasRemoteSuggestions(): Boolean
    suspend fun getSoundById(id: String): SoundEntity?
    suspend fun fetchCuratedSuggestions(): List<SoundEntity>
    suspend fun searchGlobalAudio(query: String): List<SoundEntity>
    suspend fun searchGlobalAudioWithStatus(query: String): GlobalSearchResult =
        GlobalSearchResult(sounds = searchGlobalAudio(query), hadNetworkFailure = false)
    suspend fun fetchGlobalAmbientSounds(query: String): List<SoundEntity>
    suspend fun saveSound(sound: SoundEntity)
    suspend fun toggleFavorite(sound: SoundEntity)
    suspend fun toggleFavorite(soundId: String, isFavorite: Boolean)
    suspend fun getValidCachedFile(sound: SoundEntity): File?
    suspend fun cacheRemoteAudioIfMissing(sound: SoundEntity): File?
    suspend fun prepareSoundFile(sound: SoundEntity): File
    suspend fun invalidateCachedAudio(sound: SoundEntity)
    suspend fun saveCustomMix(name: String, activeSounds: List<Pair<SoundEntity, Float>>)
    suspend fun deleteCustomMix(mixId: Int)
    fun getAllSynthPresets(): Flow<List<SynthPreset>>
    suspend fun saveSynthPreset(preset: SynthPreset)
    suspend fun deleteSynthPreset(presetId: Int)
    suspend fun recordUsageSession(session: UsageSession)
    fun getUsageSessionsSince(sinceMillis: Long): Flow<List<UsageSession>>
    fun getRecentUsageSessions(limit: Int = 50): Flow<List<UsageSession>>
    suspend fun clearUsageHistory()
    suspend fun clearCache()
}

class SoundRepositoryImpl(
    private val context: Context,
    private val soundDao: SoundDao
) : SoundRepository {

    companion object {
        private val HTML_TAG_REGEX = Regex("<[^>]*>")
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val HOURS_MINUTES_REGEX = Regex("(\\d+)h\\s*(\\d+)m")
        private val MINUTES_SECONDS_REGEX = Regex("(\\d+)m\\s*(\\d+)s")
        private const val MAX_REMOTE_AUDIO_BYTES = 40L * 1024L * 1024L // 40 MB cap for long-form streaming tracks
        private const val MIN_FULL_TRACK_SECONDS = 90.0
        private const val MIN_FIELD_RECORDING_SECONDS = 60.0
        private const val STALE_TMP_AGE_MS = 60_000L

        internal fun buildArchiveSoundId(identifier: String, fileName: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$identifier/$fileName".toByteArray(Charsets.UTF_8))
            val hex = buildString(16) {
                for (i in 0 until 8) {
                    append(String.format(Locale.ROOT, "%02x", digest[i].toInt() and 0xFF))
                }
            }
            return "ia_$hex"
        }

        /**
         * Percent-encodes each path segment cleanly (RFC 3986) while preserving '/' separators so
         * filenames containing spaces, '#', '?', or '%' stream reliably in ExoPlayer.
         */
        internal fun encodeUrlPathSegments(rawPath: String): String {
            return rawPath
                .split("/")
                .filter { it.isNotEmpty() }
                .joinToString("/") { segment ->
                    buildString(segment.length) {
                        for (byte in segment.toByteArray(Charsets.UTF_8)) {
                            val b = byte.toInt() and 0xFF
                            val isUnreserved = (b in 'A'.code..'Z'.code) ||
                                (b in 'a'.code..'z'.code) ||
                                (b in '0'.code..'9'.code) ||
                                b == '-'.code || b == '_'.code || b == '.'.code || b == '~'.code
                            if (isUnreserved) {
                                append(b.toChar())
                            } else {
                                append('%')
                                append("0123456789ABCDEF"[b ushr 4])
                                append("0123456789ABCDEF"[b and 0x0F])
                            }
                        }
                    }
                }
        }

        private val LUCENE_SPECIAL_CHARS_REGEX = Regex("[+\\-&|!(){}\\[\\]^\"~*?:\\\\/]")

        /**
         * Strips Lucene query syntax operators so arbitrary user searches cannot trigger
         * 400 Bad Request syntax errors on Internet Archive.
         */
        internal fun sanitizeLuceneQuery(rawQuery: String): String {
            return rawQuery
                .replace(LUCENE_SPECIAL_CHARS_REGEX, " ")
                .replace(WHITESPACE_REGEX, " ")
                .trim()
                .ifEmpty { "soothing sleep ambient" }
        }

        /**
         * Encodes sound IDs as a JSON string array so IDs containing commas or spaces never
         * corrupt saved mixes while remaining backwards-compatible with legacy CSV rows.
         */
        internal fun encodeCustomMixIds(ids: List<String>): String {
            val escaped = ids.map { id ->
                val safe = id.replace("\\", "\\\\").replace("\"", "\\\"")
                "\"$safe\""
            }
            return "[${escaped.joinToString(",")}]"
        }

        /**
         * Decodes sound IDs from either the JSON string-array format or legacy comma-separated CSV.
         */
        internal fun decodeCustomMixIds(stored: String): List<String> {
            val trimmed = stored.trim()
            if (trimmed.isEmpty()) return emptyList()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                val result = mutableListOf<String>()
                var i = 1
                val end = trimmed.length - 1
                while (i < end) {
                    while (i < end && (trimmed[i] == ' ' || trimmed[i] == ',')) i++
                    if (i >= end) break
                    if (trimmed[i] == '"') {
                        i++
                        val sb = StringBuilder()
                        while (i < end) {
                            val c = trimmed[i]
                            if (c == '\\' && i + 1 < end) {
                                sb.append(trimmed[i + 1])
                                i += 2
                            } else if (c == '"') {
                                i++
                                break
                            } else {
                                sb.append(c)
                                i++
                            }
                        }
                        val value = sb.toString().trim()
                        if (value.isNotEmpty()) result.add(value)
                    } else {
                        val nextComma = trimmed.indexOf(',', i).let { if (it == -1 || it > end) end else it }
                        val value = trimmed.substring(i, nextComma).trim()
                        if (value.isNotEmpty()) result.add(value)
                        i = nextComma + 1
                    }
                }
                return result
            }
            return trimmed.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        }

        /**
         * Parses all unique non-blank sound IDs referenced across saved Custom Mixes so clearing
         * the disk audio cache never orphans saved mixes.
         */
        internal fun extractProtectedSoundIds(mixCsvRows: List<String>): List<String> {
            return mixCsvRows
                .asSequence()
                .flatMap { row -> decodeCustomMixIds(row).asSequence() }
                .distinct()
                .toList()
        }

        private val SAFE_CACHE_FILENAME_REGEX = Regex("[^a-zA-Z0-9_-]")

        /**
         * Sanitizes arbitrary sound IDs into safe flat filenames inside the cache directory.
         */
        internal fun sanitizeCacheFileName(soundId: String): String {
            return soundId
                .replace(SAFE_CACHE_FILENAME_REGEX, "_")
                .trim('_')
                .ifEmpty { "sound_${soundId.hashCode()}" }
        }

        internal fun isInstrumentalText(lowercaseText: String): Boolean {
            return "piano" in lowercaseText || "guitar" in lowercaseText ||
                "harp" in lowercaseText || "flute" in lowercaseText ||
                "cello" in lowercaseText || "violin" in lowercaseText ||
                "strings" in lowercaseText || "instrumental" in lowercaseText ||
                "nocturne" in lowercaseText || "classical" in lowercaseText ||
                "bowl" in lowercaseText || "tibetan" in lowercaseText ||
                "acoustic" in lowercaseText || "lullaby" in lowercaseText ||
                "adagio" in lowercaseText || "largo" in lowercaseText ||
                "kalimba" in lowercaseText || "music box" in lowercaseText ||
                "chime" in lowercaseText
        }

        internal fun inferCategory(title: String, metadata: String, source: String): String {
            val text = "$title $metadata".lowercase(Locale.ROOT)
            return when {
                source == "radiobrowser" -> "Live Radio"
                isInstrumentalText(text) -> "Instrumental"
                "delta" in text || "binaural" in text -> "Binaural"
                "rain" in text || "drizzle" in text || "tent" in text -> "Rain"
                "brook" in text || "stream" in text || "river" in text || "waterfall" in text -> "Water"
                "ocean" in text || "wave" in text || "sea" in text || "surf" in text -> "Ocean"
                "thunder" in text || "storm" in text -> "Thunder"
                "forest" in text || "wind" in text || "woods" in text || "bird" in text -> "Forest"
                "fire" in text || "campfire" in text || "crackl" in text -> "Campfire"
                "cricket" in text || "frog" in text -> "Night Crickets"
                "train" in text || "rail" in text -> "Train"
                "fan" in text -> "Fan"
                "purr" in text || "airplane" in text || "cabin" in text || "vinyl" in text -> "Ambient"
                "city" in text || "traffic" in text || "street" in text -> "City Ambience"
                "white" in text -> "White Noise"
                "pink" in text -> "Pink Noise"
                "brown" in text -> "Brown Noise"
                else -> "Sleep Music"
            }
        }

        val CORE_SOUNDS: List<SoundEntity> = listOf(
            // --- Slow Soothing Instrumental Sleep Music (10 built-in 32s stereo tracks) ---
            SoundEntity(
                id = "inst_slow_piano",
                displayName = "Slow Night Piano",
                category = "Instrumental",
                source = "generated",
                iconName = "music_note",
                license = "Stereo Instrumental • 32s Loop",
                attributionRequired = false,
                attributionText = "Slow felt piano arpeggios • instrumental sleep nocturne lullaby calm"
            ),
            SoundEntity(
                id = "inst_acoustic_guitar",
                displayName = "Soft Acoustic Guitar",
                category = "Instrumental",
                source = "generated",
                iconName = "music_note",
                license = "Stereo Instrumental • 32s Loop",
                attributionRequired = false,
                attributionText = "Warm fingerpicked acoustic guitar • instrumental slow sleep lullaby"
            ),
            SoundEntity(
                id = "inst_celestial_harp",
                displayName = "Celestial Sleep Harp",
                category = "Instrumental",
                source = "generated",
                iconName = "music_note",
                license = "Stereo Instrumental • 32s Loop",
                attributionRequired = false,
                attributionText = "Dreamy pentatonic sleep harp • instrumental strings meditation calm"
            ),
            SoundEntity(
                id = "inst_deep_cello",
                displayName = "Deep Cello Lullaby",
                category = "Instrumental",
                source = "generated",
                iconName = "music_note",
                license = "Stereo Instrumental • 32s Loop",
                attributionRequired = false,
                attributionText = "Slow bowed warm cello • instrumental strings deep sleep relaxation"
            ),
            SoundEntity(
                id = "inst_bamboo_flute",
                displayName = "Bamboo Night Flute",
                category = "Instrumental",
                source = "generated",
                iconName = "music_note",
                license = "Stereo Instrumental • 32s Loop",
                attributionRequired = false,
                attributionText = "Breathy meditation bamboo flute • instrumental zen peaceful calm"
            ),
            SoundEntity(
                id = "inst_singing_bowls",
                displayName = "Tibetan Singing Bowls",
                category = "Instrumental",
                source = "generated",
                iconName = "spa",
                license = "Stereo Instrumental • 32s Loop",
                attributionRequired = false,
                attributionText = "Warm harmonic Tibetan singing bowls • instrumental meditation zen sleep"
            ),
            SoundEntity(
                id = "inst_music_box",
                displayName = "Music Box Lullaby",
                category = "Instrumental",
                source = "generated",
                iconName = "music_note",
                license = "Stereo Instrumental • 32s Loop",
                attributionRequired = false,
                attributionText = "Delicate celesta music box chimes • instrumental lullaby sleep calm"
            ),
            SoundEntity(
                id = "inst_kalimba",
                displayName = "Soft Kalimba",
                category = "Instrumental",
                source = "generated",
                iconName = "music_note",
                license = "Stereo Instrumental • 32s Loop",
                attributionRequired = false,
                attributionText = "Warm hollow wooden thumb piano • instrumental peaceful sleep"
            ),
            SoundEntity(
                id = "inst_warm_ambient_pad",
                displayName = "Warm Ambient Pad",
                category = "Instrumental",
                source = "generated",
                iconName = "spa",
                license = "Stereo Instrumental • 32s Loop",
                attributionRequired = false,
                attributionText = "Slow drifting harmonic synth pad • instrumental deep sleep calm"
            ),
            SoundEntity(
                id = "inst_wind_chimes",
                displayName = "Soft Wind Chimes",
                category = "Instrumental",
                source = "generated",
                iconName = "music_note",
                license = "Stereo Instrumental • 32s Loop",
                attributionRequired = false,
                attributionText = "Gentle pentatonic porch wind chimes • instrumental breeze zen calm"
            ),
            // --- Natural Soundscapes, Cozy Beds & Colored Noise (18 built-in 32s stereo tracks) ---
            SoundEntity(
                id = "dsp_white_noise",
                displayName = "Pure White Noise",
                category = "White Noise",
                source = "generated",
                iconName = "graphic_eq",
                license = "Stereo Soundscape • 32s Loop",
                attributionRequired = false,
                attributionText = "Smooth wideband white noise • deep sleep focus masking"
            ),
            SoundEntity(
                id = "dsp_pink_noise",
                displayName = "Warm Pink Noise",
                category = "Pink Noise",
                source = "generated",
                iconName = "blur_on",
                license = "Stereo Soundscape • 32s Loop",
                attributionRequired = false,
                attributionText = "Balanced warm pink noise • deep sleep calm relaxation"
            ),
            SoundEntity(
                id = "dsp_brown_noise",
                displayName = "Deep Brown Noise",
                category = "Brown Noise",
                source = "generated",
                iconName = "equalizer",
                license = "Stereo Soundscape • 32s Loop",
                attributionRequired = false,
                attributionText = "Velvety low-frequency brown noise • deep sleep soothing"
            ),
            SoundEntity(
                id = "ambient_gentle_rain",
                displayName = "Gentle Rain on Window",
                category = "Rain",
                source = "generated",
                iconName = "water_drop",
                license = "Stereo Soundscape • 32s Loop",
                attributionRequired = false,
                attributionText = "Natural steady rainfall • rain nature water soothing sleep"
            ),
            SoundEntity(
                id = "ambient_heavy_rain_tent",
                displayName = "Rain on Tent",
                category = "Rain",
                source = "generated",
                iconName = "water_drop",
                license = "Stereo Soundscape • 32s Loop",
                attributionRequired = false,
                attributionText = "Cozy rain tapping on canvas tent • storm nature sleep shelter"
            ),
            SoundEntity(
                id = "ambient_babbling_brook",
                displayName = "Babbling Brook",
                category = "Water",
                source = "generated",
                iconName = "water",
                license = "Stereo Soundscape • 32s Loop",
                attributionRequired = false,
                attributionText = "Gentle forest stream and bubbles • water river brook nature calm"
            ),
            SoundEntity(
                id = "ambient_ocean_waves",
                displayName = "Calm Ocean Waves",
                category = "Ocean",
                source = "generated",
                iconName = "waves",
                license = "Stereo Soundscape • 32s Loop",
                attributionRequired = false,
                attributionText = "Natural rolling ocean surf • waves sea water nature calm"
            ),
            SoundEntity(
                id = "ambient_distant_thunder",
                displayName = "Rolling Thunderstorm",
                category = "Thunder",
                source = "generated",
                iconName = "thunderstorm",
                license = "Stereo Soundscape • 32s Loop",
                attributionRequired = false,
                attributionText = "Natural distant rain and rolling thunder • storm nature sleep"
            ),
            SoundEntity(
                id = "ambient_forest_wind",
                displayName = "Whispering Forest Wind",
                category = "Forest",
                source = "generated",
                iconName = "forest",
                license = "Stereo Soundscape • 32s Loop",
                attributionRequired = false,
                attributionText = "Natural pine forest breeze • woods wind nature peaceful"
            ),
            SoundEntity(
                id = "ambient_cooling_fan",
                displayName = "Bedroom Electric Fan",
                category = "Fan",
                source = "generated",
                iconName = "mode_fan",
                license = "Stereo Soundscape • 32s Loop",
                attributionRequired = false,
                attributionText = "Steady soft bedroom fan airflow • deep sleep masking"
            ),
            SoundEntity(
                id = "ambient_campfire_crackline",
                displayName = "Cozy Campfire Crackle",
                category = "Campfire",
                source = "generated",
                iconName = "local_fire_department",
                license = "Stereo Soundscape • 32s Loop",
                attributionRequired = false,
                attributionText = "Natural crackling wood campfire • warm hearth fire embers"
            ),
            SoundEntity(
                id = "ambient_night_crickets",
                displayName = "Peaceful Night Crickets",
                category = "Night Crickets",
                source = "generated",
                iconName = "nights_stay",
                license = "Stereo Soundscape • 32s Loop",
                attributionRequired = false,
                attributionText = "Natural summer meadow crickets • night forest woods nature"
            ),
            SoundEntity(
                id = "ambient_city_rain",
                displayName = "Distant City Ambience",
                category = "City Ambience",
                source = "generated",
                iconName = "apartment",
                license = "Stereo Soundscape • 32s Loop",
                attributionRequired = false,
                attributionText = "Soft rainy midnight skyline wash • calm urban sleep"
            ),
            SoundEntity(
                id = "ambient_night_train",
                displayName = "Night Express Train",
                category = "Train",
                source = "generated",
                iconName = "directions_railway",
                license = "Stereo Soundscape • 32s Loop",
                attributionRequired = false,
                attributionText = "Gentle sleeper train rail rhythm • deep sleep calm"
            ),
            SoundEntity(
                id = "ambient_cat_purr",
                displayName = "Cozy Cat Purr",
                category = "Ambient",
                source = "generated",
                iconName = "pets",
                license = "Stereo Soundscape • 32s Loop",
                attributionRequired = false,
                attributionText = "Warm rhythmic breathing cat purr • cozy ambient deep sleep"
            ),
            SoundEntity(
                id = "ambient_airplane_cabin",
                displayName = "Airplane Cabin Hum",
                category = "Ambient",
                source = "generated",
                iconName = "flight",
                license = "Stereo Soundscape • 32s Loop",
                attributionRequired = false,
                attributionText = "Smooth pressurized jet cabin hum • ambient focus masking sleep"
            ),
            SoundEntity(
                id = "ambient_vinyl_crackle",
                displayName = "Soft Vinyl Crackle",
                category = "Ambient",
                source = "generated",
                iconName = "album",
                license = "Stereo Soundscape • 32s Loop",
                attributionRequired = false,
                attributionText = "Warm nostalgic vinyl dust crackle • cozy ambient hearth calm"
            ),
            SoundEntity(
                id = "binaural_delta_sleep",
                displayName = "Delta Sleep Drone (Headphones)",
                category = "Binaural",
                source = "generated",
                iconName = "headphones",
                license = "Stereo Binaural • 32s Loop",
                attributionRequired = false,
                attributionText = "2 Hz delta binaural carrier in warm pink air • headphones recommended"
            )
        ).sortedWith(
            compareBy<SoundEntity> { if (it.category == "Instrumental") 0 else 1 }
                .thenBy { it.category }
                .thenBy { it.displayName }
        )
    }

    private val downloadMutexes = ConcurrentHashMap<String, Mutex>()
    private val cacheGeneration = AtomicLong(0L)

    override fun getAllSounds(): Flow<List<SoundEntity>> = soundDao.getAllSounds()

    override fun getSoundsByCategory(category: String): Flow<List<SoundEntity>> =
        soundDao.getSoundsByCategory(category)

    override fun getFavoriteSounds(): Flow<List<SoundEntity>> = soundDao.getFavoriteSounds()

    override fun getAllCustomMixes(): Flow<List<CustomMix>> = soundDao.getAllCustomMixes()

    override suspend fun getSoundById(id: String): SoundEntity? = withContext(Dispatchers.IO) {
        soundDao.getSoundById(id)
    }

    override suspend fun saveSound(sound: SoundEntity) = withContext(Dispatchers.IO) {
        val existing = soundDao.getSoundById(sound.id)
        if (existing == null) {
            soundDao.insertSound(sound)
        } else {
            soundDao.insertSound(
                sound.copy(
                    isFavorite = existing.isFavorite,
                    localFilePath = existing.localFilePath ?: sound.localFilePath
                )
            )
        }
    }

    override suspend fun initializeCatalog() = withContext(Dispatchers.IO) {
        // Sweep legacy/temp/corrupt audio files so bad disk artifacts can never persist across launches
        NoiseGenerator.cleanupStaleAudioFiles(context)
        val audioDir = File(context.filesDir, "audio_cache")
        if (audioDir.exists()) {
            val nowMs = System.currentTimeMillis()
            audioDir.listFiles()?.forEach { file ->
                val isStaleTemp = file.name.endsWith(".tmp") && (nowMs - file.lastModified()) >= STALE_TMP_AGE_MS
                val isCorruptFinal = !file.name.endsWith(".tmp") && !isValidAudioFile(file)
                if (isStaleTemp || isCorruptFinal) {
                    file.delete()
                }
            }
        }
        // Remove non-favorited legacy 30-second preview tracks from prior app versions
        soundDao.deleteLegacyShortPreviews()

        val updated = CORE_SOUNDS.map { seed ->
            val existing = soundDao.getSoundById(seed.id)
            if (existing != null) {
                val validLocalPath = existing.localFilePath?.takeIf { path ->
                    NoiseGenerator.isValidStereoWavFile(File(path))
                }
                seed.copy(
                    isFavorite = existing.isFavorite,
                    localFilePath = validLocalPath
                )
            } else {
                seed
            }
        }
        soundDao.insertSounds(updated)
    }

    override suspend fun hasRemoteSuggestions(): Boolean = withContext(Dispatchers.IO) {
        soundDao.countRemoteSounds() > 0
    }

    /**
     * Fetches a lean set of curated, long-form / 24/7 soothing instrumental & nature tracks
     * strictly vetted by [SleepAudioQualityFilter].
     */
    override suspend fun fetchCuratedSuggestions(): List<SoundEntity> = withContext(Dispatchers.IO) {
        coroutineScope {
            val archiveJob = async { fetchInternetArchiveAudio("slow sleep piano instrumental", maxItems = 4) }
            val openverseJob = async { fetchOpenverseAudio("ambient sleep piano relaxation", limit = 8) }
            val radioJob = async { fetchRadioBrowserStations("sleep", limit = 6) }
            val wikiJob = async { fetchWikimediaAudio("rain forest nature", limit = 6) }

            val curated = (
                archiveJob.await().take(2) +
                    openverseJob.await().take(2) +
                    radioJob.await().take(2) +
                    wikiJob.await().take(1)
                )
                .distinctBy { it.id }
                .take(6)

            val existingById = if (curated.isEmpty()) {
                emptyMap()
            } else {
                soundDao.getSoundsByIds(curated.map { it.id }).associateBy { it.id }
            }
            val preserved = curated.map { item ->
                val existing = existingById[item.id]
                if (existing != null) {
                    item.copy(
                        isFavorite = existing.isFavorite,
                        localFilePath = existing.localFilePath ?: item.localFilePath
                    )
                } else {
                    item
                }
            }
            if (preserved.isNotEmpty()) {
                soundDao.insertSounds(preserved)
            }
            preserved
        }
    }

    /**
     * Sleep-Safe multi-API parallel search across 4 full-length & continuous keyless sources:
     * Internet Archive (full tracks), Openverse (long ambient/instrumental recordings),
     * Radio Browser (24/7 soothing sleep streams), and Wikimedia Commons (nature field recordings).
     *
     * Short 30-second previews and upbeat/pop/vocal songs are strictly excluded.
     */
    override suspend fun searchGlobalAudio(query: String): List<SoundEntity> =
        searchGlobalAudioWithStatus(query).sounds

    override suspend fun searchGlobalAudioWithStatus(query: String): GlobalSearchResult = withContext(Dispatchers.IO) {
        val rawTerm = query.trim().ifEmpty { "soothing sleep piano nature" }
        val sleepQuery = SleepAudioQualityFilter.enrichSleepSearchQuery(rawTerm)
        val failedSources = java.util.concurrent.atomic.AtomicInteger(0)
        coroutineScope {
            val archiveTask = async { fetchInternetArchiveAudio(sleepQuery, maxItems = 8) { failedSources.incrementAndGet() } }
            val openverseTask = async { fetchOpenverseAudio(sleepQuery, limit = 18) { failedSources.incrementAndGet() } }
            val radioTask = async { fetchRadioBrowserStations(rawTerm, limit = 12) { failedSources.incrementAndGet() } }
            val wikiTask = async { fetchWikimediaAudio(sleepQuery, limit = 12) { failedSources.incrementAndGet() } }

            val combined = archiveTask.await() +
                openverseTask.await() +
                radioTask.await() +
                wikiTask.await()

            val seenIds = HashSet<String>()
            val seenUrls = HashSet<String>()
            val uniqueItems = mutableListOf<SoundEntity>()

            for (item in combined) {
                val keyUrl = item.previewUrl.orEmpty()
                if (seenIds.add(item.id) && (keyUrl.isEmpty() || seenUrls.add(keyUrl))) {
                    uniqueItems.add(item)
                }
            }

            val existingById = if (uniqueItems.isEmpty()) {
                emptyMap()
            } else {
                soundDao.getSoundsByIds(uniqueItems.map { it.id }).associateBy { it.id }
            }
            val deduped = uniqueItems.map { item ->
                val existing = existingById[item.id]
                if (existing != null) {
                    item.copy(
                        isFavorite = existing.isFavorite,
                        localFilePath = existing.localFilePath
                    )
                } else {
                    item
                }
            }

            // Rank calmest, longest, sleep-safe tracks to the top
            val sorted = deduped.sortedByDescending { sound ->
                val isLive = sound.source == "radiobrowser"
                val parsedDur = extractDurationFromLicense(sound.license)
                SleepAudioQualityFilter.soothingRelevanceScore(
                    title = sound.displayName,
                    category = sound.category,
                    attribution = sound.attributionText,
                    durationSeconds = parsedDur,
                    isLiveStream = isLive
                )
            }
            GlobalSearchResult(
                sounds = sorted,
                hadNetworkFailure = sorted.isEmpty() && failedSources.get() >= 4
            )
        }
    }

    override suspend fun fetchGlobalAmbientSounds(query: String): List<SoundEntity> =
        searchGlobalAudio(query)

    private suspend fun fetchWikimediaAudio(
        query: String,
        limit: Int,
        onNetworkFailure: (() -> Unit)? = null
    ): List<SoundEntity> {
        return try {
            val response = AudioNetworkClient.service.searchAudioFiles(
                search = "filetype:audio $query",
                limit = limit
            )
            val pages = response.query?.pages?.values ?: emptyList()
            pages.mapNotNull { page ->
                val info = page.imageInfo?.firstOrNull() ?: return@mapNotNull null
                val url = info.url ?: return@mapNotNull null
                if (!url.startsWith("https://", ignoreCase = true)) return@mapNotNull null
                val mime = info.mime?.lowercase(Locale.ROOT).orEmpty()
                val size = info.size ?: 0L
                val durationSec = info.duration

                val isSupportedAudio = mime.contains("ogg") ||
                    mime.contains("mpeg") ||
                    mime.contains("mp3") ||
                    mime.contains("wav") ||
                    mime.contains("flac") ||
                    url.endsWith(".ogg", ignoreCase = true) ||
                    url.endsWith(".oga", ignoreCase = true) ||
                    url.endsWith(".mp3", ignoreCase = true) ||
                    url.endsWith(".wav", ignoreCase = true)

                if (!isSupportedAudio || size > MAX_REMOTE_AUDIO_BYTES) return@mapNotNull null

                // Require long-form field recording (>= 60s when duration is reported, or >= 800KB)
                val meetsLength = if (durationSec != null && durationSec > 0.0) {
                    durationSec >= MIN_FIELD_RECORDING_SECONDS
                } else {
                    size >= 800_000L
                }
                if (!meetsLength) return@mapNotNull null

                val rawTitle = page.title.orEmpty()
                    .removePrefix("File:")
                    .substringBeforeLast(".")
                    .replace('_', ' ')
                    .trim()
                if (rawTitle.isBlank()) return@mapNotNull null

                val artist = info.extMetadata?.artist?.value
                    ?.let(::stripHtml)
                    ?.ifBlank { "Field Recordist" }
                    ?: "Field Recordist"
                val rawLicense = info.extMetadata?.licenseShortName?.value
                    ?.let(::stripHtml)
                    ?.ifBlank { "Open Audio" }
                    ?: "Open Audio"
                val attrRequired = info.extMetadata?.attributionRequired?.value
                    ?.equals("true", ignoreCase = true) ?: true

                if (!SleepAudioQualityFilter.isSoothingForSleep(
                        title = rawTitle,
                        tagsOrMeta = artist,
                        durationSeconds = durationSec,
                        minDurationSeconds = MIN_FIELD_RECORDING_SECONDS
                    )
                ) {
                    return@mapNotNull null
                }

                val category = inferCategory(rawTitle, artist, source = "wikimedia")
                val badge = "Field Recording • ${SleepAudioQualityFilter.formatDurationBadge(durationSec)}"
                SoundEntity(
                    id = "wiki_${page.pageId ?: rawTitle.hashCode()}",
                    displayName = rawTitle.take(48),
                    category = category,
                    source = "wikimedia",
                    previewUrl = url,
                    license = badge,
                    attributionRequired = attrRequired,
                    attributionText = "Recorded by $artist ($rawLicense)",
                    iconName = inferIconName(category, rawTitle),
                    defaultVolume = 0.75f
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onNetworkFailure?.invoke()
            emptyList()
        }
    }

    private suspend fun fetchOpenverseAudio(
        query: String,
        limit: Int,
        onNetworkFailure: (() -> Unit)? = null
    ): List<SoundEntity> {
        return try {
            val response = AudioNetworkClient.openverseService.searchAudio(
                query = query,
                pageSize = limit
            )
            response.results.orEmpty().mapNotNull { item ->
                val url = item.url ?: return@mapNotNull null
                if (!url.startsWith("https://", ignoreCase = true)) return@mapNotNull null
                val filesize = item.filesize ?: 0L
                if (filesize > MAX_REMOTE_AUDIO_BYTES) return@mapNotNull null

                val durationSec = item.duration?.takeIf { it > 0L }?.div(1000.0)
                val meetsLength = if (durationSec != null) {
                    durationSec >= MIN_FULL_TRACK_SECONDS
                } else {
                    filesize >= 900_000L
                }
                if (!meetsLength) return@mapNotNull null

                val title = item.title?.trim().orEmpty()
                if (title.isBlank()) return@mapNotNull null
                val creator = item.creator?.trim()?.ifBlank { "Audio Creator" } ?: "Audio Creator"

                if (!SleepAudioQualityFilter.isSoothingForSleep(
                        title = title,
                        tagsOrMeta = "$creator ${item.attribution.orEmpty()}",
                        durationSeconds = durationSec,
                        minDurationSeconds = MIN_FULL_TRACK_SECONDS
                    )
                ) {
                    return@mapNotNull null
                }

                val licenseStr = listOfNotNull(
                    item.license?.uppercase(Locale.ROOT),
                    item.licenseVersion
                ).joinToString(" ").ifBlank { "Open License" }
                val category = inferCategory(title, "$creator ${item.attribution.orEmpty()}", source = "openverse")
                val badge = "Full Track • ${SleepAudioQualityFilter.formatDurationBadge(durationSec)}"

                SoundEntity(
                    id = "ov_${item.id ?: title.hashCode()}",
                    displayName = title.take(48),
                    category = category,
                    source = "openverse",
                    previewUrl = url,
                    license = badge,
                    attributionRequired = true,
                    attributionText = item.attribution ?: "$title by $creator ($licenseStr)",
                    thumbnailUrl = item.thumbnail,
                    iconName = inferIconName(category, title),
                    defaultVolume = 0.75f
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onNetworkFailure?.invoke()
            emptyList()
        }
    }

    private suspend fun fetchInternetArchiveAudio(
        query: String,
        maxItems: Int,
        onNetworkFailure: (() -> Unit)? = null
    ): List<SoundEntity> {
        return try {
            val sanitized = sanitizeLuceneQuery(query)
            val lucene = "mediatype:audio AND (format:\"VBR MP3\" OR format:\"Ogg Vorbis\") AND ($sanitized)"
            val searchResp = AudioNetworkClient.archiveService.searchAudioItems(
                query = lucene,
                rows = maxItems
            )
            val docs = searchResp.response?.docs.orEmpty().take(maxItems)
            coroutineScope {
                docs.map { doc ->
                    async {
                        val identifier = doc.identifier ?: return@async null
                        try {
                            val meta = AudioNetworkClient.archiveService.getItemMetadata(identifier)
                            val server = meta.server ?: return@async null
                            val dir = meta.dir ?: return@async null

                            // Prefer a full-length track (>= 90s) within 40MB streaming budget
                            val candidateFiles = meta.files.orEmpty().mapNotNull { f ->
                                val name = f.name.orEmpty()
                                val fmt = f.format.orEmpty()
                                val size = f.size?.toLongOrNull() ?: 0L
                                val supportedExt = name.endsWith(".mp3", true) || name.endsWith(".ogg", true)
                                val supportedFmt = fmt.contains("MP3", true) || fmt.contains("Ogg", true)
                                if ((!supportedExt && !supportedFmt) || size !in 1024L..MAX_REMOTE_AUDIO_BYTES) {
                                    return@mapNotNull null
                                }
                                val durSec = SleepAudioQualityFilter.parseArchiveLengthSeconds(f.length)
                                val meetsLength = if (durSec != null) {
                                    durSec >= MIN_FULL_TRACK_SECONDS
                                } else {
                                    size >= 1_200_000L
                                }
                                if (!meetsLength) return@mapNotNull null
                                Pair(f, durSec)
                            }

                            val chosen = candidateFiles.maxByOrNull { it.second ?: 120.0 } ?: return@async null
                            val audioFile = chosen.first
                            val durationSec = chosen.second

                            val fileName = audioFile.name ?: return@async null
                            val encodedDir = encodeUrlPathSegments(dir)
                            val encodedFile = encodeUrlPathSegments(fileName)
                            val streamUrl = "https://$server/$encodedDir/$encodedFile"
                            val title = (doc.title ?: fileName.substringBeforeLast(".")).trim()
                            val creator = doc.creator?.trim()?.ifBlank { "Audio Contributor" } ?: "Audio Contributor"

                            if (!SleepAudioQualityFilter.isSoothingForSleep(
                                    title = title,
                                    tagsOrMeta = "$creator $fileName",
                                    durationSeconds = durationSec,
                                    minDurationSeconds = MIN_FULL_TRACK_SECONDS
                                )
                            ) {
                                return@async null
                            }

                            val category = inferCategory(title, "$creator $fileName", source = "archive")
                            val badge = "Full Track • ${SleepAudioQualityFilter.formatDurationBadge(durationSec)}"

                            SoundEntity(
                                id = buildArchiveSoundId(identifier, fileName),
                                displayName = title.take(48),
                                category = category,
                                source = "archive",
                                previewUrl = streamUrl,
                                license = badge,
                                attributionRequired = false,
                                attributionText = "$title • $creator",
                                iconName = inferIconName(category, title),
                                defaultVolume = 0.75f
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                }.awaitAll().filterNotNull()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onNetworkFailure?.invoke()
            emptyList()
        }
    }

    private suspend fun fetchRadioBrowserStations(
        query: String,
        limit: Int,
        onNetworkFailure: (() -> Unit)? = null
    ): List<SoundEntity> {
        return try {
            val lowerQuery = query.lowercase(Locale.ROOT)
            val sleepTag = when {
                "piano" in lowerQuery -> "piano"
                "guitar" in lowerQuery || "harp" in lowerQuery || "instrumental" in lowerQuery || "cello" in lowerQuery || "flute" in lowerQuery -> "instrumental"
                "nature" in lowerQuery || "natural" in lowerQuery || "rain" in lowerQuery || "forest" in lowerQuery || "ocean" in lowerQuery -> "nature"
                "meditation" in lowerQuery || "zen" in lowerQuery || "bowl" in lowerQuery -> "meditation"
                "classical" in lowerQuery -> "classical"
                "ambient" in lowerQuery -> "ambient"
                else -> "sleep"
            }

            var stations: List<com.brgvlabs.driftsound.data.network.RadioStationDto> = emptyList()
            var anyMirrorSucceeded = false
            for (mirrorService in AudioNetworkClient.radioBrowserServices) {
                val mirrorResult = try {
                    val byTag = mirrorService.searchStations(
                        tag = sleepTag,
                        limit = limit
                    )
                    anyMirrorSucceeded = true
                    val byName = if (query.isNotBlank() && !query.equals(sleepTag, ignoreCase = true)) {
                        try {
                            mirrorService.searchStations(
                                name = query,
                                limit = limit
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            emptyList()
                        }
                    } else {
                        emptyList()
                    }
                    (byName + byTag).distinctBy { it.stationUuid ?: it.urlResolved }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (!mirrorResult.isNullOrEmpty()) {
                    stations = mirrorResult
                    break
                }
            }
            if (!anyMirrorSucceeded) {
                onNetworkFailure?.invoke()
            }

            stations.mapNotNull { station ->
                val url = station.urlResolved ?: return@mapNotNull null
                if (!url.startsWith("https://", ignoreCase = true)) return@mapNotNull null
                val name = station.name?.trim().orEmpty()
                if (name.isBlank()) return@mapNotNull null

                val bitrate = station.bitrate ?: 0
                if (bitrate in 1..95) return@mapNotNull null

                val tags = station.tags.orEmpty()
                if (!SleepAudioQualityFilter.isSoothingForSleep(
                        title = name,
                        tagsOrMeta = tags,
                        isLiveStream = true
                    )
                ) {
                    return@mapNotNull null
                }

                val uuid = station.stationUuid ?: name.hashCode().toString()
                val info = listOfNotNull(
                    station.country?.takeIf { it.isNotBlank() },
                    station.codec?.takeIf { it.isNotBlank() },
                    tags.takeIf { it.isNotBlank() }?.take(48)
                ).joinToString(" • ")

                val badge = if (bitrate >= 96) "24/7 Live • ${bitrate}k" else "24/7 Live Stream"
                val category = if (isInstrumentalText("$name $tags".lowercase(Locale.ROOT))) {
                    "Instrumental"
                } else {
                    "Live Radio"
                }

                SoundEntity(
                    id = "rb_${uuid.take(24)}",
                    displayName = name.take(48),
                    category = category,
                    source = "radiobrowser",
                    previewUrl = url,
                    license = badge,
                    attributionRequired = false,
                    attributionText = if (info.isNotEmpty()) "$name ($info)" else name,
                    thumbnailUrl = station.favicon?.takeIf { it.startsWith("https://", true) },
                    iconName = if (category == "Instrumental") "music_note" else "radio",
                    defaultVolume = 0.70f
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onNetworkFailure?.invoke()
            emptyList()
        }
    }

    override suspend fun toggleFavorite(sound: SoundEntity) {
        withContext(Dispatchers.IO) {
            val targetFav = !sound.isFavorite
            val existing = soundDao.getSoundById(sound.id)
            if (existing == null) {
                soundDao.insertSound(sound.copy(isFavorite = targetFav))
            } else {
                soundDao.setFavorite(sound.id, !existing.isFavorite)
            }
        }
    }

    override suspend fun toggleFavorite(soundId: String, isFavorite: Boolean) {
        soundDao.setFavorite(soundId, isFavorite)
    }

    override suspend fun getValidCachedFile(sound: SoundEntity): File? = withContext(Dispatchers.IO) {
        sound.localFilePath?.let { path ->
            val localFile = File(path)
            if (isValidAudioFile(localFile)) {
                return@withContext localFile
            }
        }
        if (sound.source != "generated" && sound.source != "radiobrowser") {
            val audioDir = File(context.filesDir, "audio_cache")
            val ext = guessExtension(sound.previewUrl)
            val safeId = sanitizeCacheFileName(sound.id)
            val targetFile = File(audioDir, "$safeId.$ext")
            if (isValidAudioFile(targetFile)) {
                soundDao.updateLocalFilePath(sound.id, targetFile.absolutePath)
                return@withContext targetFile
            }
        }
        null
    }

    override suspend fun cacheRemoteAudioIfMissing(sound: SoundEntity): File? = withContext(Dispatchers.IO) {
        if (sound.source == "generated" || sound.source == "radiobrowser") return@withContext null
        val url = sound.previewUrl?.takeIf { it.isNotBlank() } ?: return@withContext null

        val startGen = cacheGeneration.get()
        val safeId = sanitizeCacheFileName(sound.id)
        val mutex = downloadMutexes.computeIfAbsent(safeId) { Mutex() }

        mutex.withLock {
            if (cacheGeneration.get() != startGen) return@withLock null
            val existing = getValidCachedFile(sound)
            if (existing != null) return@withLock existing

            val audioDir = File(context.filesDir, "audio_cache").apply { if (!exists()) mkdirs() }
            val ext = guessExtension(url)
            val targetFile = File(audioDir, "$safeId.$ext")
            val tempFile = File(audioDir, "${safeId}_${startGen}.tmp")
            try {
                val request = Request.Builder().url(url).build()
                var withinLimit = false
                val call = AudioNetworkClient.okHttpClient.newCall(request)
                val cancelHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
                    if (cause != null) call.cancel()
                }
                try {
                    call.execute().use { response ->
                        val contentType = response.header("Content-Type")?.lowercase(Locale.ROOT).orEmpty()
                        val contentLength = response.body?.contentLength() ?: -1L
                        if (response.isSuccessful && !contentType.contains("text/html") &&
                            contentLength <= MAX_REMOTE_AUDIO_BYTES
                        ) {
                            response.body?.byteStream()?.use { input ->
                                FileOutputStream(tempFile).use { output ->
                                    val buffer = ByteArray(8192)
                                    var totalRead = 0L
                                    var aborted = false
                                    while (true) {
                                        if (cacheGeneration.get() != startGen) {
                                            aborted = true
                                            break
                                        }
                                        val read = input.read(buffer)
                                        if (read == -1) break
                                        totalRead += read
                                        if (totalRead > MAX_REMOTE_AUDIO_BYTES) {
                                            aborted = true
                                            break
                                        }
                                        output.write(buffer, 0, read)
                                    }
                                    withinLimit = !aborted && totalRead >= 64L
                                }
                            }
                        }
                    }
                } finally {
                    cancelHandle.dispose()
                }
                if (withinLimit && cacheGeneration.get() == startGen && isValidAudioFile(tempFile)) {
                    if (targetFile.exists()) targetFile.delete()
                    if (!tempFile.renameTo(targetFile)) {
                        tempFile.copyTo(targetFile, overwrite = true)
                        tempFile.delete()
                    }
                    if (cacheGeneration.get() != startGen) {
                        targetFile.delete()
                        return@withLock null
                    }
                    soundDao.updateLocalFilePath(sound.id, targetFile.absolutePath)
                    return@withLock targetFile
                } else {
                    tempFile.delete()
                }
            } catch (e: CancellationException) {
                tempFile.delete()
                throw e
            } catch (_: Exception) {
                tempFile.delete()
            }
            null
        }
    }

    override suspend fun prepareSoundFile(sound: SoundEntity): File = withContext(Dispatchers.IO) {
        if (sound.source == "generated") {
            val noiseType = NoiseGenerator.resolveNoiseTypeForSoundId(sound.id, sound.category)
            val generatedFile = NoiseGenerator.getOrGenerateNoiseFile(context, noiseType)
            soundDao.updateLocalFilePath(sound.id, generatedFile.absolutePath)
            return@withContext generatedFile
        }

        getValidCachedFile(sound)?.let { return@withContext it }

        cacheRemoteAudioIfMissing(sound)?.let { return@withContext it }

        // Category-specific DSP fallback so playback never fails offline
        val fallbackType = NoiseGenerator.resolveNoiseTypeForSoundId(sound.id, sound.category)
        val fallbackFile = NoiseGenerator.getOrGenerateNoiseFile(context, fallbackType)
        soundDao.updateLocalFilePath(sound.id, fallbackFile.absolutePath)
        return@withContext fallbackFile
    }

    override suspend fun invalidateCachedAudio(sound: SoundEntity) = withContext(Dispatchers.IO) {
        sound.localFilePath?.let { path ->
            runCatching { File(path).takeIf { it.exists() }?.delete() }
        }
        if (sound.source == "generated") {
            val noiseType = NoiseGenerator.resolveNoiseTypeForSoundId(sound.id, sound.category)
            NoiseGenerator.deleteCachedFile(context, noiseType)
        } else {
            val safeId = sanitizeCacheFileName(sound.id)
            val audioDir = File(context.filesDir, "audio_cache")
            if (audioDir.exists()) {
                audioDir.listFiles()?.forEach { file ->
                    if (file.name.startsWith("$safeId.") ||
                        file.name.startsWith("${safeId}_") ||
                        file.name.startsWith("${sound.id}.")
                    ) {
                        file.delete()
                    }
                }
            }
        }
        soundDao.clearLocalFilePath(sound.id)
    }

    override suspend fun saveCustomMix(
        name: String,
        activeSounds: List<Pair<SoundEntity, Float>>
    ) {
        val soundIds = encodeCustomMixIds(activeSounds.map { it.first.id })
        val volumes = activeSounds.joinToString(",") { it.second.toString() }
        val customMix = CustomMix(
            name = name,
            soundIdsCsv = soundIds,
            volumesCsv = volumes
        )
        soundDao.insertCustomMix(customMix)
    }

    override suspend fun deleteCustomMix(mixId: Int) {
        soundDao.deleteCustomMix(mixId)
    }

    override fun getAllSynthPresets(): Flow<List<SynthPreset>> = soundDao.getAllSynthPresets()

    override suspend fun saveSynthPreset(preset: SynthPreset) {
        soundDao.insertSynthPreset(preset)
    }

    override suspend fun deleteSynthPreset(presetId: Int) {
        soundDao.deleteSynthPreset(presetId)
    }

    override suspend fun recordUsageSession(session: UsageSession) {
        withContext(Dispatchers.IO) {
            soundDao.insertUsageSession(session)
        }
    }

    override fun getUsageSessionsSince(sinceMillis: Long): Flow<List<UsageSession>> =
        soundDao.getUsageSessionsSince(sinceMillis)

    override fun getRecentUsageSessions(limit: Int): Flow<List<UsageSession>> =
        soundDao.getRecentUsageSessions(limit)

    override suspend fun clearUsageHistory() = withContext(Dispatchers.IO) {
        soundDao.clearUsageHistory()
    }

    override suspend fun clearCache() = withContext(Dispatchers.IO) {
        cacheGeneration.incrementAndGet()
        val audioDir = File(context.filesDir, "audio_cache")
        if (audioDir.exists()) {
            audioDir.listFiles()?.forEach { it.delete() }
        }
        val dspDir = File(context.filesDir, "dsp_audio")
        if (dspDir.exists()) {
            dspDir.listFiles()?.forEach { it.delete() }
        }
        val protectedIds = extractProtectedSoundIds(soundDao.getAllCustomMixSoundIdsCsv())
            .ifEmpty { listOf("__none__") }
        soundDao.clearUnusedRemoteSounds(protectedIds)
        soundDao.clearAllLocalFilePaths()
    }

    private fun isValidAudioFile(file: File): Boolean {
        if (!file.exists() || file.length() < 64L) return false
        return try {
            val header = ByteArray(12)
            val bytesRead = FileInputStream(file).use { it.read(header) }
            if (bytesRead < 4) return false
            val sig = String(header, 0, 4, Charsets.US_ASCII)
            val boxSig = if (bytesRead >= 8) String(header, 4, 4, Charsets.US_ASCII) else ""
            val isWav = sig == "RIFF" && NoiseGenerator.isValidWavHeader(file)
            val isOgg = sig == "OggS"
            val isFlac = sig == "fLaC"
            val isId3 = sig.startsWith("ID3")
            val isMp4M4a = boxSig == "ftyp"
            val isMp3OrAacFrame = (header[0].toInt() and 0xFF) == 0xFF &&
                ((header[1].toInt() and 0xE0) == 0xE0)
            isWav || isOgg || isFlac || isId3 || isMp4M4a || isMp3OrAacFrame
        } catch (_: Exception) {
            false
        }
    }

    private fun guessExtension(url: String?): String {
        val pathOnly = url?.substringBefore('?')?.substringBefore('#')?.lowercase(Locale.ROOT).orEmpty()
        return when {
            pathOnly.endsWith(".ogg") || pathOnly.endsWith(".oga") || pathOnly.contains(".ogg/") -> "ogg"
            pathOnly.endsWith(".wav") || pathOnly.contains(".wav/") -> "wav"
            pathOnly.endsWith(".flac") || pathOnly.contains(".flac/") -> "flac"
            pathOnly.endsWith(".m4a") || pathOnly.endsWith(".mp4") -> "m4a"
            else -> "mp3"
        }
    }

    private fun stripHtml(raw: String): String {
        return raw.replace(HTML_TAG_REGEX, " ")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    private fun extractDurationFromLicense(license: String): Double? {
        val hoursMatch = HOURS_MINUTES_REGEX.find(license)
        if (hoursMatch != null) {
            val h = hoursMatch.groupValues[1].toDoubleOrNull() ?: 0.0
            val m = hoursMatch.groupValues[2].toDoubleOrNull() ?: 0.0
            return h * 3600.0 + m * 60.0
        }
        val minMatch = MINUTES_SECONDS_REGEX.find(license)
        if (minMatch != null) {
            val m = minMatch.groupValues[1].toDoubleOrNull() ?: 0.0
            val s = minMatch.groupValues[2].toDoubleOrNull() ?: 0.0
            return m * 60.0 + s
        }
        return null
    }

    private fun inferIconName(category: String, title: String = ""): String {
        val lowerTitle = title.lowercase(Locale.ROOT)
        return when {
            "bowl" in lowerTitle || "tibetan" in lowerTitle || "zen" in lowerTitle -> "spa"
            category == "Instrumental" || category == "Sleep Music" -> "music_note"
            category == "Live Radio" -> "radio"
            category == "Rain" -> "water_drop"
            category == "Ocean" -> "waves"
            category == "Thunder" -> "thunderstorm"
            category == "Forest" -> "forest"
            category == "Campfire" -> "local_fire_department"
            category == "Night Crickets" -> "nights_stay"
            category == "Train" -> "directions_railway"
            category == "Fan" -> "mode_fan"
            category == "City Ambience" -> "apartment"
            else -> "graphic_eq"
        }
    }
}
