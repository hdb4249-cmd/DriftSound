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
    SINGING_BOWLS
}

object NoiseGenerator {

    internal const val SAMPLE_RATE = 44100
    private const val CHANNELS = 2
    private const val DURATION_SECONDS = 32
    private const val CROSSFADE_SAMPLES = 88200 // 2.0s equal-power crossfade for silky loop seam
    private const val WAV_HEADER_BYTES = 44L
    private const val EXPECTED_WAV_BYTES = WAV_HEADER_BYTES + (SAMPLE_RATE * DURATION_SECONDS * CHANNELS * 2L)

    private const val CACHE_PREFIX = "dsp_v4_stereo_"
    private const val STREAM_CHUNK_FRAMES = 4096 // 16KB per chunk (4096 frames * 4 bytes)
    private const val STALE_TMP_AGE_MS = 60_000L

    private val typeLocks = ConcurrentHashMap<NoiseType, Any>()
    private val renderPermits = Semaphore(2, true)

    fun getOrGenerateNoiseFile(context: Context, type: NoiseType): File {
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

            // Clean up older v2 / v3 files so previously generated broken audio is never reused
            listOf(
                "dsp_v2_${type.name.lowercase(Locale.ROOT)}.wav",
                "dsp_v3_stereo_${type.name.lowercase(Locale.ROOT)}.wav"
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
    }

    /**
     * Removes a cached generated WAV (and any leftover temp file) for a specific sound type so
     * a corrupted file can never persist across retries or restarts.
     */
    fun deleteCachedFile(context: Context, type: NoiseType) {
        val lock = typeLocks.computeIfAbsent(type) { Any() }
        synchronized(lock) {
            val dir = File(context.filesDir, "dsp_audio")
            if (!dir.exists()) return
            val baseName = "${CACHE_PREFIX}${type.name.lowercase(Locale.ROOT)}.wav"
            File(dir, baseName).takeIf { it.exists() }?.delete()
            File(dir, "$baseName.tmp").takeIf { it.exists() }?.delete()
        }
    }

    /**
     * Startup hygiene sweep: deletes any temp files, outdated dsp_v2/v3 WAVs, and any current
     * WAV files that fail header/size/PCM integrity checks.
     */
    fun cleanupStaleAudioFiles(context: Context) {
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
    }

    /**
     * Strictly validates a generated stereo 44.1kHz 16-bit PCM WAV file:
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
        val r = 0.9992f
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
                    dropAmp[d] *= 0.992f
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
            bL0 = 0.9955f * bL0 + nL * 0.055f
            bL1 = 0.972f * bL1 + nL * 0.13f
            bR0 = 0.9955f * bR0 + nR * 0.055f
            bR1 = 0.972f * bR1 + nR * 0.13f

            val surfL = bL0 * 1.45f + bL1 * 0.55f * swellL
            val surfR = bR0 * 1.45f + bR1 * 0.55f * swellR
            lpL += (0.03f + 0.14f * swellL) * (surfL - lpL)
            lpR += (0.03f + 0.14f * swellR) * (surfR - lpR)

            left[i] = lpL * (0.48f + 0.62f * swellL)
            right[i] = lpR * (0.48f + 0.62f * swellR)
        }
    }

    private fun fillStereoThunder(left: FloatArray, right: FloatArray) {
        fillStereoRain(left, right)
        val rngL = Random(601)
        val rngR = Random(602)
        var rL = 0f; var subL = 0f
        var rR = 0f; var subR = 0f
        var env = 0f
        var panL = 0.6f
        var panR = 0.4f
        val total = left.size
        // 2 soft distant rolling rumbles spaced peacefully far apart inside the 32s stereo bed
        val rollStart1 = SAMPLE_RATE * 5
        val rollStart2 = SAMPLE_RATE * 19

        for (i in left.indices) {
            if (i == rollStart1 || i == rollStart2) {
                env = 0.90f
                if (i == rollStart1) { panL = 0.72f; panR = 0.38f } else { panL = 0.40f; panR = 0.72f }
            }
            left[i] *= 0.62f
            right[i] *= 0.62f
            if (env > 0.001f) {
                rL = rL * 0.993f + nextGaussian(rngL) * 0.05f
                subL = subL * 0.9965f + rL * 0.045f
                rR = rR * 0.993f + nextGaussian(rngR) * 0.05f
                subR = subR * 0.9965f + rR * 0.045f
                val swell = 0.72f + 0.28f * sin(2.0 * PI * 1.9 * i / SAMPLE_RATE).toFloat()
                left[i] += subL * env * swell * panL * 4.5f
                right[i] += subR * env * swell * panR * 4.5f
                env *= 0.99996f
            }
            if (i > total - SAMPLE_RATE * 3) env *= 0.9997f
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
            lpL += (0.012f + 0.042f * gustL) * (wL - lpL)
            bpL += (0.032f + 0.075f * leaf) * ((lpL - bpL) * 0.85f)
            lpR += (0.012f + 0.042f * gustR) * (wR - lpR)
            bpR += (0.032f + 0.075f * leaf) * ((lpR - bpR) * 0.85f)

            left[i] = (lpL * 0.95f + bpL * 1.25f) * (0.46f + 0.58f * gustL)
            right[i] = (lpR * 0.95f + bpR * 1.25f) * (0.46f + 0.58f * gustR)
        }
    }

    private fun fillStereoFan(left: FloatArray, right: FloatArray) {
        val rngL = Random(801)
        val rngR = Random(802)
        var bL = 0f; var lpL = 0f
        var bR = 0f; var lpR = 0f
        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            bL = (bL + 0.022f * nextGaussian(rngL) * 0.34f) / 1.022f
            bR = (bR + 0.022f * nextGaussian(rngR) * 0.34f) / 1.022f
            val blade = 0.91f + 0.09f * sin(2.0 * PI * 8.0 * t).toFloat()
            val motor = 0.018f * sin(2.0 * PI * 58.0 * t).toFloat()
            lpL += 0.11f * (bL * 2.3f - lpL)
            lpR += 0.11f * (bR * 2.3f - lpR)
            left[i] = (lpL * 0.82f + lpR * 0.18f) * blade + motor
            right[i] = (lpR * 0.82f + lpL * 0.18f) * blade + motor
        }
    }

    private fun fillStereoCampfire(left: FloatArray, right: FloatArray) {
        val rngL = Random(901)
        val rngR = Random(902)
        val rngPop = Random(905)
        var emberL = 0f; var emberR = 0f
        var popEnv = 0f; var popPan = 0.5f; var popLp = 0f; var popDecay = 0.985f

        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val flameSwell = 0.85f + 0.15f * sin(2.0 * PI * (3.0 / 32.0) * t).toFloat()
            emberL = (emberL + 0.016f * nextGaussian(rngL) * 0.36f) / 1.016f
            emberR = (emberR + 0.016f * nextGaussian(rngR) * 0.36f) / 1.016f

            // Organic filtered-noise wood crackles (warm, never harsh metallic beeps)
            if (popEnv < 0.001f && rngPop.nextFloat() < 0.00055f) {
                popEnv = 0.10f + rngPop.nextFloat() * 0.22f
                popPan = 0.25f + rngPop.nextFloat() * 0.50f
                popDecay = 0.978f + rngPop.nextFloat() * 0.014f
            }
            var cL = 0f; var cR = 0f
            if (popEnv > 0.001f) {
                val burst = nextGaussian(rngPop) * popEnv
                popLp += 0.45f * (burst - popLp)
                val crisp = burst - popLp * 0.65f
                cL = crisp * (1f - popPan)
                cR = crisp * popPan
                popEnv *= popDecay
            }

            left[i] = emberL * 2.1f * flameSwell + cL
            right[i] = emberR * 2.1f * flameSwell + cR
        }
    }

    private fun fillStereoCrickets(left: FloatArray, right: FloatArray) {
        val rngL = Random(1001)
        val rngR = Random(1002)
        var airL = 0f; var airR = 0f
        var lpL = 0f; var lpR = 0f
        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            airL = (airL + 0.014f * nextGaussian(rngL) * 0.16f) / 1.014f
            airR = (airR + 0.014f * nextGaussian(rngR) * 0.16f) / 1.014f

            // Soft, warm distant meadow crickets with organic slow amplitude breathing
            val c1Cycle = t % 2.0
            val c1Env = if (c1Cycle < 0.48) {
                val p = c1Cycle % 0.12
                if (p < 0.065) sin(PI * p / 0.065).toFloat() else 0f
            } else 0f
            val c1 = sin(2.0 * PI * 3650.0 * t + 0.2 * sin(2.0 * PI * 22.0 * t)).toFloat() * c1Env * 0.036f

            val c2Cycle = (t + 1.15) % 2.6667
            val c2Env = if (c2Cycle < 0.40) {
                val p = c2Cycle % 0.10
                if (p < 0.055) sin(PI * p / 0.055).toFloat() else 0f
            } else 0f
            val c2 = sin(2.0 * PI * 3380.0 * t).toFloat() * c2Env * 0.028f

            val rawL = airL * 1.45f + c1 * 0.72f + c2 * 0.35f
            val rawR = airR * 1.45f + c1 * 0.35f + c2 * 0.72f
            lpL += 0.38f * (rawL - lpL)
            lpR += 0.38f * (rawR - lpR)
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
            bL = (bL + 0.014f * nextGaussian(rngL) * 0.35f) / 1.014f
            bR = (bR + 0.014f * nextGaussian(rngR) * 0.35f) / 1.014f
            val swellL = 0.78f + 0.22f * sin(2.0 * PI * (2.0 / 32.0) * t).toFloat()
            val swellR = 0.78f + 0.22f * sin(2.0 * PI * (2.0 / 32.0) * t + 1.2).toFloat()
            lpL += 0.055f * (bL * 2.4f - lpL)
            lpR += 0.055f * (bR * 2.4f - lpR)
            left[i] = lpL * swellL
            right[i] = lpR * swellR
        }
    }

    private fun fillStereoTrain(left: FloatArray, right: FloatArray) {
        val rngL = Random(1201)
        val rngR = Random(1202)
        var bL = 0f; var bR = 0f
        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            bL = (bL + 0.018f * nextGaussian(rngL) * 0.38f) / 1.018f
            bR = (bR + 0.018f * nextGaussian(rngR) * 0.38f) / 1.018f
            // Soft warm distant sleeper-car rail rhythm (every 1.6s -> 20 cycles in 32s)
            val beatPos = t % 1.6
            val thump1 = if (beatPos < 0.14) exp(-beatPos * 24.0).toFloat() else 0f
            val thump2 = if (beatPos in 0.26..0.40) exp(-(beatPos - 0.26) * 24.0).toFloat() else 0f
            val clack = (thump1 + thump2 * 0.78f) * (0.09f * sin(2.0 * PI * 82.0 * t).toFloat() + nextGaussian(rngL) * 0.025f)
            left[i] = bL * 2.2f + clack * 0.92f
            right[i] = bR * 2.2f + clack * 0.85f
        }
    }

    // --- Built-in Slow Soothing Stereo Instrumental Soundscapes (32s Seamless) ---

    private fun applyWarmStereoReverb(left: FloatArray, right: FloatArray, wet: Float = 0.38f) {
        // Multi-tap Schroeder-style stereo shimmer delay tail using compact circular ring buffers
        val tapsL = intArrayOf(3109, 5413, 8821, 13241)
        val tapsR = intArrayOf(3571, 6131, 9677, 14519)
        val gains = floatArrayOf(0.45f, 0.34f, 0.24f, 0.16f)
        val ringSize = 14520 // max(tapsL, tapsR) + 1
        val histL = FloatArray(ringSize)
        val histR = FloatArray(ringSize)
        var writeIdx = 0
        var dampL = 0f
        var dampR = 0f
        val dryGain = 1f - wet * 0.35f
        for (i in left.indices) {
            val inL = left[i]
            val inR = right[i]
            histL[writeIdx] = inL
            histR[writeIdx] = inR

            var revL = 0f
            var revR = 0f
            for (k in tapsL.indices) {
                val tapL = tapsL[k]
                if (i >= tapL) {
                    val idxL = (writeIdx - tapL + ringSize) % ringSize
                    revL += (histL[idxL] * 0.7f + histR[idxL] * 0.3f) * gains[k]
                }
                val tapR = tapsR[k]
                if (i >= tapR) {
                    val idxR = (writeIdx - tapR + ringSize) % ringSize
                    revR += (histR[idxR] * 0.7f + histL[idxR] * 0.3f) * gains[k]
                }
            }
            dampL += 0.24f * (revL - dampL)
            dampR += 0.24f * (revR - dampR)
            left[i] = inL * dryGain + dampL * wet
            right[i] = inR * dryGain + dampR * wet
            writeIdx++
            if (writeIdx == ringSize) writeIdx = 0
        }
    }

    /**
     * Slow Night Piano: warm felt-piano slow chordal melody in D major / B minor (~45 BPM)
     * with soft overtone decay and gentle stereo reverb.
     */
    private fun fillSlowPiano(left: FloatArray, right: FloatArray) {
        // Notes: (startSec, freqHz, durSec, velocity, pan [0..1])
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

        val total = left.size
        val releaseSamples = (0.55 * SAMPLE_RATE).toInt()
        for (n in notes) {
            val startIdx = (n.startSec * SAMPLE_RATE).toInt()
            val len = (n.durSec * SAMPLE_RATE).toInt()
            val attack = (0.045 * SAMPLE_RATE).toInt().coerceAtLeast(1)
            val w1 = 2.0 * PI * n.freqHz / SAMPLE_RATE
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
                // Felt piano warmth: fundamental + gentle 2nd + faint 3rd harmonic decaying faster
                val h1 = sin(w1 * k).toFloat()
                val h2 = sin(w1 * 2.0 * k).toFloat() * 0.28f * exp(-tSec * 1.1).toFloat()
                val h3 = sin(w1 * 3.0 * k).toFloat() * 0.08f * exp(-tSec * 2.1).toFloat()
                val sample = (h1 + h2 + h3) * envAttack * envDecay * envRelease * n.velocity * 0.52f
                left[idx] += sample * (1f - n.pan * 0.55f)
                right[idx] += sample * (0.45f + n.pan * 0.55f)
            }
        }
        applyWarmStereoReverb(left, right, wet = 0.44f)
    }

