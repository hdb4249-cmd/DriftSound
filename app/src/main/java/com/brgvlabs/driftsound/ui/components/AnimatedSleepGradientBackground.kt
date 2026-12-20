package com.brgvlabs.driftsound.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.brgvlabs.driftsound.data.preferences.SleepGradientTheme
import com.brgvlabs.driftsound.ui.theme.OledPureBlack
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

private data class GradientPaletteColors(
    val orb1: Color,
    val orb2: Color,
    val orb3: Color
)

private fun SleepGradientTheme.paletteColors(): GradientPaletteColors {
    return when (this) {
        SleepGradientTheme.MIDNIGHT_AURORA -> GradientPaletteColors(
            orb1 = Color(0xFF3B1D7A),
            orb2 = Color(0xFF0E4D5C),
            orb3 = Color(0xFF281A4B)
        )
        SleepGradientTheme.DEEP_ABYSS -> GradientPaletteColors(
            orb1 = Color(0xFF0A3656),
            orb2 = Color(0xFF094F48),
            orb3 = Color(0xFF101935)
        )
        SleepGradientTheme.WARM_EMBER -> GradientPaletteColors(
            orb1 = Color(0xFF5C2412),
            orb2 = Color(0xFF3F162C),
            orb3 = Color(0xFF29140E)
        )
        SleepGradientTheme.LUNAR_INDIGO -> GradientPaletteColors(
            orb1 = Color(0xFF1E295E),
            orb2 = Color(0xFF392359),
            orb3 = Color(0xFF0E1636)
        )
    }
}

/**
 * Soothing slow-breathing animated gradient canvas layered over pure OLED black (#000000)
 * or midnight background so the majority of pixels remain glare-free at night.
 */
@Composable
fun AnimatedSleepGradientBackground(
    enabled: Boolean,
    oledPureBlack: Boolean,
    gradientTheme: SleepGradientTheme,
    isAudioActive: Boolean,
    intensityMultiplier: Float = 1.0f,
    drawBaseBackground: Boolean = true,
    modifier: Modifier = Modifier
) {
    val baseBg = if (oledPureBlack) OledPureBlack else MaterialTheme.colorScheme.background

    if (!enabled) {
        if (drawBaseBackground) {
            Box(modifier = modifier.background(baseBg))
        }
        return
    }

    var phaseSeconds by remember { mutableFloatStateOf(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(lifecycleOwner) {
        var accumulatedSeconds = 0f
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastNanos = -1L
            while (true) {
                withFrameNanos { nanos ->
                    if (lastNanos >= 0L) {
                        val deltaSec = ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.25f)
                        accumulatedSeconds += deltaSec
                        phaseSeconds = accumulatedSeconds
                    }
                    lastNanos = nanos
                }
                delay(40L)
            }
        }
    }

    val palette = remember(gradientTheme) { gradientTheme.paletteColors() }

    Canvas(
        modifier = if (drawBaseBackground) modifier.background(baseBg) else modifier
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Very slow breathing cycle (~24 seconds) for calm sleep induction
        val breathe = 0.85f + 0.15f * sin(phaseSeconds * 0.26f)
        val audioBoost = if (isAudioActive) 1.18f else 0.92f
        val alphaScale = (breathe * audioBoost * intensityMultiplier).coerceIn(0.15f, 1.0f)

        val orb1Center = Offset(
            x = w * (0.28f + 0.18f * sin(phaseSeconds * 0.14f)),
            y = h * (0.20f + 0.12f * cos(phaseSeconds * 0.11f))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    palette.orb1.copy(alpha = 0.36f * alphaScale),
                    palette.orb1.copy(alpha = 0.10f * alphaScale),
                    Color.Transparent
                ),
                center = orb1Center,
                radius = w * 0.85f
            ),
            radius = w * 0.85f,
            center = orb1Center
        )

        val orb2Center = Offset(
            x = w * (0.76f + 0.16f * cos(phaseSeconds * 0.12f)),
            y = h * (0.55f + 0.15f * sin(phaseSeconds * 0.09f))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    palette.orb2.copy(alpha = 0.30f * alphaScale),
                    palette.orb2.copy(alpha = 0.08f * alphaScale),
                    Color.Transparent
                ),
                center = orb2Center,
                radius = w * 0.78f
            ),
            radius = w * 0.78f,
            center = orb2Center
        )

        val orb3Center = Offset(
            x = w * (0.35f + 0.22f * cos(phaseSeconds * 0.08f)),
            y = h * (0.86f + 0.08f * sin(phaseSeconds * 0.15f))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    palette.orb3.copy(alpha = 0.32f * alphaScale),
                    Color.Transparent
                ),
                center = orb3Center,
                radius = w * 0.70f
            ),
            radius = w * 0.70f,
            center = orb3Center
        )
    }
}
