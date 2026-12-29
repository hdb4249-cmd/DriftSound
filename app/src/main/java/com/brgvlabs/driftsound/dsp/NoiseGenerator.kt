package com.brgvlabs.driftsound.dsp

import android.content.Context
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

/**
 * On-device stereo procedural DSP audio synthesizer.
 * Produces rich, warm 32-second stereo 16-bit PCM WAV loops with 2.0-second equal-power
 * overlap-add crossfades across nature soundscapes, noise colors, and slow instrumental sleep music.
 */
enum class NoiseType {
    WHITE,
    PINK,
    BROWN,
    RAIN,
    OCEAN,
    THUNDER,
    FOREST,
    FAN,
    CAMPFIRE,
    CRICKETS,
    CITY,
    TRAIN,
    PIANO_SLEEP,
    GUITAR_SLEEP,
    HARP_SLEEP,
    CELLO_SLEEP,
    FLUTE_SLEEP,
    SINGING_BOWLS,
    MUSIC_BOX,
    KALIMBA,
    AMBIENT_PAD,
    WIND_CHIMES,
    HEAVY_RAIN_TENT,
    BABBLING_BROOK,
    CAT_PURR,
    AIRPLANE_CABIN,
    VINYL_CRACKLE,
    DELTA_BINAURAL
}

object NoiseGenerator {

    internal const val SAMPLE_RATE = 32000
    private const val CHANNELS = 2
    private const val DURATION_SECONDS = 32
    private const val CROSSFADE_SAMPLES = SAMPLE_RATE * 2 // 2.0s equal-power crossfade for silky loop seam
    private const val WAV_HEADER_BYTES = 44L
    private const val EXPECTED_WAV_BYTES = WAV_HEADER_BYTES + (SAMPLE_RATE * DURATION_SECONDS * CHANNELS * 2L)

    private const val CACHE_PREFIX = "dsp_v5_stereo_"
    private const val STREAM_CHUNK_FRAMES = 4096 // 16KB per chunk (4096 frames * 4 bytes)
    private const val STALE_TMP_AGE_MS = 60_000L

    private val typeLocks = ConcurrentHashMap<NoiseType, Any>()
    private val cacheLock = java.util.concurrent.locks.ReentrantReadWriteLock(true)
    private val renderPermits = Semaphore(2, true)

    fun getOrGenerateNoiseFile(context: Context, type: NoiseType): File {
        val readLock = cacheLock.readLock()
        readLock.lock()
        try {
            val lock = typeLocks.computeIfAbsent(type) { Any() }
            synchronized(lock) {
                val dir = File(context.filesDir, "dsp_audio").apply { if (!exists()) mkdirs() }
                val fileName = "${CACHE_PREFIX}${type.name.lowercase(Locale.ROOT)}.wav"
                val noiseFile = File(dir, fileName)

                // Only reuse a cached file if its byte size, RIFF/WAVE header, AND PCM samples pass integrity checks
                if (isValidStereoWavFile(noiseFile)) {
                    return noiseFile
                }
                if (noiseFile.exists()) {
                    noiseFile.delete()
                }

                // Clean up older v2 / v3 / v4 files so previous renders are never reused
                listOf(
                    "dsp_v2_${type.name.lowercase(Locale.ROOT)}.wav",
                    "dsp_v3_stereo_${type.name.lowercase(Locale.ROOT)}.wav",
                    "dsp_v4_stereo_${type.name.lowercase(Locale.ROOT)}.wav"
                ).forEach { oldName ->
                    val legacy = File(dir, oldName)
                    if (legacy.exists()) legacy.delete()
                }

                val tempFile = File(dir, "$fileName.tmp")
                if (tempFile.exists()) tempFile.delete()

                // Cap concurrent full-length WAV renders to avoid memory spikes on low-RAM devices
                renderPermits.acquire()
                try {
                    val (left, right, totalFrames) = renderStereoInPlace(type, DURATION_SECONDS)
                    writeStereoWavStreaming(tempFile, left, right, totalFrames, SAMPLE_RATE)
                } finally {
                    renderPermits.release()
                }

                if (!isValidStereoWavFile(tempFile)) {
                    tempFile.delete()
                    throw IllegalStateException("Generated WAV failed integrity validation for $type")
                }
                if (tempFile.renameTo(noiseFile)) {
                    return noiseFile
                }
                // Fallback copy if rename across filesystems fails
                tempFile.copyTo(noiseFile, overwrite = true)
                tempFile.delete()
                return noiseFile
            }
        } finally {
            readLock.unlock()
        }
    }

    /**
     * Removes a cached generated WAV (and any leftover temp file) for a specific sound type so
     * a corrupted file can never persist across retries or restarts.
     */
    fun deleteCachedFile(context: Context, type: NoiseType) {
        val readLock = cacheLock.readLock()
        readLock.lock()
        try {
            val lock = typeLocks.computeIfAbsent(type) { Any() }
            synchronized(lock) {
                val dir = File(context.filesDir, "dsp_audio")
                if (!dir.exists()) return
                val baseName = "${CACHE_PREFIX}${type.name.lowercase(Locale.ROOT)}.wav"
                File(dir, baseName).takeIf { it.exists() }?.delete()
                File(dir, "$baseName.tmp").takeIf { it.exists() }?.delete()
            }
        } finally {
            readLock.unlock()
        }
    }

    /**
     * Safely deletes all generated DSP audio files while holding the exclusive cache write lock,
     * preventing races with concurrent WAV renders or pre-warm tasks.
     */
    fun clearAllCachedFiles(context: Context) {
        val writeLock = cacheLock.writeLock()
        writeLock.lock()
        try {
            val dir = File(context.filesDir, "dsp_audio")
            if (dir.exists()) {
                dir.listFiles()?.forEach { it.delete() }
            }
        } finally {
            writeLock.unlock()
        }
    }

    /**
     * Startup hygiene sweep: deletes any temp files, outdated dsp_v2/v3 WAVs, and any current
     * WAV files that fail header/size/PCM integrity checks.
     */
    fun cleanupStaleAudioFiles(context: Context) {
        val writeLock = cacheLock.writeLock()
        writeLock.lock()
        try {
            val dir = File(context.filesDir, "dsp_audio")
            if (!dir.exists()) return
            val nowMs = System.currentTimeMillis()
            dir.listFiles()?.forEach { file ->
                val name = file.name
                val shouldDelete = when {
                    name.endsWith(".tmp") -> (nowMs - file.lastModified()) >= STALE_TMP_AGE_MS
                    !name.startsWith(CACHE_PREFIX) -> true
                    !isValidStereoWavFile(file) -> true
                    else -> false
                }
                if (shouldDelete) {
                    file.delete()
                }
            }
        } finally {
            writeLock.unlock()
        }
    }

    /**
     * Strictly validates a generated stereo 32kHz 16-bit PCM WAV file:
     * checks exact size, RIFF/WAVE/fmt/data header fields, and verifies PCM payload is not all-zero.
     */
    fun isValidStereoWavFile(file: File, expectedBytes: Long = EXPECTED_WAV_BYTES): Boolean {
        if (!file.exists() || !file.isFile || file.length() != expectedBytes) return false
        return try {
            val header = ByteArray(44)
            FileInputStream(file).use { input ->
                if (input.read(header) != 44) return false
            }
            if (String(header, 0, 4, Charsets.US_ASCII) != "RIFF") return false
            if (String(header, 8, 4, Charsets.US_ASCII) != "WAVE") return false
            if (String(header, 12, 4, Charsets.US_ASCII) != "fmt ") return false
            if (String(header, 36, 4, Charsets.US_ASCII) != "data") return false

            val audioFormat = readLittleEndianU16(header, 20)
            val channels = readLittleEndianU16(header, 22)
            val sampleRate = readLittleEndianU32(header, 24)
            val bitsPerSample = readLittleEndianU16(header, 34)
            val dataSize = readLittleEndianU32(header, 40)

            val expectedDataLen = expectedBytes - WAV_HEADER_BYTES
            if (audioFormat != 1 || channels != CHANNELS || sampleRate != SAMPLE_RATE.toLong() ||
                bitsPerSample != 16 || dataSize != expectedDataLen
            ) {
                return false
            }

            // Lightweight PCM sanity scan: sample 32 evenly spaced frames to catch zeroed-out disk corruption
            var nonZeroFound = false
            RandomAccessFile(file, "r").use { raf ->
                val totalFrames = expectedDataLen / (CHANNELS * 2L)
                val stepFrames = (totalFrames / 32L).coerceAtLeast(1L)
                val frameBuf = ByteArray(4)
                var f = stepFrames / 2L
                while (f < totalFrames && !nonZeroFound) {
                    raf.seek(WAV_HEADER_BYTES + f * 4L)
                    if (raf.read(frameBuf) == 4) {
                        if (frameBuf[0].toInt() != 0 || frameBuf[1].toInt() != 0 ||
                            frameBuf[2].toInt() != 0 || frameBuf[3].toInt() != 0
                        ) {
                            nonZeroFound = true
                        }
                    }
                    f += stepFrames
                }
            }
            nonZeroFound
        } catch (_: Exception) {
            false
        }
    }

