package com.example.dsp

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

enum class SynthNoiseColor(val label: String, val slopeDescription: String) {
    WHITE("White", "0 dB/oct • Crisp"),
    PINK("Pink", "-3 dB/oct • Balanced"),
    BROWN("Brown", "-6 dB/oct • Deep")
}

/**
 * Pure Kotlin 2nd-order Butterworth Biquad filter using Direct Form II Transposed
 * in Double precision for rock-solid stability down to 20 Hz @ 44.1 kHz.
 */
class BiquadFilter(
    private val sampleRate: Double = 44100.0,
    private val isHighPass: Boolean
) {
    private var nb0 = 1.0
    private var nb1 = 0.0
    private var nb2 = 0.0
    private var na1 = 0.0
    private var na2 = 0.0

    private var z1 = 0.0
    private var z2 = 0.0
    private var lastCutoff = -1.0

    fun setCutoff(cutoffHz: Double) {
        val clamped = cutoffHz.coerceIn(15.0, sampleRate * 0.45)
        if (kotlin.math.abs(clamped - lastCutoff) < 0.05) return
        lastCutoff = clamped

        val w0 = 2.0 * PI * clamped / sampleRate
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val q = 0.7071067811865476 // Butterworth Q = 1/sqrt(2)
        val alpha = sinW0 / (2.0 * q)

        val b0: Double
        val b1: Double
        val b2: Double
        if (isHighPass) {
            b0 = (1.0 + cosW0) * 0.5
            b1 = -(1.0 + cosW0)
            b2 = (1.0 + cosW0) * 0.5
        } else {
            b0 = (1.0 - cosW0) * 0.5
            b1 = 1.0 - cosW0
            b2 = (1.0 - cosW0) * 0.5
        }

        val a0 = 1.0 + alpha
        val a1 = -2.0 * cosW0
        val a2 = 1.0 - alpha

        nb0 = b0 / a0
        nb1 = b1 / a0
        nb2 = b2 / a0
        na1 = a1 / a0
        na2 = a2 / a0
    }

    fun process(sample: Double): Double {
        val y = nb0 * sample + z1
        z1 = nb1 * sample - na1 * y + z2
        z2 = nb2 * sample - na2 * y
        if (!y.isFinite()) {
            reset()
            return 0.0
        }
        return y
    }

    fun reset() {
        z1 = 0.0
        z2 = 0.0
    }
}

/**
 * Pure JVM-testable DSP processor generating White, Pink, and Brown noise
 * chained through smooth 2nd-order Butterworth High-Pass & Low-Pass filters.
 */
class DspNoiseProcessor(
    private val sampleRate: Double = 44100.0,
    seed: Int = 2026
) {
    private val rng = Random(seed)
    private val hpf = BiquadFilter(sampleRate = sampleRate, isHighPass = true)
    private val lpf = BiquadFilter(sampleRate = sampleRate, isHighPass = false)

    // Pink noise Voss-McCartney state
    private val b = DoubleArray(7)
    // Brown noise leaky integrator state
    private var brownState = 0.0

    // Smoothed parameters to prevent zipper noise during slider sweeps
    private var currentHpfHz = 60.0
    private var currentLpfHz = 3600.0
    private var currentGain = 0.0

    init {
        hpf.setCutoff(currentHpfHz)
        lpf.setCutoff(currentLpfHz)
    }

    fun reset() {
        hpf.reset()
        lpf.reset()
        b.fill(0.0)
        brownState = 0.0
        currentGain = 0.0
    }

    fun processBlock(
        output: FloatArray,
        color: SynthNoiseColor,
        targetHpfHz: Float,
        targetLpfHz: Float,
        targetGain: Float
    ) {
        val safeHpf = targetHpfHz.toDouble().coerceIn(20.0, 4000.0)
        val safeLpf = targetLpfHz.toDouble().coerceIn((safeHpf * 1.25).coerceAtLeast(150.0), 16000.0)
        val safeGain = targetGain.toDouble().coerceIn(0.0, 1.0)

        for (i in output.indices) {
            // Smooth parameter transitions sample-by-sample
            currentHpfHz += 0.0025 * (safeHpf - currentHpfHz)
            currentLpfHz += 0.0025 * (safeLpf - currentLpfHz)
            currentGain += 0.003 * (safeGain - currentGain)

            if ((i and 15) == 0) {
                hpf.setCutoff(currentHpfHz)
                lpf.setCutoff(currentLpfHz)
            }

            val rawSample = nextColorSample(color)
            val filtered = lpf.process(hpf.process(rawSample))
            val scaled = tanh(filtered * 1.15) * currentGain
            output[i] = scaled.toFloat().coerceIn(-0.98f, 0.98f)
        }
    }

    private fun nextGaussian(): Double {
        val u1 = rng.nextDouble().coerceAtLeast(1e-7)
        val u2 = rng.nextDouble()
        return sqrt(-2.0 * kotlin.math.ln(u1)) * cos(2.0 * PI * u2)
    }

    private fun nextColorSample(color: SynthNoiseColor): Double {
        val white = nextGaussian() * 0.30
        return when (color) {
            SynthNoiseColor.WHITE -> white * 0.72
            SynthNoiseColor.PINK -> {
                val w = white * 1.45
                b[0] = 0.99886 * b[0] + w * 0.0555179
                b[1] = 0.99332 * b[1] + w * 0.0750759
                b[2] = 0.96900 * b[2] + w * 0.1538520
                b[3] = 0.86650 * b[3] + w * 0.3104856
                b[4] = 0.55000 * b[4] + w * 0.5329522
                b[5] = -0.7616 * b[5] - w * 0.0168980
                val pink = (b[0] + b[1] + b[2] + b[3] + b[4] + b[5] + b[6] + w * 0.5362) * 0.13
                b[6] = w * 0.115926
                pink
            }
            SynthNoiseColor.BROWN -> {
                brownState = (brownState + 0.022 * white) / 1.022
                brownState * 3.8
            }
        }
    }

    companion object {
        /**
         * Analytical combined magnitude response (in dB) of the 2nd-order Butterworth
         * High-Pass + Low-Pass filter cascade for visualizing the sleep frequency curve.
         */
        fun combinedMagnitudeDb(freqHz: Double, hpfHz: Double, lpfHz: Double): Double {
            val hpRatio4 = (freqHz / hpfHz.coerceAtLeast(1.0)).pow(4.0)
            val hpMagSq = hpRatio4 / (1.0 + hpRatio4)

            val lpRatio4 = (freqHz / lpfHz.coerceAtLeast(1.0)).pow(4.0)
            val lpMagSq = 1.0 / (1.0 + lpRatio4)

            val totalSq = (hpMagSq * lpMagSq).coerceAtLeast(1e-6)
            return 10.0 * log10(totalSq)
        }
    }
}