    /**
     * Soft Acoustic Guitar: warm plucked nylon-string arpeggios via DC-free Karplus-Strong
     * physical modeling with smooth thumb-attack and click-free release in open tuning.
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
        for (p in plucks) {
            val exactPeriod = SAMPLE_RATE.toDouble() / p.freqHz
            // Account for the 0.5-sample phase delay of the two-point Karplus-Strong averaging filter
            val period = (exactPeriod - 0.5).roundToInt().coerceIn(20, 2000)
            val ring = FloatArray(period)
            // Soft thumb-plucked nylon excitation with strict DC-mean removal and circular smoothing
            var smooth = 0f
            var mean = 0f
            for (j in 0 until period) {
                smooth += 0.22f * (nextGaussian(rng) * 0.42f - smooth)
                ring[j] = smooth
                mean += smooth
            }
            mean /= period.toFloat()
            for (j in 0 until period) {
                ring[j] -= mean
            }
            // Two circular averaging passes eliminate wrap-around discontinuity at ring[period-1] -> ring[0]
            repeat(2) {
                val first = ring[0]
                for (j in 0 until period) {
                    val nxt = if (j + 1 < period) ring[j + 1] else first
                    ring[j] = (ring[j] + nxt) * 0.5f
                }
            }

            val startIdx = (p.startSec * SAMPLE_RATE).toInt()
            val len = (p.durSec * SAMPLE_RATE).toInt()
            var ptr = 0
            var bodyLp = 0f
            for (k in 0 until len) {
                val idx = startIdx + k
                if (idx >= total) break
                val curr = ring[ptr]
                val next = ring[(ptr + 1) % period]
                // Gentle nylon string damping
                ring[ptr] = (curr * 0.5f + next * 0.5f) * 0.9968f
                ptr = (ptr + 1) % period

                val fadeIn = if (k < attackSamples) sin((k.toDouble() / attackSamples) * (PI / 2.0)).toFloat() else 1f
                val rem = len - 1 - k
                val fadeOut = if (rem < releaseSamples) {
                    sin((rem.toDouble() / releaseSamples) * (PI / 2.0)).toFloat()
                } else 1f
                bodyLp += 0.28f * (curr - bodyLp)
                val s = bodyLp * p.velocity * fadeIn * fadeOut * 1.55f
                left[idx] += s * (1f - p.pan * 0.50f)
                right[idx] += s * (0.50f + p.pan * 0.50f)
            }
        }
        applyWarmStereoReverb(left, right, wet = 0.42f)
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
                val attack = if (k < 1100) sin((k.toDouble() / 1100.0) * (PI / 2.0)).toFloat() else 1f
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
     * Deep Cello Lullaby: warm bowed low cello fifths & octaves breathing gently in stereo.
     * Uses exact phase accumulation for musical vibrato (zero FM runaway distortion).
     */
    private fun fillDeepCelloLullaby(left: FloatArray, right: FloatArray) {
        val chords = listOf(
            Triple(0.0, 98.00, 146.83),   // G2 + D3
            Triple(8.0, 110.00, 164.81),  // A2 + E3
            Triple(16.0, 82.41, 123.47),  // E2 + B2
            Triple(24.0, 98.00, 146.83)   // G2 + D3
        )
        val total = left.size
        val chordSamples = (9.6 * SAMPLE_RATE).toInt()
        val twoPiOverSr = 2.0 * PI / SAMPLE_RATE
        for ((startSec, f1, f2) in chords) {
            val startIdx = (startSec * SAMPLE_RATE).toInt()
            var phase1 = 0.0
            var phase2 = 0.4
            var phase3 = 0.9
            var bodyLpL = 0f
            var bodyLpR = 0f

            for (k in 0 until chordSamples) {
                val idx = startIdx + k
                if (idx >= total) break
                val frac = k.toDouble() / chordSamples
                // Smooth bow swell envelope (gradual rise & peaceful release to exact zero)
                val bow = sin(PI * frac).toFloat().pow(1.45f)
                val t = k.toDouble() / SAMPLE_RATE

                // Gentle, realistic cello vibrato (±0.22% pitch at 4.0 Hz, blooming after bow attack)
                val vibDepth = 0.0022 * (frac / 0.25).coerceIn(0.0, 1.0)
                val vibFactor = 1.0 + vibDepth * sin(2.0 * PI * 4.0 * t)
                phase1 += twoPiOverSr * (f1 * vibFactor)
                phase2 += twoPiOverSr * (f2 * vibFactor)
                phase3 += twoPiOverSr * (f2 * 2.0 * (1.0 + vibDepth * 0.6 * sin(2.0 * PI * 3.8 * t)))

                // Warm wooden cello overtone spectrum (fundamental + rich 2nd + soft 3rd + faint 4th)
                val s1 = (
                    sin(phase1) +
                        0.42 * sin(phase1 * 2.0) +
                        0.16 * sin(phase1 * 3.0) +
                        0.05 * sin(phase1 * 4.0)
                    ).toFloat() * 0.22f
                val s2 = (
                    sin(phase2) +
                        0.32 * sin(phase2 * 2.0) +
                        0.10 * sin(phase2 * 3.0)
                    ).toFloat() * 0.16f
                val s3 = sin(phase3).toFloat() * 0.055f

                // Soft cello body warmth low-pass (~1.4 kHz roll-off)
                val rawL = (s1 * 0.85f + s2 * 0.55f + s3 * 0.45f) * bow
                val rawR = (s1 * 0.60f + s2 * 0.85f + s3 * 0.70f) * bow
                bodyLpL += 0.18f * (rawL - bodyLpL)
                bodyLpR += 0.18f * (rawR - bodyLpR)

                left[idx] += bodyLpL
                right[idx] += bodyLpR
            }
        }
        applyWarmStereoReverb(left, right, wet = 0.45f)
    }