    /**
     * General WAV header check for downloaded remote WAV files (arbitrary duration/channels).
     */
    fun isValidWavHeader(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 44L) return false
        return try {
            val header = ByteArray(44)
            FileInputStream(file).use { input ->
                if (input.read(header) != 44) return false
            }
            val riff = String(header, 0, 4, Charsets.US_ASCII) == "RIFF"
            val wave = String(header, 8, 4, Charsets.US_ASCII) == "WAVE"
            val fmt = String(header, 12, 4, Charsets.US_ASCII) == "fmt "
            val format = readLittleEndianU16(header, 20)
            val channels = readLittleEndianU16(header, 22)
            val sampleRate = readLittleEndianU32(header, 24)
            riff && wave && fmt && (format == 1 || format == 3) &&
                channels in 1..8 && sampleRate in 8000L..192000L
        } catch (_: Exception) {
            false
        }
    }

    private fun readLittleEndianU16(buf: ByteArray, offset: Int): Int {
        return (buf[offset].toInt() and 0xFF) or ((buf[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readLittleEndianU32(buf: ByteArray, offset: Int): Long {
        return (buf[offset].toLong() and 0xFFL) or
            ((buf[offset + 1].toLong() and 0xFFL) shl 8) or
            ((buf[offset + 2].toLong() and 0xFFL) shl 16) or
            ((buf[offset + 3].toLong() and 0xFFL) shl 24)
    }

    /**
     * Pure-Kotlin stereo DSP renderer used both for WAV generation and automated audio
     * integrity unit tests (NaN, DC offset, clipping, loop seam, and spectral cleanliness).
     */
    internal fun renderStereoFrames(
        type: NoiseType,
        durationSeconds: Int = DURATION_SECONDS
    ): Pair<FloatArray, FloatArray> {
        val (left, right, totalFrames) = renderStereoInPlace(type, durationSeconds)
        return Pair(left.copyOf(totalFrames), right.copyOf(totalFrames))
    }

    private fun renderStereoInPlace(
        type: NoiseType,
        durationSeconds: Int
    ): Triple<FloatArray, FloatArray, Int> {
        val totalFrames = SAMPLE_RATE * durationSeconds
        val crossfade = CROSSFADE_SAMPLES.coerceAtMost(totalFrames / 4)
        val rawFrames = totalFrames + crossfade
        val left = FloatArray(rawFrames)
        val right = FloatArray(rawFrames)

        when (type) {
            NoiseType.WHITE -> fillStereoWhiteNoise(left, right)
            NoiseType.PINK -> fillStereoPinkNoise(left, right)
            NoiseType.BROWN -> fillStereoBrownNoise(left, right)
            NoiseType.RAIN -> fillStereoRain(left, right)
            NoiseType.OCEAN -> fillStereoOcean(left, right)
            NoiseType.THUNDER -> fillStereoThunder(left, right)
            NoiseType.FOREST -> fillStereoForest(left, right)
            NoiseType.FAN -> fillStereoFan(left, right)
            NoiseType.CAMPFIRE -> fillStereoCampfire(left, right)
            NoiseType.CRICKETS -> fillStereoCrickets(left, right)
            NoiseType.CITY -> fillStereoCity(left, right)
            NoiseType.TRAIN -> fillStereoTrain(left, right)
            NoiseType.PIANO_SLEEP -> fillSlowPiano(left, right)
            NoiseType.GUITAR_SLEEP -> fillSoftAcousticGuitar(left, right)
            NoiseType.HARP_SLEEP -> fillCelestialHarp(left, right)
            NoiseType.CELLO_SLEEP -> fillDeepCelloLullaby(left, right)
            NoiseType.FLUTE_SLEEP -> fillBambooFlute(left, right)
            NoiseType.SINGING_BOWLS -> fillSingingBowls(left, right)
            NoiseType.MUSIC_BOX -> fillMusicBox(left, right)
            NoiseType.KALIMBA -> fillKalimba(left, right)
            NoiseType.AMBIENT_PAD -> fillWarmAmbientPad(left, right)
            NoiseType.WIND_CHIMES -> fillSoftWindChimes(left, right)
            NoiseType.HEAVY_RAIN_TENT -> fillHeavyRainTent(left, right)
            NoiseType.BABBLING_BROOK -> fillBabblingBrook(left, right)
            NoiseType.CAT_PURR -> fillCozyCatPurr(left, right)
            NoiseType.AIRPLANE_CABIN -> fillAirplaneCabin(left, right)
            NoiseType.VINYL_CRACKLE -> fillVinylCrackle(left, right)
            NoiseType.DELTA_BINAURAL -> fillDeltaBinaural(left, right)
        }

        // Remove any DC offset and sanitize non-finite values before crossfade
        applyDcBlocker(left)
        applyDcBlocker(right)

        // Apply 2.0s equal-power overlap-add crossfade on both channels so loop seam is inaudible
        for (i in 0 until crossfade) {
            val frac = i.toDouble() / crossfade.toDouble()
            val fadeIn = sin(frac * (PI / 2.0)).toFloat()
            val fadeOut = cos(frac * (PI / 2.0)).toFloat()
            left[i] = left[i] * fadeIn + left[totalFrames + i] * fadeOut
            right[i] = right[i] * fadeIn + right[totalFrames + i] * fadeOut
        }

        // Gentle peak normalization + soft-knee tanh limiting in-place to minimize peak heap
        var peak = 0.001f
        for (i in 0 until totalFrames) {
            val al = abs(left[i])
            val ar = abs(right[i])
            if (al > peak) peak = al
            if (ar > peak) peak = ar
        }
        val gain = (0.78f / peak).coerceAtMost(1.8f)

        for (i in 0 until totalFrames) {
            val sl = left[i] * gain
            val sr = right[i] * gain
            left[i] = if (sl.isFinite()) (tanh(sl * 0.92).toFloat() / 0.92f).coerceIn(-0.96f, 0.96f) else 0f
            right[i] = if (sr.isFinite()) (tanh(sr * 0.92).toFloat() / 0.92f).coerceIn(-0.96f, 0.96f) else 0f
        }
        return Triple(left, right, totalFrames)
    }

    private fun applyDcBlocker(buf: FloatArray) {
        var prevX = 0f
        var prevY = 0f
        val r = 0.9990f
        for (i in buf.indices) {
            val raw = buf[i]
            val x = if (raw.isFinite()) raw else 0f
            val y = x - prevX + r * prevY
            prevX = x
            prevY = y
            buf[i] = y
        }
    }

    fun resolveNoiseTypeForSoundId(soundId: String, category: String): NoiseType {
        val cat = category.trim().lowercase(Locale.ROOT)
        val id = soundId.trim().lowercase(Locale.ROOT)
        return when {
            "music_box" in id || "music box" in id -> NoiseType.MUSIC_BOX
            "kalimba" in id -> NoiseType.KALIMBA
            "ambient_pad" in id || "warm_pad" in id -> NoiseType.AMBIENT_PAD
            "wind_chimes" in id || "chime" in id -> NoiseType.WIND_CHIMES
            "rain_tent" in id || "heavy_rain" in id || "tent" in id -> NoiseType.HEAVY_RAIN_TENT
            "brook" in id || "stream" in id || "river" in id -> NoiseType.BABBLING_BROOK
            "cat_purr" in id || "purr" in id -> NoiseType.CAT_PURR
            "airplane" in id || "cabin" in id -> NoiseType.AIRPLANE_CABIN
            "vinyl" in id || "record" in id -> NoiseType.VINYL_CRACKLE
            "delta" in id || "binaural" in id || cat == "binaural" -> NoiseType.DELTA_BINAURAL
            "piano" in id -> NoiseType.PIANO_SLEEP
            "guitar" in id -> NoiseType.GUITAR_SLEEP
            "harp" in id -> NoiseType.HARP_SLEEP
            "cello" in id || "strings" in id -> NoiseType.CELLO_SLEEP
            "flute" in id -> NoiseType.FLUTE_SLEEP
            "bowl" in id || "tibetan" in id -> NoiseType.SINGING_BOWLS
            cat == "instrumental" -> NoiseType.PIANO_SLEEP
            cat == "white noise" -> NoiseType.WHITE
            cat == "pink noise" -> NoiseType.PINK
            cat == "brown noise" -> NoiseType.BROWN
            cat == "water" -> NoiseType.BABBLING_BROOK
            cat == "ambient" -> NoiseType.AIRPLANE_CABIN
            cat == "train" || "train" in id || "rail" in id -> NoiseType.TRAIN
            cat == "rain" || "rain" in id -> NoiseType.RAIN
            cat == "ocean" || "ocean" in id || "wave" in id -> NoiseType.OCEAN
            cat == "thunder" || "thunder" in id || "storm" in id -> NoiseType.THUNDER
            cat == "forest" || "forest" in id || "wind" in id -> NoiseType.FOREST
            cat == "fan" || "fan" in id -> NoiseType.FAN
            cat == "campfire" || "campfire" in id || "fire" in id -> NoiseType.CAMPFIRE
            cat == "night crickets" || "cricket" in id -> NoiseType.CRICKETS
            cat == "city ambience" || "city" in id -> NoiseType.CITY
            "white" in id -> NoiseType.WHITE
            "brown" in id -> NoiseType.BROWN
            else -> NoiseType.PINK
        }
    }

    private fun nextGaussian(rng: Random): Float {
        val u1 = rng.nextFloat().coerceAtLeast(1e-6f)
        val u2 = rng.nextFloat()
        return (sqrt(-2.0 * ln(u1.toDouble())) * cos(2.0 * PI * u2)).toFloat()
    }

    private fun fillPinkChannel(out: FloatArray, seed: Int, gain: Float = 0.09f) {
        val rng = Random(seed)
        val b = FloatArray(7)
        for (i in out.indices) {
            val white = nextGaussian(rng) * 0.55f
            b[0] = 0.99886f * b[0] + white * 0.0555179f
            b[1] = 0.99332f * b[1] + white * 0.0750759f
            b[2] = 0.96900f * b[2] + white * 0.1538520f
            b[3] = 0.86650f * b[3] + white * 0.3104856f
            b[4] = 0.55000f * b[4] + white * 0.5329522f
            b[5] = -0.7616f * b[5] - white * 0.0168980f
            val pink = (b[0] + b[1] + b[2] + b[3] + b[4] + b[5] + b[6] + white * 0.5362f) * gain
            b[6] = white * 0.115926f
            out[i] = pink
        }
    }

    private fun fillStereoWhiteNoise(left: FloatArray, right: FloatArray) {
        val rngL = Random(101)
        val rngR = Random(102)
        var lpL = 0f
        var lpR = 0f
        for (i in left.indices) {
            // Soft ~7kHz silky roll-off so white noise feels velvety, never harsh
            lpL += 0.42f * (nextGaussian(rngL) * 0.16f - lpL)
            lpR += 0.42f * (nextGaussian(rngR) * 0.16f - lpR)
            left[i] = lpL * 0.80f + lpR * 0.20f
            right[i] = lpR * 0.80f + lpL * 0.20f
        }
    }

    private fun fillStereoPinkNoise(left: FloatArray, right: FloatArray) {
        fillPinkChannel(left, 201)
        fillPinkChannel(right, 202)
        for (i in left.indices) {
            val l = left[i]
            val r = right[i]
            left[i] = l * 0.78f + r * 0.22f
            right[i] = r * 0.78f + l * 0.22f
        }
    }

    private fun fillStereoBrownNoise(left: FloatArray, right: FloatArray) {
        val rngL = Random(301)
        val rngR = Random(302)
        var lastL = 0f
        var lastR = 0f
        for (i in left.indices) {
            lastL = (lastL + 0.018f * nextGaussian(rngL) * 0.5f) / 1.018f
            lastR = (lastR + 0.018f * nextGaussian(rngR) * 0.5f) / 1.018f
            left[i] = (lastL * 0.82f + lastR * 0.18f) * 2.5f
            right[i] = (lastR * 0.82f + lastL * 0.18f) * 2.5f
        }
    }

    private fun fillStereoRain(left: FloatArray, right: FloatArray) {
        fillPinkChannel(left, 401, gain = 0.085f)
        fillPinkChannel(right, 402, gain = 0.085f)
        val rng = Random(405)

        var lpL1 = 0f; var lpL2 = 0f
        var lpR1 = 0f; var lpR2 = 0f
        // 4 overlapping gentle organic droplet resonators panned naturally across stereo field
        val dropAmp = FloatArray(4)
        val dropPan = FloatArray(4) { 0.5f }
        val dropLp = FloatArray(4)

        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val breeze = 0.88f + 0.12f * sin(2.0 * PI * (1.0 / 16.0) * t).toFloat()

            lpL1 += 0.24f * (left[i] - lpL1)
            lpL2 += 0.025f * (left[i] - lpL2)
            lpR1 += 0.24f * (right[i] - lpR1)
            lpR2 += 0.025f * (right[i] - lpR2)

            var outL = (lpL1 - lpL2 * 0.45f) * 1.15f * breeze
            var outR = (lpR1 - lpR2 * 0.45f) * 1.15f * breeze

            // Soft organic raindrop patters (filtered noise puffs, not metallic sine pings)
            for (d in 0 until 4) {
                if (dropAmp[d] < 0.0008f && rng.nextFloat() < 0.00028f) {
                    dropAmp[d] = 0.04f + rng.nextFloat() * 0.07f
                    dropPan[d] = 0.15f + rng.nextFloat() * 0.70f
                }
                if (dropAmp[d] > 0.0008f) {
                    dropLp[d] += 0.35f * (nextGaussian(rng) * dropAmp[d] - dropLp[d])
                    val p = dropPan[d]
                    outL += dropLp[d] * (1f - p)
                    outR += dropLp[d] * p
                    dropAmp[d] *= 0.989f
                }
            }

            left[i] = outL
            right[i] = outR
        }
    }

    private fun fillStereoOcean(left: FloatArray, right: FloatArray) {
        val rngL = Random(501)
        val rngR = Random(502)
        var bL0 = 0f; var bL1 = 0f; var lpL = 0f
        var bR0 = 0f; var bR1 = 0f; var lpR = 0f
        // Slow organic wave cadence (16s primary + 10.67s secondary -> exact integers over 32s!)
        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val wave1 = 0.5 - 0.5 * cos(2.0 * PI * (2.0 / 32.0) * t)
            val wave2 = 0.5 - 0.5 * cos(2.0 * PI * (3.0 / 32.0) * t + 0.9)
            val swellL = (0.28 + 0.48 * wave1.pow(1.7) + 0.24 * wave2.pow(1.4)).toFloat()
            val swellR = (0.28 + 0.48 * (0.5 - 0.5 * cos(2.0 * PI * (2.0 / 32.0) * t - 0.35)).pow(1.7) + 0.24 * wave2.pow(1.4)).toFloat()

            val nL = nextGaussian(rngL) * 0.42f
            val nR = nextGaussian(rngR) * 0.42f
            bL0 = 0.994f * bL0 + nL * 0.062f
            bL1 = 0.964f * bL1 + nL * 0.145f
            bR0 = 0.994f * bR0 + nR * 0.062f
            bR1 = 0.964f * bR1 + nR * 0.145f

            val surfL = bL0 * 1.45f + bL1 * 0.55f * swellL
            val surfR = bR0 * 1.45f + bR1 * 0.55f * swellR
            lpL += (0.036f + 0.16f * swellL) * (surfL - lpL)
            lpR += (0.036f + 0.16f * swellR) * (surfR - lpR)

            left[i] = lpL * (0.48f + 0.62f * swellL)
            right[i] = lpR * (0.48f + 0.62f * swellR)
        }
    }

    private fun fillStereoThunder(left: FloatArray, right: FloatArray) {
        fillStereoRain(left, right)
        val rngL = Random(601)
        val rngR = Random(602)
        val rngSched = Random(609)

        // Schedule 3-4 varied distant rolling rumbles (never rigid 5s/19s metronomic booms)
        data class ThunderBurst(val startSample: Int, val peak: Float, val pan: Float, val decay: Float, val echoDelay: Int)
        val bursts = mutableListOf<ThunderBurst>()
        var cursor = (SAMPLE_RATE * (2.2 + rngSched.nextDouble() * 2.2)).toInt()
        val endGuard = left.size - SAMPLE_RATE * 4
        while (cursor < endGuard && bursts.size < 4) {
            val peak = 0.55f + rngSched.nextFloat() * 0.45f
            val pan = 0.22f + rngSched.nextFloat() * 0.56f
            val decay = 0.999935f + rngSched.nextFloat() * 0.000032f
            val echoDelay = (SAMPLE_RATE * (0.7 + rngSched.nextDouble() * 1.1)).toInt()
            bursts.add(ThunderBurst(cursor, peak, pan, decay, echoDelay))
            cursor += (SAMPLE_RATE * (7.2 + rngSched.nextDouble() * 5.0)).toInt()
        }

        val activeEnv = FloatArray(bursts.size)
        val activeEcho = FloatArray(bursts.size)
        var rL = 0f; var subL = 0f; var midL = 0f
        var rR = 0f; var subR = 0f; var midR = 0f
        val total = left.size

        for (i in left.indices) {
            left[i] *= 0.58f
            right[i] *= 0.58f
            var thumL = 0f
            var thumR = 0f
            var anyActive = false

            for (bIdx in bursts.indices) {
                val b = bursts[bIdx]
                if (i == b.startSample) activeEnv[bIdx] = b.peak
                if (i == b.startSample + b.echoDelay) activeEcho[bIdx] = b.peak * 0.52f
                val e1 = activeEnv[bIdx]
                val e2 = activeEcho[bIdx]
                if (e1 > 0.001f || e2 > 0.001f) {
                    anyActive = true
                    val swell = 0.68f + 0.32f * sin(2.0 * PI * (1.2 + bIdx * 0.37) * i / SAMPLE_RATE).toFloat()
                    val energy = (e1 * swell + e2 * 0.85f)
                    thumL += energy * (1f - b.pan * 0.62f)
                    thumR += energy * (0.38f + b.pan * 0.62f)
                    if (e1 > 0.001f) activeEnv[bIdx] = e1 * b.decay
                    if (e2 > 0.001f) activeEcho[bIdx] = e2 * (b.decay - 0.000018f)
                }
            }

            if (anyActive) {
                rL = rL * 0.988f + nextGaussian(rngL) * 0.06f
                subL = subL * 0.995f + rL * 0.055f
                midL = midL * 0.955f + nextGaussian(rngL) * 0.025f
                rR = rR * 0.988f + nextGaussian(rngR) * 0.06f
                subR = subR * 0.995f + rR * 0.055f
                midR = midR * 0.955f + nextGaussian(rngR) * 0.025f
                val tailFade = if (i > total - SAMPLE_RATE * 3) {
                    ((total - i).toFloat() / (SAMPLE_RATE * 3f)).coerceIn(0f, 1f)
                } else 1f
                left[i] += (subL * 4.4f + midL * 0.85f) * thumL * tailFade
                right[i] += (subR * 4.4f + midR * 0.85f) * thumR * tailFade
            }
        }
    }

    private fun fillStereoForest(left: FloatArray, right: FloatArray) {
        val rngL = Random(701)
        val rngR = Random(702)
        var lpL = 0f; var bpL = 0f
        var lpR = 0f; var bpR = 0f
        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val gustL = (0.42 + 0.58 * (0.5 + 0.5 * sin(2.0 * PI * (2.0 / 32.0) * t))).toFloat()
            val gustR = (0.42 + 0.58 * (0.5 + 0.5 * sin(2.0 * PI * (2.0 / 32.0) * t + 0.85))).toFloat()
            val leaf = (0.5 + 0.5 * sin(2.0 * PI * (3.0 / 32.0) * t + 1.4)).toFloat()

            val wL = nextGaussian(rngL) * 0.26f
            val wR = nextGaussian(rngR) * 0.26f
            lpL += (0.015f + 0.050f * gustL) * (wL - lpL)
            bpL += (0.040f + 0.090f * leaf) * ((lpL - bpL) * 0.85f)
            lpR += (0.015f + 0.050f * gustR) * (wR - lpR)
            bpR += (0.040f + 0.090f * leaf) * ((lpR - bpR) * 0.85f)

            left[i] = (lpL * 0.95f + bpL * 1.25f) * (0.46f + 0.58f * gustL)
            right[i] = (lpR * 0.95f + bpR * 1.25f) * (0.46f + 0.58f * gustR)
        }
    }

    private fun fillStereoFan(left: FloatArray, right: FloatArray) {
        // Warm bedroom box/oscillating fan without harsh 58Hz sine hum or rigid 8Hz AM wobble
        val rngL = Random(801)
        val rngR = Random(802)
        var bL = 0f; var lpL = 0f; var airL = 0f
        var bR = 0f; var lpR = 0f; var airR = 0f
        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val nL = nextGaussian(rngL) * 0.34f
            val nR = nextGaussian(rngR) * 0.34f
            bL = (bL + 0.028f * nL) / 1.028f
            bR = (bR + 0.028f * nR) / 1.028f
            // Subtle slow oscillating room-air drift instead of buzzing rotor modulation
            val driftL = 0.94f + 0.06f * sin(2.0 * PI * (3.0 / 32.0) * t).toFloat()
            val driftR = 0.94f + 0.06f * sin(2.0 * PI * (3.0 / 32.0) * t + 0.7).toFloat()
            lpL += 0.13f * (bL * 2.15f - lpL)
            lpR += 0.13f * (bR * 2.15f - lpR)
            airL += 0.045f * (nL * 0.18f - airL)
            airR += 0.045f * (nR * 0.18f - airR)
            left[i] = (lpL * 0.80f + lpR * 0.20f) * driftL + airL
            right[i] = (lpR * 0.80f + lpL * 0.20f) * driftR + airR
        }
    }

    private fun fillStereoCampfire(left: FloatArray, right: FloatArray) {
        val rngL = Random(901)
        val rngR = Random(902)
        val rngPop = Random(905)
        var emberL = 0f; var emberR = 0f
        // 6 overlapping organic crackle/pop voices for rich natural hearth texture
        val voiceCount = 6
        val popEnv = FloatArray(voiceCount)
        val popPan = FloatArray(voiceCount) { 0.5f }
        val popLp = FloatArray(voiceCount)
        val popDecay = FloatArray(voiceCount) { 0.98f }
        val popBright = FloatArray(voiceCount) { 0.6f }

        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val flameSwell = 0.84f + 0.16f * sin(2.0 * PI * (3.0 / 32.0) * t).toFloat()
            emberL = (emberL + 0.021f * nextGaussian(rngL) * 0.36f) / 1.021f
            emberR = (emberR + 0.021f * nextGaussian(rngR) * 0.36f) / 1.021f

            var cL = 0f
            var cR = 0f
            for (v in 0 until voiceCount) {
                if (popEnv[v] < 0.0008f && rngPop.nextFloat() < 0.00024f) {
                    popEnv[v] = 0.06f + rngPop.nextFloat() * 0.20f
                    popPan[v] = 0.18f + rngPop.nextFloat() * 0.64f
                    popDecay[v] = 0.968f + rngPop.nextFloat() * 0.020f
                    popBright[v] = 0.35f + rngPop.nextFloat() * 0.45f
                }
                if (popEnv[v] > 0.0008f) {
                    val burst = nextGaussian(rngPop) * popEnv[v]
                    popLp[v] += popBright[v] * (burst - popLp[v])
                    val crisp = burst - popLp[v] * 0.60f
                    val p = popPan[v]
                    cL += crisp * (1f - p)
                    cR += crisp * p
                    popEnv[v] *= popDecay[v]
                }
            }

            left[i] = emberL * 2.0f * flameSwell + cL
            right[i] = emberR * 2.0f * flameSwell + cR
        }
    }

    private fun fillStereoCrickets(left: FloatArray, right: FloatArray) {
        val rngL = Random(1001)
        val rngR = Random(1002)
        val rngC = Random(1007)
        var airL = 0f; var airR = 0f
        var lpL = 0f; var lpR = 0f

        // 4 independent jittered meadow crickets with organic pauses, pitch spread & soft chirps
        val voiceCount = 4
        val freq = DoubleArray(voiceCount) { 3250.0 + it * 175.0 }
        val pan = FloatArray(voiceCount) { 0.22f + it * 0.18f }
        val amp = FloatArray(voiceCount) { 0.020f + (it % 2) * 0.009f }
        val nextChirpStart = IntArray(voiceCount) { (SAMPLE_RATE * (0.3 + it * 0.65)).toInt() }
        val pulsesRemaining = IntArray(voiceCount)
        val pulseCursor = IntArray(voiceCount)
        val pulseLen = IntArray(voiceCount) { (SAMPLE_RATE * 0.058).toInt() }
        val pulseGap = IntArray(voiceCount) { (SAMPLE_RATE * 0.042).toInt() }
        val phase = DoubleArray(voiceCount)
        val twoPiOverSr = 2.0 * PI / SAMPLE_RATE

        for (i in left.indices) {
            airL = (airL + 0.018f * nextGaussian(rngL) * 0.16f) / 1.018f
            airR = (airR + 0.018f * nextGaussian(rngR) * 0.16f) / 1.018f

            var chL = 0f
            var chR = 0f
            for (v in 0 until voiceCount) {
                if (pulsesRemaining[v] == 0 && i >= nextChirpStart[v]) {
                    pulsesRemaining[v] = 2 + rngC.nextInt(4)
                    pulseCursor[v] = 0
                    pulseLen[v] = (SAMPLE_RATE * (0.048 + rngC.nextDouble() * 0.026)).toInt()
                    pulseGap[v] = (SAMPLE_RATE * (0.032 + rngC.nextDouble() * 0.024)).toInt()
                    freq[v] = 3180.0 + v * 155.0 + (rngC.nextDouble() - 0.5) * 140.0
                    amp[v] = 0.016f + rngC.nextFloat() * 0.018f
                    pan[v] = 0.16f + rngC.nextFloat() * 0.68f
                }
                if (pulsesRemaining[v] > 0) {
                    val cur = pulseCursor[v]
                    val len = pulseLen[v]
                    val gap = pulseGap[v]
                    if (cur < len) {
                        val env = sin(PI * cur.toDouble() / len.toDouble()).toFloat()
                        phase[v] += twoPiOverSr * freq[v]
                        val s = sin(phase[v]).toFloat() * env * amp[v]
                        chL += s * (1f - pan[v] * 0.65f)
                        chR += s * (0.35f + pan[v] * 0.65f)
                    }
                    pulseCursor[v] = cur + 1
                    if (pulseCursor[v] >= len + gap) {
                        pulseCursor[v] = 0
                        pulsesRemaining[v]--
                        if (pulsesRemaining[v] == 0) {
                            nextChirpStart[v] = i + (SAMPLE_RATE * (1.2 + rngC.nextDouble() * 2.2)).toInt()
                        }
                    }
                }
            }

            val rawL = airL * 1.45f + chL
            val rawR = airR * 1.45f + chR
            lpL += 0.42f * (rawL - lpL)
            lpR += 0.42f * (rawR - lpR)
            left[i] = lpL
            right[i] = lpR
        }
    }

    private fun fillStereoCity(left: FloatArray, right: FloatArray) {
        val rngL = Random(1101)
        val rngR = Random(1102)
        var bL = 0f; var lpL = 0f
        var bR = 0f; var lpR = 0f
        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            bL = (bL + 0.018f * nextGaussian(rngL) * 0.35f) / 1.018f
            bR = (bR + 0.018f * nextGaussian(rngR) * 0.35f) / 1.018f
            val swellL = 0.78f + 0.22f * sin(2.0 * PI * (2.0 / 32.0) * t).toFloat()
            val swellR = 0.78f + 0.22f * sin(2.0 * PI * (2.0 / 32.0) * t + 1.2).toFloat()
            lpL += 0.068f * (bL * 2.4f - lpL)
            lpR += 0.068f * (bR * 2.4f - lpR)
            left[i] = lpL * swellL
            right[i] = lpR * swellR
        }
    }

    private fun fillStereoTrain(left: FloatArray, right: FloatArray) {
        // Warm sleeper-car cabin rumble with jittered muffled rail-joint carriage rattles
        val rngL = Random(1201)
        val rngR = Random(1202)
        val rngRail = Random(1209)
        var bL = 0f; var bR = 0f
        var thumpLpL = 0f; var thumpLpR = 0f
        var nextJoint = (SAMPLE_RATE * 0.9).toInt()
        var secondHit = -1
        var hit1Env = 0f
        var hit2Env = 0f
        var hitPan = 0.5f

        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            bL = (bL + 0.023f * nextGaussian(rngL) * 0.38f) / 1.023f
            bR = (bR + 0.023f * nextGaussian(rngR) * 0.38f) / 1.023f
            val swayL = 0.88f + 0.12f * sin(2.0 * PI * (4.0 / 32.0) * t).toFloat()
            val swayR = 0.88f + 0.12f * sin(2.0 * PI * (4.0 / 32.0) * t + 0.6).toFloat()

            if (i >= nextJoint) {
                hit1Env = 0.16f + rngRail.nextFloat() * 0.10f
                hitPan = 0.35f + rngRail.nextFloat() * 0.30f
                secondHit = i + (SAMPLE_RATE * (0.21 + rngRail.nextDouble() * 0.07)).toInt()
                nextJoint = i + (SAMPLE_RATE * (1.42 + rngRail.nextDouble() * 0.42)).toInt()
            }
            if (i == secondHit) {
                hit2Env = 0.12f + rngRail.nextFloat() * 0.08f
            }

            val hitEnv = hit1Env + hit2Env
            hit1Env *= 0.9965f
            hit2Env *= 0.9965f
            val railNoiseL = nextGaussian(rngL) * hitEnv
            val railNoiseR = nextGaussian(rngR) * hitEnv
            thumpLpL += 0.045f * (railNoiseL - thumpLpL)
            thumpLpR += 0.045f * (railNoiseR - thumpLpR)

            left[i] = bL * 2.1f * swayL + thumpLpL * (1.15f - hitPan * 0.4f) * 2.6f
            right[i] = bR * 2.1f * swayR + thumpLpR * (0.75f + hitPan * 0.4f) * 2.6f
        }
    }

    // --- Built-in Slow Soothing Stereo Instrumental Soundscapes (32s Seamless) ---

    private fun applyWarmStereoReverb(left: FloatArray, right: FloatArray, wet: Float = 0.38f) {
        // True diffused stereo Schroeder reverb: 4 parallel damped feedback combs per channel
        // (with gentle cross-channel warmth) feeding 2 series allpass diffusers per channel.
        val srScale = SAMPLE_RATE.toDouble() / 44100.0
        fun scaleDelay(samples44k: Int): Int = (samples44k * srScale).roundToInt().coerceAtLeast(64)

        val combDelaysL = intArrayOf(scaleDelay(1687), scaleDelay(2053), scaleDelay(2251), scaleDelay(2689))
        val combDelaysR = intArrayOf(scaleDelay(1723), scaleDelay(2089), scaleDelay(2287), scaleDelay(2719))
        val combFeedback = floatArrayOf(0.77f, 0.75f, 0.73f, 0.71f)
        val apDelaysL = intArrayOf(scaleDelay(225), scaleDelay(556))
        val apDelaysR = intArrayOf(scaleDelay(248), scaleDelay(579))

        val combsL = Array(4) { FloatArray(combDelaysL[it]) }
        val combsR = Array(4) { FloatArray(combDelaysR[it]) }
        val combIdxL = IntArray(4)
        val combIdxR = IntArray(4)
        val combDampL = FloatArray(4)
        val combDampR = FloatArray(4)

        val apsL = Array(2) { FloatArray(apDelaysL[it]) }
        val apsR = Array(2) { FloatArray(apDelaysR[it]) }
        val apIdxL = IntArray(2)
        val apIdxR = IntArray(2)

        val apGain = 0.50f
        val damp = 0.42f
        val oneMinusDamp = 1f - damp
        val dryGain = 1f - wet * 0.36f
        val cross = 0.12f

        for (i in left.indices) {
            val inL = left[i]
            val inR = right[i]
            val feedL = inL * (1f - cross) + inR * cross
            val feedR = inR * (1f - cross) + inL * cross

            var revL = 0f
            var revR = 0f
            for (c in 0 until 4) {
                val bufL = combsL[c]
                val idxL = combIdxL[c]
                val outL = bufL[idxL]
                combDampL[c] = combDampL[c] * damp + outL * oneMinusDamp
                bufL[idxL] = feedL + combDampL[c] * combFeedback[c]
                combIdxL[c] = if (idxL + 1 == bufL.size) 0 else idxL + 1
                revL += outL

                val bufR = combsR[c]
                val idxR = combIdxR[c]
                val outR = bufR[idxR]
                combDampR[c] = combDampR[c] * damp + outR * oneMinusDamp
                bufR[idxR] = feedR + combDampR[c] * combFeedback[c]
                combIdxR[c] = if (idxR + 1 == bufR.size) 0 else idxR + 1
                revR += outR
            }
            revL *= 0.28f
            revR *= 0.28f

            for (a in 0 until 2) {
                val bufL = apsL[a]
                val idxL = apIdxL[a]
                val delayedL = bufL[idxL]
                val apInL = revL + delayedL * apGain
                bufL[idxL] = apInL
                revL = delayedL - apInL * apGain
                apIdxL[a] = if (idxL + 1 == bufL.size) 0 else idxL + 1

                val bufR = apsR[a]
                val idxR = apIdxR[a]
                val delayedR = bufR[idxR]
                val apInR = revR + delayedR * apGain
                bufR[idxR] = apInR
                revR = delayedR - apInR * apGain
                apIdxR[a] = if (idxR + 1 == bufR.size) 0 else idxR + 1
            }

            left[i] = inL * dryGain + revL * wet
            right[i] = inR * dryGain + revR * wet
        }
    }

    /**
     * Slow Night Piano: warm felt-piano slow chordal melody in D major / B minor (~45 BPM)
     * with soft hammer thump, subtle unison detune, faint warm pad, and diffused stereo reverb.
     */
    private fun fillSlowPiano(left: FloatArray, right: FloatArray) {
        val notes = listOf(
            // Bar 1-2: Dmaj9
            PianoNote(0.0, 146.83, 7.2, 0.42f, 0.35f),
            PianoNote(0.3, 220.00, 6.8, 0.32f, 0.45f),
            PianoNote(1.6, 293.66, 5.5, 0.34f, 0.55f),
            PianoNote(3.2, 369.99, 4.8, 0.30f, 0.62f),
            PianoNote(5.0, 329.63, 4.5, 0.26f, 0.58f),
            // Bar 3-4: Bm9
            PianoNote(8.0, 123.47, 7.4, 0.42f, 0.38f),
            PianoNote(8.4, 220.00, 6.5, 0.30f, 0.48f),
            PianoNote(9.8, 293.66, 5.6, 0.33f, 0.56f),
            PianoNote(11.6, 369.99, 5.0, 0.28f, 0.65f),
            PianoNote(13.6, 440.00, 4.4, 0.24f, 0.68f),
            // Bar 5-6: Gmaj7
            PianoNote(16.0, 98.00, 7.6, 0.44f, 0.34f),
            PianoNote(16.4, 196.00, 6.8, 0.32f, 0.44f),
            PianoNote(17.8, 246.94, 5.8, 0.33f, 0.54f),
            PianoNote(19.6, 369.99, 5.0, 0.29f, 0.62f),
            PianoNote(21.6, 329.63, 4.6, 0.26f, 0.56f),
            // Bar 7-8: Asus4 -> Aadd9 resolving smoothly back to Dmaj9
            PianoNote(24.0, 110.00, 7.6, 0.42f, 0.36f),
            PianoNote(24.4, 220.00, 6.6, 0.30f, 0.48f),
            PianoNote(25.8, 293.66, 5.5, 0.31f, 0.54f),
            PianoNote(27.6, 329.63, 5.2, 0.30f, 0.60f),
            PianoNote(29.8, 293.66, 4.2, 0.24f, 0.52f)
        )

        val rng = Random(4011)
        val total = left.size
        val releaseSamples = (0.55 * SAMPLE_RATE).toInt()
        val hammerLen = (0.020 * SAMPLE_RATE).toInt().coerceAtLeast(1)

        // Whisper-soft warm harmonic pad cradling the felt piano chords
        val padRoots = listOf(0.0 to 73.42, 8.0 to 61.74, 16.0 to 98.00, 24.0 to 55.00)
        val padLen = (9.2 * SAMPLE_RATE).toInt()
        for ((startSec, f0) in padRoots) {
            val startIdx = (startSec * SAMPLE_RATE).toInt()
            val w0 = 2.0 * PI * f0 / SAMPLE_RATE
            val w5 = 2.0 * PI * (f0 * 1.498) / SAMPLE_RATE
            for (k in 0 until padLen) {
                val idx = startIdx + k
                if (idx >= total) break
                val frac = k.toDouble() / padLen
                val env = sin(PI * frac).toFloat().pow(1.6f) * 0.055f
                val s = (sin(w0 * k) + 0.55 * sin(w5 * k)).toFloat() * env
                left[idx] += s
                right[idx] += s
            }
        }

        for (n in notes) {
            val jitterSec = if (n.startSec > 0.05) (rng.nextDouble() - 0.5) * 0.028 else 0.0
            val vel = n.velocity * (0.92f + rng.nextFloat() * 0.16f)
            val startIdx = ((n.startSec + jitterSec).coerceAtLeast(0.0) * SAMPLE_RATE).toInt()
            val len = (n.durSec * SAMPLE_RATE).toInt()
            val attack = (0.042 * SAMPLE_RATE).toInt().coerceAtLeast(1)
            val w1a = 2.0 * PI * (n.freqHz * 0.9988) / SAMPLE_RATE
            val w1b = 2.0 * PI * (n.freqHz * 1.0012) / SAMPLE_RATE
            var hammerLp = 0f

            for (k in 0 until len) {
                val idx = startIdx + k
                if (idx >= total) break
                val tSec = k.toDouble() / SAMPLE_RATE
                val envAttack = if (k < attack) sin((k.toDouble() / attack) * (PI / 2.0)).toFloat() else 1f
                val envDecay = exp(-tSec * 0.58).toFloat()
                val rem = len - 1 - k
                val envRelease = if (rem < releaseSamples) {
                    sin((rem.toDouble() / releaseSamples) * (PI / 2.0)).toFloat()
                } else 1f
                // Felt piano warmth: slight unison detune + gentle 2nd & faint 3rd harmonic
                val h1 = (sin(w1a * k) * 0.55 + sin(w1b * k) * 0.45).toFloat()
                val h2 = sin(w1a * 2.0 * k).toFloat() * 0.28f * exp(-tSec * 1.1).toFloat()
                val h3 = sin(w1a * 3.0 * k).toFloat() * 0.07f * exp(-tSec * 2.2).toFloat()
                val feltThump = if (k < hammerLen) {
                    hammerLp += 0.14f * (nextGaussian(rng) * 0.12f - hammerLp)
                    hammerLp * (1f - k.toFloat() / hammerLen)
                } else 0f
                val sample = ((h1 + h2 + h3) * envAttack * envDecay * envRelease + feltThump) * vel * 0.52f
                left[idx] += sample * (1f - n.pan * 0.55f)
                right[idx] += sample * (0.45f + n.pan * 0.55f)
            }
        }
        applyWarmStereoReverb(left, right, wet = 0.46f)
    }

    /**
     * Soft Acoustic Guitar: warm plucked nylon-string arpeggios via DC-free Karplus-Strong
     * physical modeling with wooden body resonance (~110Hz & ~220Hz) and smooth thumb attack.
     */
    private fun fillSoftAcousticGuitar(left: FloatArray, right: FloatArray) {
        val plucks = listOf(
            // Calm 4-chord slow fingerpicking across 32s (Em9 -> Cmaj7 -> Gmaj7 -> Dadd9)
            PianoNote(0.0, 164.81, 4.8, 0.45f, 0.35f),
            PianoNote(1.0, 246.94, 4.2, 0.34f, 0.50f),
            PianoNote(2.0, 293.66, 4.0, 0.32f, 0.62f),
            PianoNote(3.0, 369.99, 4.4, 0.30f, 0.68f),
            PianoNote(4.5, 293.66, 3.8, 0.28f, 0.54f),
            PianoNote(6.0, 246.94, 3.8, 0.28f, 0.46f),

            PianoNote(8.0, 130.81, 5.0, 0.46f, 0.36f),
            PianoNote(9.0, 196.00, 4.2, 0.34f, 0.48f),
            PianoNote(10.0, 246.94, 4.0, 0.32f, 0.58f),
            PianoNote(11.0, 329.63, 4.5, 0.30f, 0.66f),
            PianoNote(12.5, 246.94, 4.0, 0.28f, 0.54f),
            PianoNote(14.0, 196.00, 3.8, 0.28f, 0.44f),

            PianoNote(16.0, 196.00, 5.0, 0.44f, 0.35f),
            PianoNote(17.0, 246.94, 4.2, 0.34f, 0.48f),
            PianoNote(18.0, 293.66, 4.0, 0.32f, 0.60f),
            PianoNote(19.0, 369.99, 4.6, 0.30f, 0.68f),
            PianoNote(20.5, 293.66, 4.0, 0.28f, 0.55f),
            PianoNote(22.0, 246.94, 3.8, 0.28f, 0.45f),

            PianoNote(24.0, 146.83, 5.2, 0.45f, 0.36f),
            PianoNote(25.0, 220.00, 4.4, 0.34f, 0.48f),
            PianoNote(26.0, 293.66, 4.2, 0.32f, 0.58f),
            PianoNote(27.0, 329.63, 4.6, 0.30f, 0.65f),
            PianoNote(28.6, 293.66, 4.2, 0.28f, 0.54f),
            PianoNote(30.2, 220.00, 3.8, 0.26f, 0.44f)
        )

        val rng = Random(2025)
        val total = left.size
        val attackSamples = (0.012 * SAMPLE_RATE).toInt()
        val releaseSamples = (0.45 * SAMPLE_RATE).toInt()
        val bodyC1 = 2.0 * cos(2.0 * PI * 110.0 / SAMPLE_RATE) * 0.96
        val bodyR1 = 0.96 * 0.96
        val bodyC2 = 2.0 * cos(2.0 * PI * 220.0 / SAMPLE_RATE) * 0.95
        val bodyR2 = 0.95 * 0.95

        for (p in plucks) {
            val exactPeriod = SAMPLE_RATE.toDouble() / p.freqHz
            val period = (exactPeriod - 0.5).roundToInt().coerceIn(20, 2000)
            val ring = FloatArray(period)
            var smooth = 0f
            var mean = 0f
            for (j in 0 until period) {
                smooth += 0.26f * (nextGaussian(rng) * 0.42f - smooth)
                ring[j] = smooth
                mean += smooth
            }
            mean /= period.toFloat()
            for (j in 0 until period) {
                ring[j] -= mean
            }
            repeat(2) {
                val first = ring[0]
                for (j in 0 until period) {
                    val nxt = if (j + 1 < period) ring[j + 1] else first
                    ring[j] = (ring[j] + nxt) * 0.5f
                }
            }

            val jitterSec = if (p.startSec > 0.05) (rng.nextDouble() - 0.5) * 0.020 else 0.0
            val vel = p.velocity * (0.93f + rng.nextFloat() * 0.14f)
            val startIdx = ((p.startSec + jitterSec).coerceAtLeast(0.0) * SAMPLE_RATE).toInt()
            val len = (p.durSec * SAMPLE_RATE).toInt()
            var ptr = 0
            var bodyLp = 0f
            var b1y1 = 0.0; var b1y2 = 0.0
            var b2y1 = 0.0; var b2y2 = 0.0

            for (k in 0 until len) {
                val idx = startIdx + k
                if (idx >= total) break
                val curr = ring[ptr]
                val next = ring[(ptr + 1) % period]
                // Gentle nylon string damping calibrated for 32 kHz
                ring[ptr] = (curr * 0.5f + next * 0.5f) * 0.9958f
                ptr = (ptr + 1) % period

                val fadeIn = if (k < attackSamples) sin((k.toDouble() / attackSamples) * (PI / 2.0)).toFloat() else 1f
                val rem = len - 1 - k
                val fadeOut = if (rem < releaseSamples) {
                    sin((rem.toDouble() / releaseSamples) * (PI / 2.0)).toFloat()
                } else 1f
                bodyLp += 0.34f * (curr - bodyLp)
                // Warm wooden acoustic body modes (~110Hz Helmholtz + ~220Hz top plate)
                val b1 = bodyLp * 0.045 + bodyC1 * b1y1 - bodyR1 * b1y2
                b1y2 = b1y1; b1y1 = b1
                val b2 = bodyLp * 0.040 + bodyC2 * b2y1 - bodyR2 * b2y2
                b2y2 = b2y1; b2y1 = b2
                val resonated = bodyLp + (b1 + b2).toFloat() * 0.38f

                val s = resonated * vel * fadeIn * fadeOut * 1.48f
                left[idx] += s * (1f - p.pan * 0.50f)
                right[idx] += s * (0.50f + p.pan * 0.50f)
            }
        }
        applyWarmStereoReverb(left, right, wet = 0.44f)
    }

    /**
     * Celestial Sleep Harp: slow pentatonic harp notes cascading softly with airy harmonic decay.
     */
    private fun fillCelestialHarp(left: FloatArray, right: FloatArray) {
        val scale = doubleArrayOf(261.63, 293.66, 329.63, 392.00, 440.00, 523.25, 587.33, 659.25)
        val sequence = listOf(
            0 to 0.0, 2 to 0.7, 4 to 1.4, 5 to 2.2, 4 to 3.4, 2 to 4.4,
            1 to 6.0, 3 to 6.8, 5 to 7.6, 6 to 8.5, 4 to 9.8, 3 to 11.0,
            0 to 12.8, 2 to 13.6, 4 to 14.4, 7 to 15.4, 5 to 16.8, 4 to 18.0,
            2 to 19.6, 3 to 20.5, 5 to 21.4, 6 to 22.5, 4 to 23.8, 2 to 25.2,
            1 to 26.8, 3 to 27.8, 4 to 28.9, 2 to 30.2
        )
        val total = left.size
        val attackSamples = (0.025 * SAMPLE_RATE).toInt().coerceAtLeast(1)
        val releaseSamples = (0.45 * SAMPLE_RATE).toInt()
        for ((stepIdx, entry) in sequence.withIndex()) {
            val freq = scale[entry.first]
            val startIdx = (entry.second * SAMPLE_RATE).toInt()
            val durSec = 4.6
            val len = (durSec * SAMPLE_RATE).toInt()
            val pan = 0.25f + (entry.first / 7f) * 0.50f
            val w = 2.0 * PI * freq / SAMPLE_RATE
            val amp = if (stepIdx % 6 == 0) 0.34f else 0.25f
            for (k in 0 until len) {
                val idx = startIdx + k
                if (idx >= total) break
                val tSec = k.toDouble() / SAMPLE_RATE
                val attack = if (k < attackSamples) sin((k.toDouble() / attackSamples) * (PI / 2.0)).toFloat() else 1f
                val decay = exp(-tSec * 0.85).toFloat()
                val rem = len - 1 - k
                val release = if (rem < releaseSamples) {
                    sin((rem.toDouble() / releaseSamples) * (PI / 2.0)).toFloat()
                } else 1f
                val s = (sin(w * k).toFloat() + 0.22f * sin(w * 2.0 * k).toFloat() * exp(-tSec * 1.4).toFloat()) *
                    attack * decay * release * amp
                left[idx] += s * (1f - pan * 0.55f)
                right[idx] += s * (0.45f + pan * 0.55f)
            }
        }
        applyWarmStereoReverb(left, right, wet = 0.50f)
    }

    /**
     * Deep Cello Lullaby: warm bowed low cello fifths & soft thirds/sevenths with faint rosin breath.
     * Uses exact phase accumulation for musical vibrato (zero FM runaway distortion).
     */
    private fun fillDeepCelloLullaby(left: FloatArray, right: FloatArray) {
        data class CelloChord(val startSec: Double, val root: Double, val fifth: Double, val color: Double)
        val chords = listOf(
            CelloChord(0.0, 98.00, 146.83, 123.47),   // G2 + D3 + soft B2 third
            CelloChord(8.0, 110.00, 164.81, 130.81),  // A2 + E3 + soft C3 third
            CelloChord(16.0, 82.41, 123.47, 146.83),  // E2 + B2 + soft D3 seventh
            CelloChord(24.0, 98.00, 146.83, 123.47)   // G2 + D3 + soft B2 third
        )
        val rngRosin = Random(2719)
        val total = left.size
        val chordSamples = (9.6 * SAMPLE_RATE).toInt()
        val twoPiOverSr = 2.0 * PI / SAMPLE_RATE
        for (ch in chords) {
            val startIdx = (ch.startSec * SAMPLE_RATE).toInt()
            var phase1 = 0.0
            var phase2 = 0.4
            var phaseColor = 1.1
            var phaseOct = 0.9
            var bodyLpL = 0f
            var bodyLpR = 0f
            var rosinLp = 0f
            var rosinPrev = 0f

            for (k in 0 until chordSamples) {
                val idx = startIdx + k
                if (idx >= total) break
                val frac = k.toDouble() / chordSamples
                val bow = sin(PI * frac).toFloat().pow(1.45f)
                val t = k.toDouble() / SAMPLE_RATE

                // Gentle, realistic cello vibrato (±0.22% pitch at 4.0 Hz, blooming after bow attack)
                val vibDepth = 0.0022 * (frac / 0.25).coerceIn(0.0, 1.0)
                val vibFactor = 1.0 + vibDepth * sin(2.0 * PI * 4.0 * t)
                phase1 += twoPiOverSr * (ch.root * vibFactor)
                phase2 += twoPiOverSr * (ch.fifth * vibFactor)
                phaseColor += twoPiOverSr * (ch.color * (1.0 + vibDepth * 0.8 * sin(2.0 * PI * 3.7 * t)))
                phaseOct += twoPiOverSr * (ch.fifth * 2.0 * (1.0 + vibDepth * 0.6 * sin(2.0 * PI * 3.8 * t)))

                val s1 = (
                    sin(phase1) +
                        0.40 * sin(phase1 * 2.0) +
                        0.15 * sin(phase1 * 3.0) +
                        0.04 * sin(phase1 * 4.0)
                    ).toFloat() * 0.23f
                val s2 = (
                    sin(phase2) +
                        0.30 * sin(phase2 * 2.0) +
                        0.09 * sin(phase2 * 3.0)
                    ).toFloat() * 0.14f
                // Quiet harmonic third/seventh for warm lushness without crowding the fundamental
                val sColor = (sin(phaseColor) + 0.22 * sin(phaseColor * 2.0)).toFloat() * 0.068f
                val sOct = sin(phaseOct).toFloat() * 0.042f

                // Faint wooden rosin bow-breath texture
                rosinLp += 0.14f * (nextGaussian(rngRosin) * 0.012f - rosinLp)
                val rosinBand = (rosinLp - rosinPrev * 0.68f)
                rosinPrev = rosinLp

                val rawL = (s1 * 0.86f + s2 * 0.56f + sColor * 0.72f + sOct * 0.45f + rosinBand) * bow
                val rawR = (s1 * 0.62f + s2 * 0.84f + sColor * 0.54f + sOct * 0.68f + rosinBand * 0.9f) * bow
                bodyLpL += 0.22f * (rawL - bodyLpL)
                bodyLpR += 0.22f * (rawR - bodyLpR)

                left[idx] += bodyLpL
                right[idx] += bodyLpR
            }
        }
        applyWarmStereoReverb(left, right, wet = 0.46f)
    }

    /**
     * Bamboo Night Flute: soft breathy low-register meditation flute phrases over gentle twilight air.
     * Uses exact phase accumulation for pure, crystal-clear musical vibrato.
     */
    private fun fillBambooFlute(left: FloatArray, right: FloatArray) {
        val rng = Random(3031)
        var airL = 0f
        var airR = 0f
        for (i in left.indices) {
            airL = (airL + 0.020f * nextGaussian(rng) * 0.09f) / 1.020f
            airR = (airR + 0.020f * nextGaussian(rng) * 0.09f) / 1.020f
            left[i] = airL * 0.75f
            right[i] = airR * 0.75f
        }

        val phrases = listOf(
            PianoNote(0.6, 293.66, 5.4, 0.34f, 0.42f),
            PianoNote(6.6, 329.63, 4.8, 0.30f, 0.56f),
            PianoNote(12.2, 369.99, 5.6, 0.32f, 0.48f),
            PianoNote(18.6, 440.00, 4.8, 0.28f, 0.58f),
            PianoNote(24.2, 329.63, 5.4, 0.31f, 0.45f),
            PianoNote(29.8, 293.66, 4.0, 0.28f, 0.50f)
        )
        val total = left.size
        val twoPiOverSr = 2.0 * PI / SAMPLE_RATE
        for (p in phrases) {
            val startIdx = (p.startSec * SAMPLE_RATE).toInt()
            val len = (p.durSec * SAMPLE_RATE).toInt()
            var phase = 0.0
            var breathLp = 0f
            var breathHpPrev = 0f
            var toneLp = 0f

            for (k in 0 until len) {
                val idx = startIdx + k
                if (idx >= total) break
                val frac = k.toDouble() / len
                val env = sin(PI * frac).toFloat().pow(1.30f)
                val t = k.toDouble() / SAMPLE_RATE

                val vibBloom = (frac / 0.32).coerceIn(0.0, 1.0)
                val instFreq = p.freqHz * (1.0 + 0.0028 * vibBloom * sin(2.0 * PI * 4.3 * t))
                phase += twoPiOverSr * instFreq

                val rawTone = (
                    sin(phase) +
                        0.15 * sin(phase * 2.0) +
                        0.03 * sin(phase * 3.0)
                    ).toFloat()
                toneLp += 0.34f * (rawTone - toneLp)

                val n = nextGaussian(rng) * 0.035f
                breathLp += 0.20f * (n - breathLp)
                val breathBand = breathLp - breathHpPrev * 0.72f
                breathHpPrev = breathLp

                val s = (toneLp * 0.48f + breathBand * 0.72f) * env * p.velocity
                left[idx] += s * (1f - p.pan * 0.42f)
                right[idx] += s * (0.58f + p.pan * 0.42f)
            }
        }
        applyWarmStereoReverb(left, right, wet = 0.48f)
    }

    /**
     * Tibetan Singing Bowls: rich, authentic warm harmonic singing bowl resonances blooming slowly.
     */
    private fun fillSingingBowls(left: FloatArray, right: FloatArray) {
        val strikes = listOf(
            PianoNote(0.2, 174.61, 14.0, 0.42f, 0.38f),  // F3 grounding bowl
            PianoNote(7.5, 261.63, 13.0, 0.34f, 0.62f),  // C4 warm fifth
            PianoNote(15.5, 196.00, 14.0, 0.40f, 0.45f), // G3 resonance
            PianoNote(23.5, 293.66, 10.4, 0.32f, 0.58f)  // D4 airy overtone
        )
        val total = left.size
        val releaseSamples = (1.4 * SAMPLE_RATE).toInt()
        for (st in strikes) {
            val startIdx = (st.startSec * SAMPLE_RATE).toInt()
            val len = (st.durSec * SAMPLE_RATE).toInt()
            val attack = (0.35 * SAMPLE_RATE).toInt()
            for (k in 0 until len) {
                val idx = startIdx + k
                if (idx >= total) break
                val t = k.toDouble() / SAMPLE_RATE
                val envAttack = if (k < attack) sin((k.toDouble() / attack) * (PI / 2.0)).toFloat() else 1f
                val rem = len - 1 - k
                val envRelease = if (rem < releaseSamples) {
                    sin((rem.toDouble() / releaseSamples) * (PI / 2.0)).toFloat()
                } else 1f
                val decay1 = exp(-t * 0.24).toFloat()
                val decay2 = exp(-t * 0.38).toFloat()
                val beat = 0.86f + 0.14f * sin(2.0 * PI * 1.15 * t).toFloat()
                val f = st.freqHz
                val fundamental = sin(2.0 * PI * f * t).toFloat() * decay1 * beat
                val overtone1 = sin(2.0 * PI * (f * 2.756) * t).toFloat() * 0.22f * decay2
                val overtone2 = sin(2.0 * PI * (f * 5.404) * t).toFloat() * 0.06f * exp(-t * 0.65).toFloat()
                val s = (fundamental + overtone1 + overtone2) * envAttack * envRelease * st.velocity * 0.55f
                left[idx] += s * (1f - st.pan * 0.48f)
                right[idx] += s * (0.52f + st.pan * 0.48f)
            }
        }
        applyWarmStereoReverb(left, right, wet = 0.45f)
    }

    /**
     * Music Box Lullaby: gentle celesta/music-box bell tines in slow F major lullaby cadence.
     */
    private fun fillMusicBox(left: FloatArray, right: FloatArray) {
        val melody = listOf(
            PianoNote(0.2, 523.25, 3.8, 0.32f, 0.40f),
            PianoNote(1.4, 659.25, 3.6, 0.28f, 0.55f),
            PianoNote(2.6, 783.99, 4.0, 0.26f, 0.64f),
            PianoNote(4.2, 698.46, 3.8, 0.28f, 0.52f),
            PianoNote(6.0, 587.33, 4.2, 0.30f, 0.42f),

            PianoNote(8.2, 440.00, 4.0, 0.30f, 0.38f),
            PianoNote(9.6, 523.25, 3.6, 0.28f, 0.48f),
            PianoNote(11.0, 698.46, 4.2, 0.28f, 0.60f),
            PianoNote(12.8, 659.25, 3.8, 0.26f, 0.54f),
            PianoNote(14.4, 523.25, 4.0, 0.26f, 0.44f),

            PianoNote(16.2, 466.16, 4.0, 0.30f, 0.36f),
            PianoNote(17.8, 587.33, 3.8, 0.28f, 0.50f),
            PianoNote(19.4, 698.46, 4.2, 0.28f, 0.62f),
            PianoNote(21.2, 783.99, 3.8, 0.24f, 0.66f),
            PianoNote(22.8, 659.25, 4.0, 0.26f, 0.54f),

            PianoNote(24.4, 523.25, 4.4, 0.30f, 0.42f),
            PianoNote(26.2, 587.33, 4.0, 0.26f, 0.52f),
            PianoNote(28.0, 523.25, 4.2, 0.28f, 0.48f),
            PianoNote(29.8, 349.23, 3.8, 0.28f, 0.40f)
        )
        val total = left.size
        val attack = (0.012 * SAMPLE_RATE).toInt().coerceAtLeast(1)
        val release = (0.45 * SAMPLE_RATE).toInt()
        for (n in melody) {
            val startIdx = (n.startSec * SAMPLE_RATE).toInt()
            val len = (n.durSec * SAMPLE_RATE).toInt()
            val w = 2.0 * PI * n.freqHz / SAMPLE_RATE
            for (k in 0 until len) {
                val idx = startIdx + k
                if (idx >= total) break
                val t = k.toDouble() / SAMPLE_RATE
                val envA = if (k < attack) sin((k.toDouble() / attack) * (PI / 2.0)).toFloat() else 1f
                val envD = exp(-t * 1.15).toFloat()
                val rem = len - 1 - k
                val envR = if (rem < release) sin((rem.toDouble() / release) * (PI / 2.0)).toFloat() else 1f
                val tone = sin(w * k).toFloat() +
                    0.26f * sin(w * 2.0 * k).toFloat() * exp(-t * 2.1).toFloat() +
                    0.09f * sin(w * 4.0 * k).toFloat() * exp(-t * 4.2).toFloat()
                val s = tone * envA * envD * envR * n.velocity * 0.45f
                left[idx] += s * (1f - n.pan * 0.48f)
                right[idx] += s * (0.52f + n.pan * 0.48f)
            }
        }
        applyWarmStereoReverb(left, right, wet = 0.52f)
    }

    /**
     * Soft Kalimba: warm wooden thumb-piano plucks with soft harmonic knock in pentatonic F major.
     */
    private fun fillKalimba(left: FloatArray, right: FloatArray) {
        val scale = doubleArrayOf(261.63, 293.66, 349.23, 392.00, 440.00, 523.25, 587.33)
        val seq = listOf(
            0 to 0.2, 2 to 1.0, 4 to 1.9, 5 to 2.9, 3 to 4.1, 2 to 5.4,
            1 to 6.8, 3 to 7.7, 4 to 8.7, 6 to 9.9, 4 to 11.2, 2 to 12.6,
            0 to 14.0, 2 to 15.0, 5 to 16.0, 4 to 17.2, 3 to 18.4, 1 to 19.7,
            2 to 21.1, 4 to 22.1, 5 to 23.3, 6 to 24.6, 4 to 26.0, 3 to 27.4,
            2 to 28.8, 0 to 30.2
        )
        val total = left.size
        val attack = (0.016 * SAMPLE_RATE).toInt().coerceAtLeast(1)
        val release = (0.40 * SAMPLE_RATE).toInt()
        for ((step, entry) in seq.withIndex()) {
            val f = scale[entry.first]
            val startIdx = (entry.second * SAMPLE_RATE).toInt()
            val len = (3.6 * SAMPLE_RATE).toInt()
            val w = 2.0 * PI * f / SAMPLE_RATE
            val pan = 0.25f + (entry.first / 6f) * 0.50f
            val vel = if (step % 4 == 0) 0.36f else 0.28f
            for (k in 0 until len) {
                val idx = startIdx + k
                if (idx >= total) break
                val t = k.toDouble() / SAMPLE_RATE
                val envA = if (k < attack) sin((k.toDouble() / attack) * (PI / 2.0)).toFloat() else 1f
                val envD = exp(-t * 1.45).toFloat()
                val rem = len - 1 - k
                val envR = if (rem < release) sin((rem.toDouble() / release) * (PI / 2.0)).toFloat() else 1f
                val tine = sin(w * k).toFloat() +
                    0.18f * sin(w * 2.0 * k).toFloat() * exp(-t * 3.8).toFloat() +
                    0.12f * sin(w * 6.27 * k).toFloat() * exp(-t * 18.0).toFloat()
                val body = 0.14f * sin(2.0 * PI * 115.0 * t).toFloat() * exp(-t * 22.0).toFloat()
                val s = (tine + body) * envA * envD * envR * vel * 0.62f
                left[idx] += s * (1f - pan * 0.52f)
                right[idx] += s * (0.48f + pan * 0.52f)
            }
        }
        applyWarmStereoReverb(left, right, wet = 0.44f)
    }

    /**
     * Warm Ambient Pad: lush slow-evolving detuned fifth/ninth synthesizer wash.
     */
    private fun fillWarmAmbientPad(left: FloatArray, right: FloatArray) {
        data class PadChord(val startSec: Double, val freqs: DoubleArray)
        val chords = listOf(
            PadChord(0.0, doubleArrayOf(130.81, 196.00, 246.94, 293.66)),  // Cmaj9
            PadChord(8.0, doubleArrayOf(110.00, 164.81, 196.00, 246.94)),  // Am9
            PadChord(16.0, doubleArrayOf(87.31, 130.81, 164.81, 220.00)),  // Fmaj7
            PadChord(24.0, doubleArrayOf(98.00, 146.83, 196.00, 220.00))   // G6sus
        )
        val total = left.size
        val len = (10.5 * SAMPLE_RATE).toInt()
        for (ch in chords) {
            val startIdx = (ch.startSec * SAMPLE_RATE).toInt()
            var lpL = 0f
            var lpR = 0f
            for (k in 0 until len) {
                val idx = startIdx + k
                if (idx >= total) break
                val frac = k.toDouble() / len
                val env = sin(PI * frac).toFloat().pow(1.45f)
                val t = k.toDouble() / SAMPLE_RATE
                val cutoff = 0.08f + 0.09f * sin(PI * frac).toFloat()
                var sumL = 0.0
                var sumR = 0.0
                for ((fi, f) in ch.freqs.withIndex()) {
                    val wL = 2.0 * PI * (f * 0.9982) * t
                    val wR = 2.0 * PI * (f * 1.0018) * t
                    val weight = if (fi == 0) 0.34 else 0.22
                    sumL += (sin(wL) + 0.22 * sin(wL * 2.0)) * weight
                    sumR += (sin(wR) + 0.22 * sin(wR * 2.0)) * weight
                }
                lpL += cutoff * (sumL.toFloat() * env - lpL)
                lpR += cutoff * (sumR.toFloat() * env - lpR)
                left[idx] += lpL * 0.65f
                right[idx] += lpR * 0.65f
            }
        }
        applyWarmStereoReverb(left, right, wet = 0.50f)
    }

    /**
     * Soft Wind Chimes: gentle hollow pentatonic chimes swaying in faint twilight breeze.
     */
    private fun fillSoftWindChimes(left: FloatArray, right: FloatArray) {
        val rng = Random(5123)
        var airL = 0f; var airR = 0f
        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val breeze = 0.65f + 0.35f * sin(2.0 * PI * (2.0 / 32.0) * t).toFloat()
            airL = (airL + 0.022f * nextGaussian(rng) * 0.08f) / 1.022f
            airR = (airR + 0.022f * nextGaussian(rng) * 0.08f) / 1.022f
            left[i] = airL * breeze
            right[i] = airR * breeze
        }
        val notes = doubleArrayOf(523.25, 587.33, 659.25, 783.99, 880.00, 1046.50)
        val total = left.size
        var cursor = (SAMPLE_RATE * 0.7).toInt()
        val attack = (0.015 * SAMPLE_RATE).toInt().coerceAtLeast(1)
        val release = (0.60 * SAMPLE_RATE).toInt()
        while (cursor < total - SAMPLE_RATE * 3) {
            val f = notes[rng.nextInt(notes.size)]
            val len = (SAMPLE_RATE * (4.0 + rng.nextDouble() * 1.8)).toInt()
            val pan = 0.18f + rng.nextFloat() * 0.64f
            val vel = 0.14f + rng.nextFloat() * 0.14f
            val w = 2.0 * PI * f / SAMPLE_RATE
            for (k in 0 until len) {
                val idx = cursor + k
                if (idx >= total) break
                val t = k.toDouble() / SAMPLE_RATE
                val envA = if (k < attack) sin((k.toDouble() / attack) * (PI / 2.0)).toFloat() else 1f
                val envD = exp(-t * 0.92).toFloat()
                val rem = len - 1 - k
                val envR = if (rem < release) sin((rem.toDouble() / release) * (PI / 2.0)).toFloat() else 1f
                val tone = sin(w * k).toFloat() + 0.18f * sin(w * 2.76 * k).toFloat() * exp(-t * 2.8).toFloat()
                val s = tone * envA * envD * envR * vel
                left[idx] += s * (1f - pan * 0.58f)
                right[idx] += s * (0.42f + pan * 0.58f)
            }
            cursor += (SAMPLE_RATE * (1.6 + rng.nextDouble() * 3.0)).toInt()
        }
        applyWarmStereoReverb(left, right, wet = 0.56f)
    }

    /**
     * Heavy Rain on Tent: dense warm rainfall muffled softly by taut canvas shelter.
     */
    private fun fillHeavyRainTent(left: FloatArray, right: FloatArray) {
        fillPinkChannel(left, 6101, gain = 0.11f)
        fillPinkChannel(right, 6102, gain = 0.11f)
        val rng = Random(6105)
        var lpL1 = 0f; var lpL2 = 0f
        var lpR1 = 0f; var lpR2 = 0f
        val drops = 8
        val dropAmp = FloatArray(drops)
        val dropPan = FloatArray(drops) { 0.5f }
        val dropLp = FloatArray(drops)
        val dropCut = FloatArray(drops) { 0.25f }

        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val gust = 0.86f + 0.14f * sin(2.0 * PI * (2.0 / 32.0) * t).toFloat()
            lpL1 += 0.20f * (left[i] - lpL1)
            lpL2 += 0.032f * (left[i] - lpL2)
            lpR1 += 0.20f * (right[i] - lpR1)
            lpR2 += 0.032f * (right[i] - lpR2)

            var outL = (lpL1 * 1.15f - lpL2 * 0.28f) * gust
            var outR = (lpR1 * 1.15f - lpR2 * 0.28f) * gust

            for (d in 0 until drops) {
                if (dropAmp[d] < 0.0008f && rng.nextFloat() < 0.00085f) {
                    dropAmp[d] = 0.035f + rng.nextFloat() * 0.075f
                    dropPan[d] = 0.12f + rng.nextFloat() * 0.76f
                    dropCut[d] = 0.18f + rng.nextFloat() * 0.22f
                }
                if (dropAmp[d] > 0.0008f) {
                    dropLp[d] += dropCut[d] * (nextGaussian(rng) * dropAmp[d] - dropLp[d])
                    val p = dropPan[d]
                    outL += dropLp[d] * (1f - p)
                    outR += dropLp[d] * p
                    dropAmp[d] *= 0.985f
                }
            }
            left[i] = outL
            right[i] = outR
        }
    }

    /**
     * Babbling Brook: flowing multi-band stream bed with soft organic water-bubble resonances.
     */
    private fun fillBabblingBrook(left: FloatArray, right: FloatArray) {
        fillPinkChannel(left, 6201, gain = 0.08f)
        fillPinkChannel(right, 6202, gain = 0.08f)
        val rng = Random(6209)
        var lpL = 0f; var lpR = 0f
        var hpL = 0f; var hpR = 0f

        val bubbles = 5
        val bPhase = DoubleArray(bubbles)
        val bFreq = DoubleArray(bubbles) { 450.0 }
        val bAmp = FloatArray(bubbles)
        val bPan = FloatArray(bubbles) { 0.5f }
        val bSweep = DoubleArray(bubbles)
        val twoPiOverSr = 2.0 * PI / SAMPLE_RATE

        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val flowL = 0.78f + 0.22f * sin(2.0 * PI * (3.0 / 32.0) * t).toFloat()
            val flowR = 0.78f + 0.22f * sin(2.0 * PI * (3.0 / 32.0) * t + 1.1).toFloat()
            lpL += 0.26f * (left[i] - lpL)
            hpL += 0.045f * (lpL - hpL)
            lpR += 0.26f * (right[i] - lpR)
            hpR += 0.045f * (lpR - hpR)

            var outL = (lpL - hpL * 0.55f) * 1.18f * flowL
            var outR = (lpR - hpR * 0.55f) * 1.18f * flowR

            for (b in 0 until bubbles) {
                if (bAmp[b] < 0.001f && rng.nextFloat() < 0.00045f) {
                    bAmp[b] = 0.025f + rng.nextFloat() * 0.042f
                    bFreq[b] = 320.0 + rng.nextDouble() * 520.0
                    bSweep[b] = 0.008 + rng.nextDouble() * 0.015
                    bPan[b] = 0.15f + rng.nextFloat() * 0.70f
                    bPhase[b] = 0.0
                }
                if (bAmp[b] > 0.001f) {
                    bPhase[b] += twoPiOverSr * bFreq[b]
                    bFreq[b] += bSweep[b]
                    val s = sin(bPhase[b]).toFloat() * bAmp[b]
                    val p = bPan[b]
                    outL += s * (1f - p)
                    outR += s * p
                    bAmp[b] *= 0.9965f
                }
            }
            left[i] = outL
            right[i] = outR
        }
    }

    /**
     * Cozy Cat Purr: warm rhythmic ~26 Hz feline purr over gentle inhale/exhale breathing cycle.
     */
    private fun fillCozyCatPurr(left: FloatArray, right: FloatArray) {
        val rng = Random(6301)
        var bL = 0f; var bR = 0f
        var lpL = 0f; var lpR = 0f
        var phase = 0.0
        val twoPiOverSr = 2.0 * PI / SAMPLE_RATE
        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            // 10 calm respiratory cycles across 32s (inhale slightly stronger than exhale)
            val breathPhase = (2.0 * PI * (10.0 / 32.0) * t)
            val inhale = (0.5 + 0.5 * sin(breathPhase)).toFloat()
            val purrEnv = 0.30f + 0.70f * inhale.pow(1.4f)
            val purrFreq = 24.5 + 2.5 * sin(breathPhase)
            phase += twoPiOverSr * purrFreq
            val throat = (0.55 + 0.45 * sin(phase)).toFloat()

            bL = (bL + 0.042f * nextGaussian(rng) * 0.38f) / 1.042f
            bR = (bR + 0.042f * nextGaussian(rng) * 0.38f) / 1.042f
            val subTone = sin(phase).toFloat() * 0.14f + sin(phase * 2.0).toFloat() * 0.06f
            val rawL = (bL * 1.9f * throat + subTone) * purrEnv
            val rawR = (bR * 1.9f * throat + subTone * 0.96f) * purrEnv
            lpL += 0.09f * (rawL - lpL)
            lpR += 0.09f * (rawR - lpR)
            left[i] = lpL * 0.85f + lpR * 0.15f
            right[i] = lpR * 0.85f + lpL * 0.15f
        }
    }

    /**
     * Airplane Cabin Hum: steady pressurized cruising roar with faint air-vent whisper.
     */
    private fun fillAirplaneCabin(left: FloatArray, right: FloatArray) {
        val rngL = Random(6401)
        val rngR = Random(6402)
        var bL = 0f; var bR = 0f
        var ventL = 0f; var ventR = 0f
        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val nL = nextGaussian(rngL) * 0.35f
            val nR = nextGaussian(rngR) * 0.35f
            bL = (bL + 0.025f * nL) / 1.025f
            bR = (bR + 0.025f * nR) / 1.025f
            ventL += 0.12f * (nL * 0.085f - ventL)
            ventR += 0.12f * (nR * 0.085f - ventR)
            val drift = 0.96f + 0.04f * sin(2.0 * PI * (2.0 / 32.0) * t).toFloat()
            left[i] = ((bL * 2.05f + ventL) * 0.80f + (bR * 2.05f + ventR) * 0.20f) * drift
            right[i] = ((bR * 2.05f + ventR) * 0.80f + (bL * 2.05f + ventL) * 0.20f) * drift
        }
    }

    /**
     * Soft Vinyl Crackle: warm analog surface floor with sparse tiny dusty-record pops.
     */
    private fun fillVinylCrackle(left: FloatArray, right: FloatArray) {
        fillPinkChannel(left, 6501, gain = 0.032f)
        fillPinkChannel(right, 6502, gain = 0.032f)
        val rng = Random(6509)
        var lpL = 0f; var lpR = 0f
        val ticks = 5
        val tickAmp = FloatArray(ticks)
        val tickPan = FloatArray(ticks) { 0.5f }
        for (i in left.indices) {
            lpL += 0.18f * (left[i] - lpL)
            lpR += 0.18f * (right[i] - lpR)
            var tL = 0f; var tR = 0f
            for (k in 0 until ticks) {
                if (tickAmp[k] < 0.001f && rng.nextFloat() < 0.00028f) {
                    tickAmp[k] = 0.05f + rng.nextFloat() * 0.13f
                    tickPan[k] = 0.20f + rng.nextFloat() * 0.60f
                }
                if (tickAmp[k] > 0.001f) {
                    val pulse = nextGaussian(rng) * tickAmp[k]
                    tL += pulse * (1f - tickPan[k])
                    tR += pulse * tickPan[k]
                    tickAmp[k] *= 0.90f
                }
            }
            left[i] = lpL * 1.45f + tL * 0.70f
            right[i] = lpR * 1.45f + tR * 0.70f
        }
    }

    /**
     * Delta Sleep Drone (Headphones): gentle 110 Hz L / 112 Hz R (2 Hz Delta beat)
     * cushioned inside warm filtered pink air. Exact integer cycles across 32s for seamless looping.
     */
    private fun fillDeltaBinaural(left: FloatArray, right: FloatArray) {
        fillPinkChannel(left, 6601, gain = 0.050f)
        fillPinkChannel(right, 6602, gain = 0.050f)
        var lpL = 0f; var lpR = 0f
        val wL = 2.0 * PI * 110.0 / SAMPLE_RATE
        val wR = 2.0 * PI * 112.0 / SAMPLE_RATE
        val wSub = 2.0 * PI * 55.0 / SAMPLE_RATE
        for (i in left.indices) {
            lpL += 0.065f * (left[i] - lpL)
            lpR += 0.065f * (right[i] - lpR)
            val sub = sin(wSub * i).toFloat() * 0.08f
            val toneL = sin(wL * i).toFloat() * 0.24f + sub
            val toneR = sin(wR * i).toFloat() * 0.24f + sub
            left[i] = lpL * 1.35f + toneL
            right[i] = lpR * 1.35f + toneR
        }
    }

    private data class PianoNote(
        val startSec: Double,
        val freqHz: Double,
        val durSec: Double,
        val velocity: Float,
        val pan: Float
    )

    private fun buildStereoWavHeader(totalAudioLen: Long, sampleRate: Int): ByteArray {
        val totalDataLen = totalAudioLen + 36
        val byteRate = sampleRate * CHANNELS * 2

        val header = ByteArray(44)
        header[0] = 'R'.code.toByte()
        header[1] = 'I'.code.toByte()
        header[2] = 'F'.code.toByte()
        header[3] = 'F'.code.toByte()
        header[4] = (totalDataLen and 0xff).toByte()
        header[5] = ((totalDataLen shr 8) and 0xff).toByte()
        header[6] = ((totalDataLen shr 16) and 0xff).toByte()
        header[7] = ((totalDataLen shr 24) and 0xff).toByte()
        header[8] = 'W'.code.toByte()
        header[9] = 'A'.code.toByte()
        header[10] = 'V'.code.toByte()
        header[11] = 'E'.code.toByte()
        header[12] = 'f'.code.toByte()
        header[13] = 'm'.code.toByte()
        header[14] = 't'.code.toByte()
        header[15] = ' '.code.toByte()
        header[16] = 16
        header[17] = 0
        header[18] = 0
        header[19] = 0
        header[20] = 1 // PCM
        header[21] = 0
        header[22] = CHANNELS.toByte()
        header[23] = 0
        header[24] = (sampleRate and 0xff).toByte()
        header[25] = ((sampleRate shr 8) and 0xff).toByte()
        header[26] = ((sampleRate shr 16) and 0xff).toByte()
        header[27] = ((sampleRate shr 24) and 0xff).toByte()
        header[28] = (byteRate and 0xff).toByte()
        header[29] = ((byteRate shr 8) and 0xff).toByte()
        header[30] = ((byteRate shr 16) and 0xff).toByte()
        header[31] = ((byteRate shr 24) and 0xff).toByte()
        header[32] = (CHANNELS * 2).toByte()
        header[33] = 0
        header[34] = 16
        header[35] = 0
        header[36] = 'd'.code.toByte()
        header[37] = 'a'.code.toByte()
        header[38] = 't'.code.toByte()
        header[39] = 'a'.code.toByte()
        header[40] = (totalAudioLen and 0xff).toByte()
        header[41] = ((totalAudioLen shr 8) and 0xff).toByte()
        header[42] = ((totalAudioLen shr 16) and 0xff).toByte()
        header[43] = ((totalAudioLen shr 24) and 0xff).toByte()
        return header
    }

    private fun writeStereoWavStreaming(
        file: File,
        left: FloatArray,
        right: FloatArray,
        totalFrames: Int,
        sampleRate: Int
    ) {
        val totalAudioLen = totalFrames.toLong() * CHANNELS * 2L
        val header = buildStereoWavHeader(totalAudioLen, sampleRate)
        val chunk = ByteArray(STREAM_CHUNK_FRAMES * CHANNELS * 2)

        BufferedOutputStream(FileOutputStream(file), chunk.size).use { out ->
            out.write(header)
            var frameIdx = 0
            while (frameIdx < totalFrames) {
                val framesInChunk = minOf(STREAM_CHUNK_FRAMES, totalFrames - frameIdx)
                var outPos = 0
                for (i in 0 until framesInChunk) {
                    val idx = frameIdx + i
                    val lSample = (left[idx].coerceIn(-0.96f, 0.96f) * 32767.0f).toInt().coerceIn(-32768, 32767)
                    val rSample = (right[idx].coerceIn(-0.96f, 0.96f) * 32767.0f).toInt().coerceIn(-32768, 32767)
                    chunk[outPos++] = (lSample and 0xFF).toByte()
                    chunk[outPos++] = ((lSample shr 8) and 0xFF).toByte()
                    chunk[outPos++] = (rSample and 0xFF).toByte()
                    chunk[outPos++] = ((rSample shr 8) and 0xFF).toByte()
                }
                out.write(chunk, 0, outPos)
                frameIdx += framesInChunk
            }
        }
    }

    internal fun writeStereoWavHeaderAndData(file: File, pcmData: ByteArray, sampleRate: Int) {
        val header = buildStereoWavHeader(pcmData.size.toLong(), sampleRate)
        FileOutputStream(file).use { out ->
            out.write(header)
            out.write(pcmData)
        }
    }
}
