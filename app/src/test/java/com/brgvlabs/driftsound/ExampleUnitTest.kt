package com.brgvlabs.driftsound

import com.brgvlabs.driftsound.ads.StudioPassPolicy
import com.brgvlabs.driftsound.data.model.SoundEntity
import com.brgvlabs.driftsound.data.model.UsageSession
import com.brgvlabs.driftsound.data.network.AudioNetworkClient
import com.brgvlabs.driftsound.data.preferences.SleepGradientTheme
import com.brgvlabs.driftsound.data.network.WikimediaQueryResponse
import com.brgvlabs.driftsound.data.repository.SleepAudioQualityFilter
import com.brgvlabs.driftsound.data.repository.SoundRepositoryImpl
import com.brgvlabs.driftsound.dsp.BiquadFilter
import com.brgvlabs.driftsound.dsp.DspNoiseProcessor
import com.brgvlabs.driftsound.dsp.NoiseGenerator
import com.brgvlabs.driftsound.dsp.NoiseType
import com.brgvlabs.driftsound.dsp.StereoDspNoiseProcessor
import com.brgvlabs.driftsound.dsp.SynthNoiseColor
import com.brgvlabs.driftsound.playback.ActiveSessionMeta
import com.brgvlabs.driftsound.playback.ExoPlayerMixer
import com.brgvlabs.driftsound.playback.PlaybackService
import com.brgvlabs.driftsound.ui.components.BREATH_CYCLE_SEC
import com.brgvlabs.driftsound.ui.components.BreathingPhase
import com.brgvlabs.driftsound.ui.components.CuratedVisualBackdrops
import com.brgvlabs.driftsound.ui.components.VisualScene
import com.brgvlabs.driftsound.ui.components.computeSleepBreathingState
import com.brgvlabs.driftsound.ui.stats.SleepStatsCalculator
import com.squareup.moshi.Moshi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class ExampleUnitTest {

    @Test
    fun `resolveNoiseType maps every ambient category accurately`() {
        assertEquals(NoiseType.RAIN, NoiseGenerator.resolveNoiseTypeForSoundId("ambient_gentle_rain", "Rain"))
        assertEquals(NoiseType.OCEAN, NoiseGenerator.resolveNoiseTypeForSoundId("ambient_ocean_waves", "Ocean"))
        assertEquals(NoiseType.THUNDER, NoiseGenerator.resolveNoiseTypeForSoundId("ambient_distant_thunder", "Thunder"))
        assertEquals(NoiseType.CAMPFIRE, NoiseGenerator.resolveNoiseTypeForSoundId("ambient_campfire_crackline", "Campfire"))
        assertEquals(NoiseType.CRICKETS, NoiseGenerator.resolveNoiseTypeForSoundId("ambient_night_crickets", "Night Crickets"))
        assertEquals(NoiseType.TRAIN, NoiseGenerator.resolveNoiseTypeForSoundId("ambient_night_train", "Train"))
    }

    @Test
    fun `biquad high pass and low pass filters attenuate out of band sine waves`() {
        val sampleRate = 44100.0
        val hpf = BiquadFilter(sampleRate = sampleRate, isHighPass = true).apply { setCutoff(800.0) }
        val lpf = BiquadFilter(sampleRate = sampleRate, isHighPass = false).apply { setCutoff(800.0) }

        fun rmsAfterFilter(filter: BiquadFilter, freqHz: Double): Double {
            filter.reset()
            var sumSq = 0.0
            val total = 4410
            val skip = 1000
            for (i in 0 until total) {
                val x = sin(2.0 * PI * freqHz * i / sampleRate)
                val y = filter.process(x)
                if (i >= skip) sumSq += y * y
            }
            return sqrt(sumSq / (total - skip))
        }

        val lowFreqAfterHpf = rmsAfterFilter(hpf, 80.0)
        val highFreqAfterHpf = rmsAfterFilter(hpf, 4000.0)
        assertTrue("HPF should strongly attenuate 80Hz relative to 4kHz", lowFreqAfterHpf < highFreqAfterHpf * 0.05)

        val highFreqAfterLpf = rmsAfterFilter(lpf, 5000.0)
        val lowFreqAfterLpf = rmsAfterFilter(lpf, 120.0)
        assertTrue("LPF should strongly attenuate 5kHz relative to 120Hz", highFreqAfterLpf < lowFreqAfterLpf * 0.05)
    }

    @Test
    fun `dsp noise processor generates finite bounded audio across white pink and brown`() {
        val processor = DspNoiseProcessor()
        val buf = FloatArray(1024)

        for (color in SynthNoiseColor.entries) {
            processor.processBlock(
                output = buf,
                color = color,
                targetHpfHz = 45f,
                targetLpfHz = 1800f,
                targetGain = 0.85f
            )
            var energy = 0.0
            for (s in buf) {
                assertTrue("Sample must be finite", s.isFinite())
                assertTrue("Sample must be bounded in [-1, 1]", s in -1.0f..1.0f)
                energy += s * s
            }
            assertTrue("Noise color $color should produce non-silent energy", energy > 0.001)
        }
    }

    @Test
    fun `combined magnitude curve matches bandpass attenuation expectations`() {
        val passbandDb = DspNoiseProcessor.combinedMagnitudeDb(freqHz = 500.0, hpfHz = 80.0, lpfHz = 2500.0)
        val subBassDb = DspNoiseProcessor.combinedMagnitudeDb(freqHz = 20.0, hpfHz = 80.0, lpfHz = 2500.0)
        val highTrebleDb = DspNoiseProcessor.combinedMagnitudeDb(freqHz = 12000.0, hpfHz = 80.0, lpfHz = 2500.0)

        assertTrue("Passband should be near 0 dB", passbandDb > -1.0)
        assertTrue("Sub-bass below HPF should be heavily attenuated", subBassDb < -20.0)
        assertTrue("Treble above LPF should be heavily attenuated", highTrebleDb < -20.0)
    }

    @Test
    fun `wikimedia commons audio json parses safely`() {
        val sampleJson = """
            {
              "query": {
                "pages": {
                  "98765": {
                    "pageid": 98765,
                    "title": "File:Rain_on_roof.ogg",
                    "imageinfo": [
                      {
                        "url": "https://upload.wikimedia.org/wikipedia/commons/a/ab/Rain_on_roof.ogg",
                        "mime": "audio/ogg",
                        "size": 524288,
                        "extmetadata": {
                          "LicenseShortName": { "value": "CC0" },
                          "Artist": { "value": "FieldRecordist" },
                          "AttributionRequired": { "value": "false" }
                        }
                      }
                    ]
                  }
                }
              }
            }
        """.trimIndent()

        val moshi = Moshi.Builder().build()
        val adapter = moshi.adapter(WikimediaQueryResponse::class.java)
        val parsed = adapter.fromJson(sampleJson)

        assertNotNull(parsed?.query?.pages?.get("98765"))
        val page = parsed!!.query!!.pages!!["98765"]!!
        assertEquals("audio/ogg", page.imageInfo?.firstOrNull()?.mime)
        assertEquals("CC0", page.imageInfo?.firstOrNull()?.extMetadata?.licenseShortName?.value)
    }

    @Test
    fun `multi-api music and radio json payloads parse cleanly`() {
        val moshi = Moshi.Builder().build()

        val openverseJson = """
            {
              "result_count": 1,
              "results": [
                {
                  "id": "ov-123",
                  "title": "Soft Rainy Piano",
                  "url": "https://cdn.example.org/rain_piano.mp3",
                  "creator": "SleepArtist",
                  "license": "cc0",
                  "license_version": "1.0"
                }
              ]
            }
        """.trimIndent()
        val ov = moshi.adapter(com.brgvlabs.driftsound.data.network.OpenverseAudioResponse::class.java).fromJson(openverseJson)
        assertEquals("Soft Rainy Piano", ov?.results?.firstOrNull()?.title)

        val radioJson = """
            {
              "stationuuid": "abc-123",
              "name": "Deep Sleep FM",
              "url_resolved": "https://stream.example.org/sleep",
              "tags": "ambient,sleep",
              "country": "Germany",
              "codec": "MP3"
            }
        """.trimIndent()
        val radio = moshi.adapter(com.brgvlabs.driftsound.data.network.RadioStationDto::class.java).fromJson(radioJson)
        assertEquals("Deep Sleep FM", radio?.name)

        val archiveJson = """
            {
              "response": {
                "docs": [
                  { "identifier": "calm_drone_01", "title": "Deep Space Drone", "creator": "PublicDomain" }
                ]
              }
            }
        """.trimIndent()
        val archive = moshi.adapter(com.brgvlabs.driftsound.data.network.ArchiveSearchResponse::class.java).fromJson(archiveJson)
        assertEquals("calm_drone_01", archive?.response?.docs?.firstOrNull()?.identifier)
    }

    @Test
    fun `api endpoints and radio browser mirrors use valid https urls`() {
        assertEquals("https://commons.wikimedia.org/", AudioNetworkClient.WIKIMEDIA_BASE_URL)
        assertEquals("https://api.openverse.org/", AudioNetworkClient.OPENVERSE_BASE_URL)
        assertEquals("https://archive.org/", AudioNetworkClient.ARCHIVE_BASE_URL)
        assertTrue(AudioNetworkClient.RADIO_BROWSER_MIRRORS.size >= 3)
        assertTrue(AudioNetworkClient.RADIO_BROWSER_MIRRORS.all { it.startsWith("https://") && it.endsWith("/") })
    }

    @Test
    fun `weekly sleep stats calculator aggregates 7 days and categories accurately`() {
        val now = 1_765_400_000_000L
        val oneDayMs = 24L * 60L * 60L * 1000L
        val sessions = listOf(
            UsageSession(
                id = 1,
                soundId = "ambient_gentle_rain",
                soundName = "Gentle Rain",
                category = "Rain",
                startedAtMillis = now - 30_000L,
                durationSeconds = 1200L,
                completedWithTimer = true
            ),
            UsageSession(
                id = 2,
                soundId = "dsp_realtime_synth",
                soundName = "Pink Synth",
                category = "Pink Noise",
                startedAtMillis = now - 2 * oneDayMs,
                durationSeconds = 600L,
                completedWithTimer = false
            ),
            UsageSession(
                id = 3,
                soundId = "old_session",
                soundName = "Ocean Waves",
                category = "Ocean",
                startedAtMillis = now - 10 * oneDayMs,
                durationSeconds = 900L,
                completedWithTimer = false
            )
        )

        val summary = SleepStatsCalculator.buildWeeklySummary(sessions, referenceNowMillis = now)
        assertEquals(7, summary.days.size)
        assertEquals(1800L, summary.totalSeconds)
        assertEquals(2, summary.totalSessions)
        assertEquals(1, summary.timerCompletedCount)
        assertEquals("Rain", summary.topCategory)
        assertEquals(1200L, summary.days.last().totalSeconds)
        assertEquals("30m", SleepStatsCalculator.formatDurationHuman(summary.totalSeconds))
        assertEquals("1h 5m", SleepStatsCalculator.formatDurationHuman(3900L))
    }

    @Test
    fun `sleep breathing 4-7-8 cycle computes accurate phases countdown and bounded expansion`() {
        val inhaleStart = computeSleepBreathingState(0.0f)
        assertEquals(BreathingPhase.INHALE, inhaleStart.phase)
        assertEquals(4, inhaleStart.secondsRemaining)
        assertTrue(inhaleStart.expansion in 0f..0.05f)

        val inhaleMid = computeSleepBreathingState(2.0f)
        assertEquals(BreathingPhase.INHALE, inhaleMid.phase)
        assertEquals(2, inhaleMid.secondsRemaining)
        assertTrue(inhaleMid.expansion in 0.45f..0.55f)

        val holdMid = computeSleepBreathingState(7.5f)
        assertEquals(BreathingPhase.HOLD, holdMid.phase)
        assertEquals(4, holdMid.secondsRemaining)
        assertEquals(1.0f, holdMid.expansion, 0.001f)

        val exhaleMid = computeSleepBreathingState(15.0f)
        assertEquals(BreathingPhase.EXHALE, exhaleMid.phase)
        assertEquals(4, exhaleMid.secondsRemaining)
        assertTrue(exhaleMid.expansion in 0.45f..0.55f)

        val wrapped = computeSleepBreathingState(BREATH_CYCLE_SEC + 0.1f)
        assertEquals(BreathingPhase.INHALE, wrapped.phase)
        assertEquals(4, wrapped.secondsRemaining)
    }

    @Test
    fun `curated visual backdrops put default aurora first in auto mix and 1 photo per effect`() {
        val autoMix = CuratedVisualBackdrops.backdropsForScene(VisualScene.AUTO)
        assertEquals(8, autoMix.size)
        assertEquals(CuratedVisualBackdrops.AURORA_LAKE, autoMix.first())

        VisualScene.entries.filter { it != VisualScene.AUTO }.forEach { scene ->
            val list = CuratedVisualBackdrops.backdropsForScene(scene)
            assertEquals("Scene $scene should have exactly 1 curated photo", 1, list.size)
            assertEquals(scene, list.first().scene)
        }
    }

    @Test
    fun `resolveNoiseType maps all 10 instrumental and new soundscapes accurately`() {
        assertEquals(NoiseType.PIANO_SLEEP, NoiseGenerator.resolveNoiseTypeForSoundId("inst_slow_piano", "Instrumental"))
        assertEquals(NoiseType.GUITAR_SLEEP, NoiseGenerator.resolveNoiseTypeForSoundId("inst_acoustic_guitar", "Instrumental"))
        assertEquals(NoiseType.HARP_SLEEP, NoiseGenerator.resolveNoiseTypeForSoundId("inst_celestial_harp", "Instrumental"))
        assertEquals(NoiseType.CELLO_SLEEP, NoiseGenerator.resolveNoiseTypeForSoundId("inst_deep_cello", "Instrumental"))
        assertEquals(NoiseType.FLUTE_SLEEP, NoiseGenerator.resolveNoiseTypeForSoundId("inst_bamboo_flute", "Instrumental"))
        assertEquals(NoiseType.SINGING_BOWLS, NoiseGenerator.resolveNoiseTypeForSoundId("inst_singing_bowls", "Instrumental"))
        assertEquals(NoiseType.MUSIC_BOX, NoiseGenerator.resolveNoiseTypeForSoundId("inst_music_box", "Instrumental"))
        assertEquals(NoiseType.KALIMBA, NoiseGenerator.resolveNoiseTypeForSoundId("inst_kalimba", "Instrumental"))
        assertEquals(NoiseType.AMBIENT_PAD, NoiseGenerator.resolveNoiseTypeForSoundId("inst_warm_ambient_pad", "Instrumental"))
        assertEquals(NoiseType.WIND_CHIMES, NoiseGenerator.resolveNoiseTypeForSoundId("inst_wind_chimes", "Instrumental"))

        assertEquals(NoiseType.HEAVY_RAIN_TENT, NoiseGenerator.resolveNoiseTypeForSoundId("ambient_heavy_rain_tent", "Rain"))
        assertEquals(NoiseType.BABBLING_BROOK, NoiseGenerator.resolveNoiseTypeForSoundId("ambient_babbling_brook", "Water"))
        assertEquals(NoiseType.CAT_PURR, NoiseGenerator.resolveNoiseTypeForSoundId("ambient_cat_purr", "Ambient"))
        assertEquals(NoiseType.AIRPLANE_CABIN, NoiseGenerator.resolveNoiseTypeForSoundId("ambient_airplane_cabin", "Ambient"))
        assertEquals(NoiseType.VINYL_CRACKLE, NoiseGenerator.resolveNoiseTypeForSoundId("ambient_vinyl_crackle", "Ambient"))
        assertEquals(NoiseType.DELTA_BINAURAL, NoiseGenerator.resolveNoiseTypeForSoundId("binaural_delta_sleep", "Binaural"))

        val instrumentalCount = SoundRepositoryImpl.CORE_SOUNDS.count { it.category == "Instrumental" }
        assertEquals(10, instrumentalCount)
        assertEquals(28, SoundRepositoryImpl.CORE_SOUNDS.size)
    }

    @Test
    fun `sleep audio quality filter rejects pop songs, talk radio, and short clips while accepting soothing audio`() {
        // Reject upbeat/pop/vocal/talk/short clips
        assertFalse(
            SleepAudioQualityFilter.isSoothingForSleep(
                title = "Top 40 Pop Hits Remix (Official Video)",
                tagsOrMeta = "dance party club",
                durationSeconds = 210.0
            )
        )
        assertFalse(
            SleepAudioQualityFilter.isSoothingForSleep(
                title = "Morning News Talk Podcast",
                tagsOrMeta = "news,talk,interview",
                isLiveStream = true
            )
        )
        assertFalse(
            SleepAudioQualityFilter.isSoothingForSleep(
                title = "Gentle Rain Sample",
                tagsOrMeta = "rain sleep",
                durationSeconds = 28.0, // Too short (< 90s)
                minDurationSeconds = 90.0
            )
        )
        assertFalse(
            SleepAudioQualityFilter.isSoothingForSleep(
                title = "Heavy Metal Rock Anthem",
                tagsOrMeta = "rock metal guitar",
                durationSeconds = 300.0
            )
        )

        // Accept soothing long-form instrumental, nature, and 24/7 sleep streams
        assertTrue(
            SleepAudioQualityFilter.isSoothingForSleep(
                title = "Moonlight Solo Piano Nocturne",
                tagsOrMeta = "slow instrumental sleep",
                durationSeconds = 340.0
            )
        )
        assertTrue(
            SleepAudioQualityFilter.isSoothingForSleep(
                title = "Deep Forest Rain Ambience",
                tagsOrMeta = "natural rain woods",
                durationSeconds = 610.0
            )
        )
        assertTrue(
            SleepAudioQualityFilter.isSoothingForSleep(
                title = "Peaceful Sleep Ambient Radio",
                tagsOrMeta = "ambient,sleep,meditation",
                isLiveStream = true
            )
        )
    }

    @Test
    fun `tag search filter and duration helpers work accurately`() {
        val forest = SoundRepositoryImpl.CORE_SOUNDS.first { it.id == "ambient_forest_wind" }
        val rain = SoundRepositoryImpl.CORE_SOUNDS.first { it.id == "ambient_gentle_rain" }
        val piano = SoundRepositoryImpl.CORE_SOUNDS.first { it.id == "inst_slow_piano" }

        assertTrue(SleepAudioQualityFilter.matchesAnyTag(forest, setOf("natural")))
        assertTrue(SleepAudioQualityFilter.matchesAnyTag(rain, setOf("natural")))
        assertFalse(SleepAudioQualityFilter.matchesAnyTag(piano, setOf("natural")))

        assertTrue(SleepAudioQualityFilter.matchesAnyTag(piano, setOf("instrumental")))
        assertTrue(SleepAudioQualityFilter.matchesAnyTag(piano, setOf("piano")))
        assertFalse(SleepAudioQualityFilter.matchesAnyTag(forest, setOf("instrumental")))

        assertEquals(312.0, SleepAudioQualityFilter.parseArchiveLengthSeconds("05:12")!!, 0.01)
        assertEquals(3860.0, SleepAudioQualityFilter.parseArchiveLengthSeconds("1:04:20")!!, 0.01)
        assertEquals(185.5, SleepAudioQualityFilter.parseArchiveLengthSeconds("185.5")!!, 0.01)

        assertEquals("5m 12s", SleepAudioQualityFilter.formatDurationBadge(312.0))
        assertEquals("1h 04m", SleepAudioQualityFilter.formatDurationBadge(3860.0))

        val enriched = SleepAudioQualityFilter.enrichSleepSearchQuery("moonlight")
        assertTrue(enriched.contains("sleep") && enriched.contains("instrumental"))
    }

    @Test
    fun `all 28 stereo soundscapes render cleanly with zero NaN, DC offset, clipping, or harsh clicks`() {
        val instrumentalTypes = setOf(
            NoiseType.PIANO_SLEEP,
            NoiseType.GUITAR_SLEEP,
            NoiseType.HARP_SLEEP,
            NoiseType.CELLO_SLEEP,
            NoiseType.FLUTE_SLEEP,
            NoiseType.SINGING_BOWLS,
            NoiseType.MUSIC_BOX,
            NoiseType.KALIMBA,
            NoiseType.AMBIENT_PAD,
            NoiseType.WIND_CHIMES
        )

        for (type in NoiseType.entries) {
            val (left, right) = NoiseGenerator.renderStereoFrames(type, durationSeconds = 8)
            assertEquals("Left and right channel lengths must match for $type", left.size, right.size)
            assertTrue("Rendered buffer must be non-empty for $type", left.isNotEmpty())

            var sumL = 0.0
            var sumR = 0.0
            var sumSqL = 0.0
            var sumSqR = 0.0
            var peak = 0f
            var maxJump = 0f

            for (i in left.indices) {
                val l = left[i]
                val r = right[i]
                assertTrue("Left sample must be finite for $type at $i", l.isFinite())
                assertTrue("Right sample must be finite for $type at $i", r.isFinite())
                val al = kotlin.math.abs(l)
                val ar = kotlin.math.abs(r)
                if (al > peak) peak = al
                if (ar > peak) peak = ar
                sumL += l
                sumR += r
                sumSqL += l * l
                sumSqR += r * r
                if (i > 0) {
                    val jumpL = kotlin.math.abs(l - left[i - 1])
                    val jumpR = kotlin.math.abs(r - right[i - 1])
                    if (jumpL > maxJump) maxJump = jumpL
                    if (jumpR > maxJump) maxJump = jumpR
                }
            }

            val meanL = kotlin.math.abs(sumL / left.size)
            val meanR = kotlin.math.abs(sumR / right.size)
            val rmsL = sqrt(sumSqL / left.size)
            val rmsR = sqrt(sumSqR / right.size)

            assertTrue("Peak must stay below clipping for $type (was $peak)", peak <= 0.97f)
            assertTrue("RMS must be audible (non-silent) for $type (L=$rmsL, R=$rmsR)", rmsL > 0.01 && rmsR > 0.01)
            assertTrue("DC offset must be near zero for $type (L=$meanL, R=$meanR)", meanL < 0.01 && meanR < 0.01)
            if (type in instrumentalTypes) {
                assertTrue(
                    "Instrumental $type must have zero harsh sample-to-sample clicks (maxJump=$maxJump)",
                    maxJump < 0.22f
                )
            }
        }
    }

    @Test
    fun `flute and cello maintain clean stable pitch without FM phase runaway over full 32s loop`() {
        fun zeroCrossingsPerSecond(samples: FloatArray, startSec: Double, durSec: Double): Double {
            val sr = NoiseGenerator.SAMPLE_RATE
            val start = (startSec * sr).toInt()
            val end = ((startSec + durSec) * sr).toInt().coerceAtMost(samples.size - 1)
            var crossings = 0
            for (i in start until end) {
                if ((samples[i] >= 0f && samples[i + 1] < 0f) || (samples[i] < 0f && samples[i + 1] >= 0f)) {
                    crossings++
                }
            }
            return crossings / durSec
        }

        // Flute sustained D4 (293.66 Hz -> ~587 zero crossings/sec) from t=2.0s to t=4.5s
        val (fluteL, _) = NoiseGenerator.renderStereoFrames(NoiseType.FLUTE_SLEEP, durationSeconds = 32)
        val fluteZcrEarly = zeroCrossingsPerSecond(fluteL, startSec = 2.0, durSec = 0.5)
        val fluteZcrLate = zeroCrossingsPerSecond(fluteL, startSec = 4.0, durSec = 0.5)
        assertTrue(
            "Flute pitch must stay stable across sustained note (early=$fluteZcrEarly, late=$fluteZcrLate)",
            fluteZcrEarly in 450.0..850.0 && fluteZcrLate in 450.0..850.0
        )

        // Cello sustained G2+D3 (98Hz + 146.83Hz) from t=2.5s to t=6.5s
        val (celloL, _) = NoiseGenerator.renderStereoFrames(NoiseType.CELLO_SLEEP, durationSeconds = 32)
        val celloZcrEarly = zeroCrossingsPerSecond(celloL, startSec = 2.5, durSec = 0.5)
        val celloZcrLate = zeroCrossingsPerSecond(celloL, startSec = 6.0, durSec = 0.5)
        assertTrue(
            "Cello pitch must stay warm and stable without FM distortion (early=$celloZcrEarly, late=$celloZcrLate)",
            celloZcrEarly in 150.0..480.0 && celloZcrLate in 150.0..480.0
        )
    }

    @Test
    fun `wav integrity validator accepts valid stereo wav and rejects corrupt, truncated, or zeroed files`() {
        val tempDir = kotlin.io.path.createTempDirectory("driftsound_wav_test").toFile()
        try {
            val frames = 4410 // 0.1s test stereo WAV
            val pcm = ByteArray(frames * 2 * 2)
            for (i in 0 until frames) {
                val sample = (sin(2.0 * PI * 440.0 * i / 44100.0) * 16000.0).toInt()
                val base = i * 4
                pcm[base] = (sample and 0xFF).toByte()
                pcm[base + 1] = ((sample shr 8) and 0xFF).toByte()
                pcm[base + 2] = (sample and 0xFF).toByte()
                pcm[base + 3] = ((sample shr 8) and 0xFF).toByte()
            }
            val expectedLen = 44L + pcm.size

            // 1. Valid stereo WAV passes both strict and general validators
            val validFile = java.io.File(tempDir, "valid.wav")
            NoiseGenerator.writeStereoWavHeaderAndData(validFile, pcm, NoiseGenerator.SAMPLE_RATE)
            assertTrue(NoiseGenerator.isValidStereoWavFile(validFile, expectedBytes = expectedLen))
            assertTrue(NoiseGenerator.isValidWavHeader(validFile))

            // 2. Truncated WAV is rejected
            val truncatedFile = java.io.File(tempDir, "truncated.wav")
            truncatedFile.writeBytes(validFile.readBytes().copyOf(200))
            assertFalse(NoiseGenerator.isValidStereoWavFile(truncatedFile, expectedBytes = expectedLen))

            // 3. Corrupt magic header (e.g. WEBP / garbage inside RIFF) is rejected
            val badHeaderFile = java.io.File(tempDir, "bad_header.wav")
            val badBytes = validFile.readBytes()
            badBytes[8] = 'W'.code.toByte()
            badBytes[9] = 'E'.code.toByte()
            badBytes[10] = 'B'.code.toByte()
            badBytes[11] = 'P'.code.toByte()
            badHeaderFile.writeBytes(badBytes)
            assertFalse(NoiseGenerator.isValidStereoWavFile(badHeaderFile, expectedBytes = expectedLen))
            assertFalse(NoiseGenerator.isValidWavHeader(badHeaderFile))

            // 4. All-zero silently corrupted WAV of exact expected size is rejected
            val silentFile = java.io.File(tempDir, "silent_corrupt.wav")
            NoiseGenerator.writeStereoWavHeaderAndData(silentFile, ByteArray(pcm.size), NoiseGenerator.SAMPLE_RATE)
            assertEquals(expectedLen, silentFile.length())
            assertFalse(NoiseGenerator.isValidStereoWavFile(silentFile, expectedBytes = expectedLen))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `internet archive url path segment encoder handles spaces hash and special chars`() {
        val encoded = SoundRepositoryImpl.encodeUrlPathSegments("/24/items/sleep_piano/01 Moonlight #1 (Slow)?.mp3")
        assertEquals("24/items/sleep_piano/01%20Moonlight%20%231%20%28Slow%29%3F.mp3", encoded)
    }

    @Test
    fun `dsp noise processor starts smoothly from zero gain without startup click`() {
        val processor = DspNoiseProcessor()
        val buf = FloatArray(1024)
        processor.processBlock(
            output = buf,
            color = SynthNoiseColor.PINK,
            targetHpfHz = 60f,
            targetLpfHz = 2800f,
            targetGain = 0.85f
        )
        assertTrue("First sample must start silently near 0 to avoid click (was ${buf[0]})", kotlin.math.abs(buf[0]) < 0.02f)
    }

    @Test
    fun `extractProtectedSoundIds preserves all unique custom mix references across mixes`() {
        val protectedIds = SoundRepositoryImpl.extractProtectedSoundIds(
            listOf(
                "inst_slow_piano, ia_sleep_01, ",
                "ov_rain_99,ia_sleep_01",
                "",
                "   "
            )
        )
        assertEquals(listOf("inst_slow_piano", "ia_sleep_01", "ov_rain_99"), protectedIds)
        assertTrue(SoundRepositoryImpl.extractProtectedSoundIds(emptyList()).isEmpty())
    }

    @Test
    fun `overlapping concurrent mix sessions merge intervals without double counting rest time`() {
        val now = 1_765_400_000_000L
        val start = now - 3_600_000L
        // 3 sounds played concurrently over the same 30-minute window (plus 5m tail on track 3)
        val sessions = listOf(
            UsageSession(1, "rain", "Gentle Rain", "Rain", startedAtMillis = start, durationSeconds = 1800L),
            UsageSession(2, "fire", "Campfire", "Campfire", startedAtMillis = start + 60_000L, durationSeconds = 1740L),
            UsageSession(3, "piano", "Slow Piano", "Instrumental", startedAtMillis = start + 300_000L, durationSeconds = 1800L)
        )
        val summary = SleepStatsCalculator.buildWeeklySummary(sessions, referenceNowMillis = now)
        // Union span is [start, start + 300s + 1800s] = 2100s (35m), NOT 1800 + 1740 + 1800 = 5340s
        assertEquals(2100L, summary.totalSeconds)
        assertEquals(2100L, summary.days.last().totalSeconds)
        assertEquals(3, summary.totalSessions)
    }

    @Test
    fun `sleep audio quality filter allows heavy rain and march rain without false positives`() {
        assertTrue(
            SleepAudioQualityFilter.isSoothingForSleep(
                title = "Heavy Rain on Tin Roof",
                tagsOrMeta = "nature rain sleep",
                durationSeconds = 420.0
            )
        )
        assertTrue(
            SleepAudioQualityFilter.isSoothingForSleep(
                title = "Soft Rain in March Evening",
                tagsOrMeta = "nature rain calm",
                durationSeconds = 360.0
            )
        )
        assertFalse(
            SleepAudioQualityFilter.isSoothingForSleep(
                title = "Military March Brass Band",
                tagsOrMeta = "parade brass",
                durationSeconds = 300.0
            )
        )
    }

    @Test
    fun `lucene sanitizer strips syntax operators and custom mix json encoding preserves commas`() {
        assertEquals(
            "Rain 2025 Soft Calm Wind",
            SoundRepositoryImpl.sanitizeLuceneQuery("Rain (2025): Soft + Calm / Wind? \"~*\"")
        )

        val idsWithComma = listOf("ia_rain,storm_01", "inst_slow_piano", "wm_wind_2")
        val encoded = SoundRepositoryImpl.encodeCustomMixIds(idsWithComma)
        assertTrue(encoded.startsWith("["))
        assertEquals(idsWithComma, SoundRepositoryImpl.decodeCustomMixIds(encoded))
        assertEquals(
            listOf("legacy_a", "legacy_b"),
            SoundRepositoryImpl.decodeCustomMixIds("legacy_a, legacy_b")
        )
    }

    @Test
    fun `category mix fractions match merged category durations when tracks overlap`() {
        val now = 1_765_400_000_000L
        val start = now - 3_600_000L
        // Two overlapping 30m Instrumental tracks (merged = 30m) + one 30m Rain track (merged = 30m)
        val sessions = listOf(
            UsageSession(1, "inst_slow_piano", "Slow Piano", "Instrumental", startedAtMillis = start, durationSeconds = 1800L),
            UsageSession(2, "inst_celestial_harp", "Sleep Harp", "Instrumental", startedAtMillis = start, durationSeconds = 1800L),
            UsageSession(3, "ambient_gentle_rain", "Gentle Rain", "Rain", startedAtMillis = start, durationSeconds = 1800L)
        )
        val summary = SleepStatsCalculator.buildWeeklySummary(sessions, referenceNowMillis = now)
        val instrumental = summary.categories.first { it.category == "Instrumental" }
        val rain = summary.categories.first { it.category == "Rain" }
        assertEquals(1800L, instrumental.totalSeconds)
        assertEquals(1800L, rain.totalSeconds)
        assertEquals(0.5f, instrumental.fraction, 0.001f)
        assertEquals(0.5f, rain.fraction, 0.001f)
    }

    @Test
    fun `cache filename sanitizer strips path traversal and inferCategory uses track metadata`() {
        val sanitized = SoundRepositoryImpl.sanitizeCacheFileName("ia_../../bad:id?123")
        assertFalse(sanitized.contains('/'))
        assertFalse(sanitized.contains(".."))
        assertEquals("ia_______bad_id_123", sanitized)
        assertFalse(SoundRepositoryImpl.sanitizeCacheFileName("../../etc/passwd").contains(".."))

        assertEquals(
            "Campfire",
            SoundRepositoryImpl.inferCategory("Cozy Fireplace Crackling", "Field Recordist", source = "wikimedia")
        )
        assertEquals(
            "Rain",
            SoundRepositoryImpl.inferCategory("Gentle Evening Rain", "NatureAudio", source = "openverse")
        )
        assertEquals(
            "Instrumental",
            SoundRepositoryImpl.inferCategory("Moonlight Nocturne", "Solo Piano", source = "archive")
        )
    }

    @Test
    fun `matchesAnyTag ignores license badges and enforces word boundaries`() {
        val radioStation = SoundEntity(
            id = "rb_sleep_fm",
            displayName = "Midnight Calm FM",
            category = "Instrumental",
            source = "radiobrowser",
            iconName = "music_note",
            license = "24/7 Live Stream",
            attributionRequired = false,
            attributionText = "Midnight Calm FM (Germany • MP3 • ambient,piano)"
        )
        assertFalse(SleepAudioQualityFilter.matchesAnyTag(radioStation, setOf("ocean_water")))
        assertFalse(SleepAudioQualityFilter.matchesAnyTag(radioStation, setOf("natural")))
        assertTrue(SleepAudioQualityFilter.matchesAnyTag(radioStation, setOf("live_radio")))
        assertTrue(SleepAudioQualityFilter.matchesAnyTag(radioStation, setOf("instrumental")))

        val substringTrap = SoundEntity(
            id = "ia_trap",
            displayName = "Four Season Delivery Research",
            category = "Sleep Music",
            source = "archive",
            iconName = "music_note",
            license = "Full Track • 4m 00s",
            attributionRequired = false,
            attributionText = "Calm ambient session"
        )
        assertFalse(SleepAudioQualityFilter.matchesAnyTag(substringTrap, setOf("ocean_water")))
        assertFalse(SleepAudioQualityFilter.matchesAnyTag(substringTrap, setOf("live_radio")))
    }

    @Test
    fun `internal sound and category lookups are safe under Turkish locale`() {
        val original = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr-TR"))
            assertEquals(
                NoiseType.PINK,
                NoiseGenerator.resolveNoiseTypeForSoundId("DSP_PINK_NOISE", "PINK NOISE")
            )
            assertEquals(
                NoiseType.PIANO_SLEEP,
                NoiseGenerator.resolveNoiseTypeForSoundId("INST_SLOW_PIANO", "INSTRUMENTAL")
            )
            assertEquals(
                NoiseType.RAIN,
                NoiseGenerator.resolveNoiseTypeForSoundId("AMBIENT_GENTLE_RAIN", "RAIN")
            )
            assertEquals(
                "Instrumental",
                SoundRepositoryImpl.inferCategory("NIGHT PIANO", "INSTRUMENTAL", source = "archive")
            )
            assertEquals(
                "City Ambience",
                SoundRepositoryImpl.inferCategory("QUIET CITY NIGHT", "FIELD RECORDING", source = "wikimedia")
            )
        } finally {
            java.util.Locale.setDefault(original)
        }
    }

    @Test
    fun `overnight sessions split accurately across midnight and clip to the 7-day window`() {
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.YEAR, 2026)
            set(java.util.Calendar.MONTH, java.util.Calendar.DECEMBER)
            set(java.util.Calendar.DAY_OF_MONTH, 21)
            set(java.util.Calendar.HOUR_OF_DAY, 12)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val referenceNow = cal.timeInMillis

        val todayMidnight = (cal.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis

        val weekStartMidnight = (cal.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
            add(java.util.Calendar.DAY_OF_YEAR, -6)
        }.timeInMillis

        val sessions = listOf(
            // 8-hour session starting yesterday at 11:30 PM -> 30m yesterday + 7h 30m today
            UsageSession(
                id = 1,
                soundId = "ambient_gentle_rain",
                soundName = "Gentle Rain",
                category = "Rain",
                startedAtMillis = todayMidnight - 30L * 60L * 1000L,
                durationSeconds = 8L * 3600L,
                completedWithTimer = true
            ),
            // 2-hour session starting 1 hour before the 7-day window -> 1h clipped into day 0
            UsageSession(
                id = 2,
                soundId = "dsp_brown_noise",
                soundName = "Brown Noise",
                category = "Brown Noise",
                startedAtMillis = weekStartMidnight - 3600L * 1000L,
                durationSeconds = 2L * 3600L,
                completedWithTimer = false
            )
        )

        val summary = SleepStatsCalculator.buildWeeklySummary(sessions, referenceNowMillis = referenceNow)
        assertEquals(7, summary.days.size)
        assertEquals(3600L, summary.days[0].totalSeconds) // 1h clipped into first day of window
        assertEquals(1800L, summary.days[5].totalSeconds) // 30m yesterday
        assertEquals(27_000L, summary.days[6].totalSeconds) // 7h 30m today
        assertEquals(3600L + 8L * 3600L, summary.totalSeconds)
        assertEquals(2, summary.totalSessions)
        assertEquals(1, summary.timerCompletedCount)
    }

    @Test
    fun `buildArchiveSoundId produces distinct ids when identifiers share the same 24-char prefix`() {
        val idA = SoundRepositoryImpl.buildArchiveSoundId(
            identifier = "ambient_sleep_piano_vol_01_part_a",
            fileName = "track01.mp3"
        )
        val idB = SoundRepositoryImpl.buildArchiveSoundId(
            identifier = "ambient_sleep_piano_vol_01_part_b",
            fileName = "track01.mp3"
        )
        assertTrue(idA.startsWith("ia_") && idA.length == 19)
        assertTrue(idB.startsWith("ia_") && idB.length == 19)
        assertTrue("Expected distinct Archive IDs for shared 24-char prefix", idA != idB)
        assertEquals(idA, SoundRepositoryImpl.buildArchiveSoundId("ambient_sleep_piano_vol_01_part_a", "track01.mp3"))
    }

    @Test
    fun `studio pass clamps backward clock manipulation and handles expiration cleanly`() {
        val now = 1_800_000_000_000L
        val oneHour = 60L * 60L * 1000L
        val oneDay = StudioPassPolicy.STUDIO_PASS_DURATION_MILLIS

        val granted = StudioPassPolicy.computeGrantedPassUntil(now)
        assertEquals(now + oneDay, granted)
        assertTrue(StudioPassPolicy.isStudioPassActive(granted, now))
        assertEquals(oneDay, StudioPassPolicy.remainingStudioPassMillis(granted, now))
        assertEquals("24h", StudioPassPolicy.formatRemainingCompact(oneDay))
        assertEquals("45m", StudioPassPolicy.formatRemainingCompact(45L * 60L * 1000L))
        assertEquals("1m", StudioPassPolicy.formatRemainingCompact(10_000L))
        assertEquals("0m", StudioPassPolicy.formatRemainingCompact(0L))

        // Stored timestamp far in the future (e.g., clock rolled back 10 days) is clamped to now + 24h
        val rolledBackStored = now + 10L * oneDay
        assertEquals(now + oneDay, StudioPassPolicy.clampStudioPassUntil(rolledBackStored, now))
        assertEquals(oneDay, StudioPassPolicy.remainingStudioPassMillis(rolledBackStored, now))

        // Expired pass returns 0L and inactive
        val expired = now - oneHour
        assertEquals(0L, StudioPassPolicy.clampStudioPassUntil(expired, now))
        assertEquals(0L, StudioPassPolicy.remainingStudioPassMillis(expired, now))
        assertFalse(StudioPassPolicy.isStudioPassActive(expired, now))
        assertFalse(StudioPassPolicy.isStudioPassActive(now, now))
    }

    @Test
    fun `studio pass soft gates keep core features free and unlock extras when active`() {
        // Timers: 15/30/45/60 free; 90/120/480 gated
        listOf(15, 30, 45, 60).forEach { min ->
            assertFalse("Timer $min should be free", StudioPassPolicy.isSleepTimerLocked(min, isPassActive = false))
            assertFalse("Timer $min should be unlocked with pass", StudioPassPolicy.isSleepTimerLocked(min, isPassActive = true))
        }
        listOf(90, 120, 480).forEach { min ->
            assertTrue("Timer $min should be locked without pass", StudioPassPolicy.isSleepTimerLocked(min, isPassActive = false))
            assertFalse("Timer $min should be unlocked with pass", StudioPassPolicy.isSleepTimerLocked(min, isPassActive = true))
        }

        // Saved slots: first slot free, >=1 gated without pass
        assertTrue(StudioPassPolicy.canSaveAdditionalSlot(existingCount = 0, isPassActive = false))
        assertFalse(StudioPassPolicy.canSaveAdditionalSlot(existingCount = 1, isPassActive = false))
        assertFalse(StudioPassPolicy.canSaveAdditionalSlot(existingCount = 5, isPassActive = false))
        assertTrue(StudioPassPolicy.canSaveAdditionalSlot(existingCount = 5, isPassActive = true))

        // Visual extras: Midnight Aurora free; other aurora themes and photo backdrops gated
        assertFalse(StudioPassPolicy.isThemeLocked(SleepGradientTheme.MIDNIGHT_AURORA, isPassActive = false))
        assertTrue(StudioPassPolicy.isThemeLocked(SleepGradientTheme.DEEP_ABYSS, isPassActive = false))
        assertTrue(StudioPassPolicy.isThemeLocked(SleepGradientTheme.WARM_EMBER, isPassActive = false))
        assertTrue(StudioPassPolicy.isThemeLocked(SleepGradientTheme.LUNAR_INDIGO, isPassActive = false))
        SleepGradientTheme.entries.forEach { theme ->
            assertFalse(StudioPassPolicy.isThemeLocked(theme, isPassActive = true))
        }
        assertTrue(StudioPassPolicy.isPhotoBackdropLocked(isPassActive = false))
        assertFalse(StudioPassPolicy.isPhotoBackdropLocked(isPassActive = true))
    }

    @Test
    fun `dsp noise processor handles NaN and infinite parameters safely`() {
        val processor = DspNoiseProcessor()
        val buf = FloatArray(512)
        processor.processBlock(
            output = buf,
            color = SynthNoiseColor.PINK,
            targetHpfHz = Float.NaN,
            targetLpfHz = Float.POSITIVE_INFINITY,
            targetGain = Float.NaN
        )
        for (sample in buf) {
            assertTrue("Expected finite sample when inputs are NaN/Infinity", sample.isFinite())
            assertTrue("Expected bounded sample in [-1, 1]", sample in -1.0f..1.0f)
        }
    }

    @Test
    fun `sleep stats calculator handles extreme durationSeconds without Long overflow`() {
        val now = 1_800_000_000_000L
        val hugeSession = UsageSession(
            id = 1,
            soundId = "rain",
            soundName = "Gentle Rain",
            category = "Rain",
            startedAtMillis = now - 60_000L,
            durationSeconds = Long.MAX_VALUE
        )
        val mergedSeconds = SleepStatsCalculator.computeMergedDurationSeconds(listOf(hugeSession))
        assertTrue("Expected non-negative merged duration without overflow", mergedSeconds > 0L)
        val summary = SleepStatsCalculator.buildWeeklySummary(listOf(hugeSession), referenceNowMillis = now)
        assertTrue("Expected non-negative weekly totalSeconds without overflow", summary.totalSeconds > 0L)
    }

    @Test
    fun `stereo dsp noise processor produces decorrelated bounded stereo output with wave LFO`() {
        val processor = StereoDspNoiseProcessor()
        val left = FloatArray(1024)
        val right = FloatArray(1024)
        var diffSum = 0.0
        repeat(6) {
            processor.processStereoBlock(
                leftOut = left,
                rightOut = right,
                color = SynthNoiseColor.PINK,
                targetHpfHz = 60f,
                targetLpfHz = 2800f,
                targetGain = 0.75f,
                waveLfoEnabled = true
            )
            for (i in left.indices) {
                assertTrue("Left sample must be finite", left[i].isFinite())
                assertTrue("Right sample must be finite", right[i].isFinite())
                assertTrue("Left sample must be bounded", left[i] in -1.0f..1.0f)
                assertTrue("Right sample must be bounded", right[i] in -1.0f..1.0f)
                diffSum += kotlin.math.abs(left[i] - right[i])
            }
        }
        assertTrue("Stereo channels must be decorrelated (diffSum=$diffSum)", diffSum > 1.0)
    }

    @Test
    fun `shouldHoldPlaybackWakeLock releases WakeLock when paused with frozen timer`() {
        assertFalse(
            "Paused audio with pauseTimerWhenAudioPaused=true must not hold WakeLock",
            ExoPlayerMixer.shouldHoldPlaybackWakeLock(
                externalSynthActive = true,
                isActivelyPlaying = false,
                remainingTimerSeconds = 3600L,
                pauseTimerWhenAudioPaused = true
            )
        )
        assertTrue(
            "Paused audio with pauseTimerWhenAudioPaused=false must keep WakeLock for timer completion",
            ExoPlayerMixer.shouldHoldPlaybackWakeLock(
                externalSynthActive = false,
                isActivelyPlaying = false,
                remainingTimerSeconds = 120L,
                pauseTimerWhenAudioPaused = false
            )
        )
        assertTrue(
            "Actively playing DSP synth must hold WakeLock",
            ExoPlayerMixer.shouldHoldPlaybackWakeLock(
                externalSynthActive = true,
                isActivelyPlaying = true,
                remainingTimerSeconds = 0L,
                pauseTimerWhenAudioPaused = true
            )
        )
        assertFalse(
            "Idle playback with no timer must not hold WakeLock",
            ExoPlayerMixer.shouldHoldPlaybackWakeLock(
                externalSynthActive = false,
                isActivelyPlaying = false,
                remainingTimerSeconds = 0L,
                pauseTimerWhenAudioPaused = true
            )
        )
    }

    @Test
    fun `shouldKeepAliveOnTaskRemoved stops when user-paused without keep-alive`() {
        assertTrue(
            PlaybackService.shouldKeepAliveOnTaskRemoved(
                activeCount = 2,
                isStopping = false,
                isPlaying = true,
                keepAliveWhenPaused = false
            )
        )
        assertFalse(
            PlaybackService.shouldKeepAliveOnTaskRemoved(
                activeCount = 2,
                isStopping = false,
                isPlaying = false,
                keepAliveWhenPaused = false
            )
        )
        assertTrue(
            PlaybackService.shouldKeepAliveOnTaskRemoved(
                activeCount = 1,
                isStopping = false,
                isPlaying = false,
                keepAliveWhenPaused = true
            )
        )
        assertFalse(
            PlaybackService.shouldKeepAliveOnTaskRemoved(
                activeCount = 0,
                isStopping = false,
                isPlaying = true,
                keepAliveWhenPaused = true
            )
        )
    }

    @Test
    fun `ActiveSessionMeta excludes paused time from effective listening duration`() {
        val meta = ActiveSessionMeta(
            soundId = "ambient_gentle_rain",
            soundName = "Gentle Rain",
            category = "Rain",
            startedAtMillis = 1_000_000L,
            activeSegmentStartElapsedMs = 10_000L
        )
        assertEquals(5L, meta.effectiveDurationSeconds(15_000L))
        meta.onPauseChanged(paused = true, nowElapsedMs = 15_000L)
        // 6 hours paused must not accrue listening time
        assertEquals(5L, meta.effectiveDurationSeconds(15_000L + 6L * 3600L * 1000L))
        // Resume and listen 4 more seconds
        meta.onPauseChanged(paused = false, nowElapsedMs = 15_000L + 6L * 3600L * 1000L)
        assertEquals(9L, meta.effectiveDurationSeconds(19_000L + 6L * 3600L * 1000L))
    }
}