/**
 * Real-time low-latency streaming AudioTrack DSP synthesizer.
 * Allows dragging High-Pass / Low-Pass frequency sliders and switching noise colors
 * seamlessly without audio glitches or file regeneration.
 */
class RealtimeNoiseSynthesizer {

    companion object {
        private const val SAMPLE_RATE = 44100
        private const val CHUNK_SAMPLES = 1024
    }

    @Volatile var noiseColor: SynthNoiseColor = SynthNoiseColor.PINK
    @Volatile var highPassHz: Float = 60f
    @Volatile var lowPassHz: Float = 2800f
    @Volatile var volume: Float = 0.75f
    @Volatile var masterFadeMultiplier: Float = 1.0f

    @Volatile private var running = false
    @Volatile private var activeTrack: AudioTrack? = null
    private var audioThread: Thread? = null
    private val lock = Any()

    fun isRunning(): Boolean = running

    fun start() {
        synchronized(lock) {
            if (running) return
            running = true
            audioThread = Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                runAudioLoop()
            }, "DriftSound-DSP-Synth").apply {
                start()
            }
        }
    }

    fun stop() {
        val threadToJoin: Thread?
        val trackToUnblock: AudioTrack?
        synchronized(lock) {
            if (!running && audioThread == null) return
            running = false
            threadToJoin = audioThread
            audioThread = null
            trackToUnblock = activeTrack
        }
        // Unblock any in-flight AudioTrack.write() immediately so the UI thread never stalls
        try {
            trackToUnblock?.pause()
            trackToUnblock?.flush()
        } catch (_: Exception) {
        }
        try {
            threadToJoin?.join(200)
        } catch (_: InterruptedException) {
        }
    }

    fun release() {
        stop()
    }

    private fun runAudioLoop() {
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(CHUNK_SAMPLES * 4)

        var track: AudioTrack? = null
        try {
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            if (track.state != AudioTrack.STATE_INITIALIZED) {
                running = false
                return
            }

            activeTrack = track
            track.play()

            val processor = DspNoiseProcessor(sampleRate = SAMPLE_RATE.toDouble())
            val floatBuf = FloatArray(CHUNK_SAMPLES)
            val shortBuf = ShortArray(CHUNK_SAMPLES)

            while (running) {
                val effectiveGain = (volume * masterFadeMultiplier).coerceIn(0f, 1f)
                processor.processBlock(
                    output = floatBuf,
                    color = noiseColor,
                    targetHpfHz = highPassHz,
                    targetLpfHz = lowPassHz,
                    targetGain = effectiveGain
                )
                for (i in 0 until CHUNK_SAMPLES) {
                    shortBuf[i] = (floatBuf[i] * 32767.0f).toInt().coerceIn(-32768, 32767).toShort()
                }
                val written = track.write(shortBuf, 0, CHUNK_SAMPLES)
                if (written < 0) {
                    break
                }
            }
        } catch (_: Exception) {
            // Ensure audio errors never crash the app
        } finally {
            running = false
            activeTrack = null
            try {
                track?.pause()
                track?.flush()
                track?.stop()
                track?.release()
            } catch (_: Exception) {
            }
        }
    }
}