    /**
     * Bamboo Night Flute: soft breathy low-register meditation flute phrases over gentle twilight air.
     * Uses exact phase accumulation for pure, crystal-clear musical vibrato.
     */
    private fun fillBambooFlute(left: FloatArray, right: FloatArray) {
        val rng = Random(3031)
        // Soft whispery twilight air underneath
        var airL = 0f
        var airR = 0f
        for (i in left.indices) {
            airL = (airL + 0.015f * nextGaussian(rng) * 0.09f) / 1.015f
            airR = (airR + 0.015f * nextGaussian(rng) * 0.09f) / 1.015f
            left[i] = airL * 0.75f
            right[i] = airR * 0.75f
        }

        // Slow meditative pentatonic flute phrases (D4, E4, F#4, A4, E4, D4)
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

                // Pure phase-accumulated flute vibrato (±0.28% pitch at 4.3 Hz, blooming gently)
                val vibBloom = (frac / 0.32).coerceIn(0.0, 1.0)
                val instFreq = p.freqHz * (1.0 + 0.0028 * vibBloom * sin(2.0 * PI * 4.3 * t))
                phase += twoPiOverSr * instFreq

                val rawTone = (
                    sin(phase) +
                        0.15 * sin(phase * 2.0) +
                        0.03 * sin(phase * 3.0)
                    ).toFloat()
                toneLp += 0.28f * (rawTone - toneLp)

                // Soft woody air chiff (band-limited breath noise)
                val n = nextGaussian(rng) * 0.035f
                breathLp += 0.16f * (n - breathLp)
                val breathBand = breathLp - breathHpPrev * 0.72f
                breathHpPrev = breathLp

                val s = (toneLp * 0.48f + breathBand * 0.75f) * env * p.velocity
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
        applyWarmStereoReverb(left, right, wet = 0.42f)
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
