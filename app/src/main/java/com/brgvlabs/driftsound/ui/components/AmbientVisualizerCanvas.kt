package com.brgvlabs.driftsound.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.brgvlabs.driftsound.R
import com.brgvlabs.driftsound.playback.ActiveSoundState
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class VisualScene(@param:StringRes val labelResId: Int, val searchQuery: String) {
    AUTO(R.string.visual_scene_auto, "aurora night sky"),
    BREATHING(R.string.visual_scene_breathing, "lavender nebula stars"),
    SLEEPY_MOON(R.string.visual_scene_sleepy_moon, "crescent moon starry lake"),
    RAIN(R.string.visual_scene_rain, "misty rain dark lake"),
    OCEAN(R.string.visual_scene_ocean, "moonlit calm midnight ocean"),
    THUNDER(R.string.visual_scene_thunder, "midnight storm clouds"),
    CAMPFIRE(R.string.visual_scene_campfire, "woodland campfire embers"),
    FOREST(R.string.visual_scene_forest, "firefly misty pine woods"),
    AURORA(R.string.visual_scene_aurora, "aurora borealis mountain lake"),
    INSTRUMENTAL(R.string.visual_scene_instrumental, "candlelight piano stars"),
    TRAIN(R.string.visual_scene_train, "night train window lights"),
    CITY(R.string.visual_scene_city, "rainy midnight city lights"),
    FAN(R.string.visual_scene_fan, "calm night wind breeze")
}

data class CuratedVisualBackdrop(
    val id: String,
    val title: String,
    @param:DrawableRes val drawableResId: Int,
    val scene: VisualScene
)

object CuratedVisualBackdrops {
    val AURORA_LAKE = CuratedVisualBackdrop(
        id = "aurora_lake",
        title = "Aurora Lake Night",
        drawableResId = R.drawable.img_hero_banner_1784793495825,
        scene = VisualScene.AURORA
    )
    val STARRY_CRESCENT = CuratedVisualBackdrop(
        id = "starry_crescent",
        title = "Starry Crescent Lake",
        drawableResId = R.drawable.img_scene_starry_night_1797017492003,
        scene = VisualScene.SLEEPY_MOON
    )
    val FIREFLY_WOODS = CuratedVisualBackdrop(
        id = "firefly_woods",
        title = "Firefly Pine Woods",
        drawableResId = R.drawable.img_scene_firefly_woods_1797017490991,
        scene = VisualScene.FOREST
    )
    val WOODLAND_CAMPFIRE = CuratedVisualBackdrop(
        id = "woodland_campfire",
        title = "Woodland Campfire",
        drawableResId = R.drawable.img_scene_campfire_1797017492328,
        scene = VisualScene.CAMPFIRE
    )
    val MISTY_RAIN_LAKE = CuratedVisualBackdrop(
        id = "misty_rain_lake",
        title = "Misty Rainy Lake",
        drawableResId = R.drawable.img_scene_night_rain_1797017555146,
        scene = VisualScene.RAIN
    )
    val MOONLIT_OCEAN = CuratedVisualBackdrop(
        id = "moonlit_ocean",
        title = "Moonlit Midnight Ocean",
        drawableResId = R.drawable.img_scene_ocean_night_1797017492910,
        scene = VisualScene.OCEAN
    )
    val MIDNIGHT_STORM = CuratedVisualBackdrop(
        id = "midnight_storm",
        title = "Midnight Storm Peaks",
        drawableResId = R.drawable.img_scene_night_storm_1797017557010,
        scene = VisualScene.THUNDER
    )
    val LAVENDER_NEBULA = CuratedVisualBackdrop(
        id = "lavender_nebula",
        title = "Lavender Cosmos Nebula",
        drawableResId = R.drawable.img_scene_breathing_nebula_1797017564146,
        scene = VisualScene.BREATHING
    )

    // Auto Mix gallery: default Aurora Lake is always #1, followed by all 7 other curated night scenes
    val autoMixGallery: List<CuratedVisualBackdrop> = listOf(
        AURORA_LAKE,
        STARRY_CRESCENT,
        FIREFLY_WOODS,
        WOODLAND_CAMPFIRE,
        MISTY_RAIN_LAKE,
        MOONLIT_OCEAN,
        MIDNIGHT_STORM,
        LAVENDER_NEBULA
    )

    val INSTRUMENTAL_GLOW = CuratedVisualBackdrop(
        id = "instrumental_glow",
        title = "Candlelight Glow",
        drawableResId = R.drawable.img_scene_breathing_nebula_1797017564146,
        scene = VisualScene.INSTRUMENTAL
    )
    val NIGHT_TRAIN = CuratedVisualBackdrop(
        id = "night_train",
        title = "Night Train Horizon",
        drawableResId = R.drawable.img_scene_starry_night_1797017492003,
        scene = VisualScene.TRAIN
    )
    val CITY_BOKEH = CuratedVisualBackdrop(
        id = "city_bokeh",
        title = "Rainy City Bokeh",
        drawableResId = R.drawable.img_scene_night_rain_1797017555146,
        scene = VisualScene.CITY
    )
    val SOFT_BREEZE = CuratedVisualBackdrop(
        id = "soft_breeze",
        title = "Soft Night Breeze",
        drawableResId = R.drawable.img_hero_banner_1784793495825,
        scene = VisualScene.FAN
    )

    fun backdropsForScene(scene: VisualScene): List<CuratedVisualBackdrop> = when (scene) {
        VisualScene.AUTO -> autoMixGallery
        VisualScene.AURORA -> listOf(AURORA_LAKE)
        VisualScene.SLEEPY_MOON -> listOf(STARRY_CRESCENT)
        VisualScene.FOREST -> listOf(FIREFLY_WOODS)
        VisualScene.CAMPFIRE -> listOf(WOODLAND_CAMPFIRE)
        VisualScene.RAIN -> listOf(MISTY_RAIN_LAKE)
        VisualScene.OCEAN -> listOf(MOONLIT_OCEAN)
        VisualScene.THUNDER -> listOf(MIDNIGHT_STORM)
        VisualScene.BREATHING -> listOf(LAVENDER_NEBULA)
        VisualScene.INSTRUMENTAL -> listOf(INSTRUMENTAL_GLOW)
        VisualScene.TRAIN -> listOf(NIGHT_TRAIN)
        VisualScene.CITY -> listOf(CITY_BOKEH)
        VisualScene.FAN -> listOf(SOFT_BREEZE)
    }
}

enum class BreathingPhase(@param:StringRes val labelResId: Int, @param:StringRes val cueResId: Int) {
    INHALE(R.string.breathing_phase_inhale, R.string.breathing_cue_inhale),
    HOLD(R.string.breathing_phase_hold, R.string.breathing_cue_hold),
    EXHALE(R.string.breathing_phase_exhale, R.string.breathing_cue_exhale)
}

data class BreathingCycleState(
    val phase: BreathingPhase,
    val secondsRemaining: Int,
    val expansion: Float,
    val phaseProgress: Float
)

const val BREATH_INHALE_SEC = 4f
const val BREATH_HOLD_SEC = 7f
const val BREATH_EXHALE_SEC = 8f
const val BREATH_CYCLE_SEC = BREATH_INHALE_SEC + BREATH_HOLD_SEC + BREATH_EXHALE_SEC

/**
 * Pure 4-7-8 sleep breathing state function.
 * 4s eased inhale (0 -> 1), 7s serene hold (1), 8s eased exhale (1 -> 0).
 */
fun computeSleepBreathingState(timeSeconds: Float): BreathingCycleState {
    val cyclePos = ((timeSeconds % BREATH_CYCLE_SEC) + BREATH_CYCLE_SEC) % BREATH_CYCLE_SEC
    return when {
        cyclePos < BREATH_INHALE_SEC -> {
            val progress = (cyclePos / BREATH_INHALE_SEC).coerceIn(0f, 1f)
            val eased = (0.5f - 0.5f * cos(progress * PI.toFloat())).coerceIn(0f, 1f)
            val remaining = ceil((BREATH_INHALE_SEC - cyclePos).toDouble()).toInt().coerceIn(1, 4)
            BreathingCycleState(
                phase = BreathingPhase.INHALE,
                secondsRemaining = remaining,
                expansion = eased,
                phaseProgress = progress
            )
        }
        cyclePos < BREATH_INHALE_SEC + BREATH_HOLD_SEC -> {
            val holdElapsed = cyclePos - BREATH_INHALE_SEC
            val progress = (holdElapsed / BREATH_HOLD_SEC).coerceIn(0f, 1f)
            val remaining = ceil((BREATH_HOLD_SEC - holdElapsed).toDouble()).toInt().coerceIn(1, 7)
            BreathingCycleState(
                phase = BreathingPhase.HOLD,
                secondsRemaining = remaining,
                expansion = 1f,
                phaseProgress = progress
            )
        }
        else -> {
            val exhaleElapsed = cyclePos - (BREATH_INHALE_SEC + BREATH_HOLD_SEC)
            val progress = (exhaleElapsed / BREATH_EXHALE_SEC).coerceIn(0f, 1f)
            val eased = (0.5f + 0.5f * cos(progress * PI.toFloat())).coerceIn(0f, 1f)
            val remaining = ceil((BREATH_EXHALE_SEC - exhaleElapsed).toDouble()).toInt().coerceIn(1, 8)
            BreathingCycleState(
                phase = BreathingPhase.EXHALE,
                secondsRemaining = remaining,
                expansion = eased,
                phaseProgress = progress
            )
        }
    }
}

private fun breathingAccentColor(phase: BreathingPhase): Color = when (phase) {
    BreathingPhase.INHALE -> Color(0xFFB8A6F5)
    BreathingPhase.HOLD -> Color(0xFF74C7C0)
    BreathingPhase.EXHALE -> Color(0xFFE8B99B)
}

/**
 * Compact, eye-safe live 4-7-8 breathing cue badge synchronized with [AmbientVisualizerCanvas].
 */
@Composable
fun BreathingCuePill(
    isPaused: Boolean = false,
    modifier: Modifier = Modifier
) {
    var syncedCycleSec by remember { mutableFloatStateOf(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(lifecycleOwner, isPaused) {
        if (isPaused) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                withFrameNanos { frameNanos ->
                    syncedCycleSec = ((frameNanos / 1_000_000_000.0) % BREATH_CYCLE_SEC).toFloat()
                }
                delay(120L)
            }
        }
    }

    val state = computeSleepBreathingState(syncedCycleSec)
    val accent = breathingAccentColor(state.phase)

    Surface(
        shape = CircleShape,
        color = Color(0xFF0A0A14).copy(alpha = 0.72f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.42f)),
        modifier = modifier.testTag("breathing_cue_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Canvas(modifier = Modifier.size(10.dp)) {
                val r = size.minDimension * (0.30f + 0.20f * state.expansion)
                drawCircle(color = accent.copy(alpha = 0.35f), radius = size.minDimension * 0.5f)
                drawCircle(color = accent, radius = r)
            }
            Spacer(modifier = Modifier.width(8.dp))
            val phaseLabel = stringResource(state.phase.labelResId)
            Text(
                text = stringResource(R.string.breathing_phase_seconds, phaseLabel, state.secondsRemaining),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum"
                ),
                color = accent
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(state.phase.cueResId),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
            )
        }
    }
}

/**
 * Centered in-halo 4-7-8 breathing readout so users immediately see the breathing phase
 * ("Inhale", "Hold", "Exhale") and countdown inside the pulsing orb.
 */
@Composable
fun CenteredBreathingGuideOverlay(
    isPaused: Boolean = false,
    modifier: Modifier = Modifier
) {
    var syncedCycleSec by remember { mutableFloatStateOf(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(lifecycleOwner, isPaused) {
        if (isPaused) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                withFrameNanos { frameNanos ->
                    syncedCycleSec = ((frameNanos / 1_000_000_000.0) % BREATH_CYCLE_SEC).toFloat()
                }
                delay(120L)
            }
        }
    }

    val state = computeSleepBreathingState(syncedCycleSec)
    val accent = breathingAccentColor(state.phase)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.testTag("centered_breathing_guide")
    ) {
        Text(
            text = stringResource(R.string.breathing_guide_header),
            style = MaterialTheme.typography.labelSmall.copy(
                letterSpacing = 1.6.sp,
                fontWeight = FontWeight.Medium
            ),
            color = accent.copy(alpha = 0.85f),
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(state.phase.labelResId),
            style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.SemiBold
            ),
            color = Color(0xFFF6F2EC),
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(R.string.breathing_seconds, state.secondsRemaining),
            style = MaterialTheme.typography.displaySmall.copy(
                fontWeight = FontWeight.Light,
                fontFeatureSettings = "tnum"
            ),
            color = accent,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(state.phase.cueResId),
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFFE6E0D8).copy(alpha = 0.80f),
            textAlign = TextAlign.Center
        )
    }
}

private data class ParticleSeed(
    val xFrac: Float,
    val yOffset: Float,
    val speed: Float,
    val size: Float,
    val phase: Float
)

/**
 * Draws a soft radial falloff using stacked translucent circles to avoid per-frame Shader allocations.
 */
private fun DrawScope.drawLayeredGlow(
    center: Offset,
    radius: Float,
    color: Color,
    peakAlpha: Float,
    layers: Int = 4
) {
    if (peakAlpha <= 0.004f || radius <= 0.5f) return
    val stepAlpha = peakAlpha / layers.toFloat()
    for (i in layers downTo 1) {
        val frac = i.toFloat() / layers.toFloat()
        val weight = 1.35f - frac * 0.55f
        drawCircle(
            color = color.copy(alpha = (stepAlpha * weight).coerceIn(0f, 0.9f)),
            radius = radius * frac,
            center = center
        )
    }
}

@Composable
fun AmbientVisualizerCanvas(
    activeMix: Map<String, ActiveSoundState>,
    scene: VisualScene = VisualScene.AUTO,
    intensity: Float = 0.85f,
    isSynthPlaying: Boolean = false,
    isPaused: Boolean = false,
    showBreathingGuide: Boolean = false,
    modifier: Modifier = Modifier
) {
    var timeSeconds by remember { mutableFloatStateOf(0f) }
    var syncedBreathSeconds by remember { mutableFloatStateOf(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val reusableAuroraPath = remember { Path() }

    LaunchedEffect(lifecycleOwner, isPaused) {
        if (isPaused) return@LaunchedEffect
        var accumulatedSec = timeSeconds
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastNanos = -1L
            while (true) {
                withFrameNanos { frameNanos ->
                    if (lastNanos >= 0L) {
                        accumulatedSec += ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.25f)
                        timeSeconds = accumulatedSec
                    }
                    lastNanos = frameNanos
                    syncedBreathSeconds = ((frameNanos / 1_000_000_000.0) % BREATH_CYCLE_SEC).toFloat()
                }
                delay(33L)
            }
        }
    }

    val particles = remember {
        val rng = Random(42)
        List(72) {
            ParticleSeed(
                xFrac = rng.nextFloat(),
                yOffset = rng.nextFloat(),
                speed = 0.30f + rng.nextFloat() * 0.75f,
                size = 0.65f + rng.nextFloat() * 1.25f,
                phase = rng.nextFloat() * 6.28f
            )
        }
    }

    val resolvedLayers = remember(activeMix, scene, isSynthPlaying) {
        if (scene != VisualScene.AUTO) {
            listOf(scene to 1.0f)
        } else if (activeMix.isEmpty()) {
            val baseScene = if (isSynthPlaying) VisualScene.AURORA else VisualScene.SLEEPY_MOON
            listOf(baseScene to 0.90f)
        } else {
            val grouped = activeMix.values.map { state ->
                val cat = state.sound.category
                val mapped = when {
                    cat.equals("Rain", true) -> VisualScene.RAIN
                    cat.equals("Ocean", true) || cat.equals("Water", true) -> VisualScene.OCEAN
                    cat.equals("Thunder", true) -> VisualScene.THUNDER
                    cat.equals("Campfire", true) -> VisualScene.CAMPFIRE
                    cat.equals("Forest", true) || cat.equals("Night Crickets", true) -> VisualScene.FOREST
                    cat.equals("Instrumental", true) -> VisualScene.INSTRUMENTAL
                    cat.equals("Train", true) -> VisualScene.TRAIN
                    cat.equals("City Ambience", true) -> VisualScene.CITY
                    cat.equals("Fan", true) -> VisualScene.FAN
                    cat.contains("Noise", true) || cat.equals("Ambient", true) || cat.equals("Binaural", true) -> VisualScene.AURORA
                    else -> VisualScene.SLEEPY_MOON
                }
                mapped to state.volume.coerceIn(0.35f, 1.0f)
            }.groupBy { it.first }
                .map { (k, v) -> k to v.maxOf { it.second } }

            // Avoid drawing double rain streaks when Thunder already renders storm rainfall
            val hasThunder = grouped.any { it.first == VisualScene.THUNDER }
            if (hasThunder) grouped.filterNot { it.first == VisualScene.RAIN } else grouped
        }
    }

    val audioMotionBoost = if ((activeMix.isNotEmpty() || isSynthPlaying) && !isPaused) 1.12f else 0.92f
    val multiLayerNorm = if (resolvedLayers.size > 1) {
        1f / sqrt(resolvedLayers.size.toFloat())
    } else {
        1f
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val clampedIntensity = intensity.coerceIn(0.15f, 1.0f)
        val t = timeSeconds * audioMotionBoost
        val breathingState = computeSleepBreathingState(syncedBreathSeconds)
        var drewBreathingScene = false

        resolvedLayers.forEach { (layerScene, weight) ->
            val alphaScale = (weight * clampedIntensity * multiLayerNorm).coerceIn(0.18f, 1.0f)
            when (layerScene) {
                VisualScene.BREATHING -> {
                    drewBreathingScene = true
                    drawBreathingHaloScene(
                        w = w,
                        h = h,
                        t = t,
                        particles = particles,
                        breathing = breathingState,
                        alphaScale = alphaScale,
                        isOverlayMode = false
                    )
                }
                VisualScene.SLEEPY_MOON -> drawStarryCometsScene(w, h, t, particles, alphaScale)
                VisualScene.RAIN -> drawAtmosphericRainScene(w, h, t, particles, alphaScale)
                VisualScene.OCEAN -> drawMoonlitOceanScene(w, h, t, particles, alphaScale)
                VisualScene.THUNDER -> drawAtmosphericStormScene(w, h, t, particles, alphaScale)
                VisualScene.CAMPFIRE -> drawCampfireEmbersScene(w, h, t, particles, alphaScale)
                VisualScene.FOREST -> drawFireflyWoodsScene(w, h, t, particles, alphaScale)
                VisualScene.INSTRUMENTAL -> drawInstrumentalBokehScene(w, h, t, particles, alphaScale)
                VisualScene.TRAIN -> drawNightTrainScene(w, h, t, particles, alphaScale)
                VisualScene.CITY -> drawCityRainBokehScene(w, h, t, particles, alphaScale)
                VisualScene.FAN -> drawFanWindRibbonsScene(w, h, t, alphaScale, reusableAuroraPath)
                VisualScene.AURORA, VisualScene.AUTO -> drawNorthernLightsScene(w, h, t, particles, alphaScale, reusableAuroraPath)
            }
        }

        // Optional 4-7-8 breathing halo layered gently on top of any other visual scene
        if (showBreathingGuide && !drewBreathingScene) {
            drawBreathingHaloScene(
                w = w,
                h = h,
                t = t,
                particles = particles,
                breathing = breathingState,
                alphaScale = (clampedIntensity * 0.85f).coerceIn(0.25f, 0.90f),
                isOverlayMode = true
            )
        }
    }
}

private fun DrawScope.drawBreathingHaloScene(
    w: Float,
    h: Float,
    t: Float,
    particles: List<ParticleSeed>,
    breathing: BreathingCycleState,
    alphaScale: Float,
    isOverlayMode: Boolean
) {
    val center = Offset(w * 0.50f, h * 0.43f)
    val baseRadius = minOf(w, h) * (if (isOverlayMode) 0.165f else 0.175f)
    val expandRadius = minOf(w, h) * (if (isOverlayMode) 0.125f else 0.155f)
    val currentR = baseRadius + expandRadius * breathing.expansion

    val accent = breathingAccentColor(breathing.phase)
    val secondary = lerp(accent, Color(0xFF74B9B3), 0.38f)
    val overlayMult = if (isOverlayMode) 0.78f else 1.0f

    if (!isOverlayMode) {
        drawPinprickStarfield(
            w = w,
            h = h,
            t = t,
            particles = particles.take(36),
            yMinFrac = 0.05f,
            yMaxFrac = 0.78f,
            alphaScale = alphaScale * 0.75f
        )
    }

    // Lush soft outer nebula bloom that visibly expands on Inhale and contracts on Exhale
    drawLayeredGlow(
        center = center,
        radius = currentR * 1.95f,
        color = lerp(secondary, accent, 0.55f),
        peakAlpha = (0.34f + 0.18f * breathing.expansion) * alphaScale * overlayMult,
        layers = 5
    )

    // Soft glowing breathing lotus petals
    val petalCount = 6
    val petalOrbit = currentR * 0.24f * breathing.expansion
    val petalRadius = currentR * 0.56f
    val rotationAngle = t * 0.14f
    for (i in 0 until petalCount) {
        val angle = rotationAngle + (i * 2f * PI.toFloat() / petalCount)
        val px = center.x + cos(angle) * petalOrbit
        val py = center.y + sin(angle) * petalOrbit
        drawLayeredGlow(
            center = Offset(px, py),
            radius = petalRadius,
            color = secondary,
            peakAlpha = 0.18f * alphaScale * overlayMult,
            layers = 3
        )
    }

    // Calm dark translucent inner sanctuary disc so centered breathing text stays effortlessly legible
    drawCircle(
        color = Color(0xFF0A0A14).copy(alpha = 0.60f * overlayMult),
        radius = currentR * 0.88f,
        center = center
    )
    drawCircle(
        color = accent.copy(alpha = 0.14f * alphaScale * overlayMult),
        radius = currentR * 0.88f,
        center = center
    )

    // Smooth luminous primary breathing ring + soft outer breath echo
    drawCircle(
        color = accent.copy(alpha = (0.58f + 0.24f * breathing.expansion) * alphaScale * overlayMult),
        radius = currentR * 0.92f,
        center = center,
        style = Stroke(width = 3.8f)
    )
    drawCircle(
        color = secondary.copy(alpha = 0.28f * alphaScale * overlayMult),
        radius = currentR * 1.14f,
        center = center,
        style = Stroke(width = 1.8f)
    )

    // Gentle luminous pearls orbiting the outer breath ring
    val orbCount = 6
    val outerR = currentR * 1.14f
    for (i in 0 until orbCount) {
        val angle = -t * 0.20f + (i * 2f * PI.toFloat() / orbCount)
        val ox = center.x + cos(angle) * outerR
        val oy = center.y + sin(angle) * outerR
        val orbGlow = 0.55f + 0.45f * sin(t * 1.6f + i)
        drawCircle(
            color = accent.copy(alpha = 0.26f * orbGlow * alphaScale * overlayMult),
            radius = 8.5f,
            center = Offset(ox, oy)
        )
        drawCircle(
            color = Color(0xFFF6F2EC).copy(alpha = 0.80f * orbGlow * alphaScale * overlayMult),
            radius = 2.6f,
            center = Offset(ox, oy)
        )
    }
}

/**
 * Refined Starry Sky / Galaxy particle effect: crisp twinkling stars, faint cosmic dust,
 * and graceful falling comets streaking softly across the night sky.
 */
private fun DrawScope.drawStarryCometsScene(
    w: Float,
    h: Float,
    t: Float,
    particles: List<ParticleSeed>,
    alphaScale: Float
) {
    // Subtle deep-sky twinkling starfield
    drawPinprickStarfield(
        w = w,
        h = h,
        t = t,
        particles = particles.take(48),
        yMinFrac = 0.04f,
        yMaxFrac = 0.66f,
        alphaScale = alphaScale
    )

    // Faint drifting stardust motes for quiet depth (layered solid circles avoid per-particle Shader allocation)
    particles.drop(48).take(16).forEachIndexed { idx, p ->
        val mx = ((p.xFrac + t * 0.005f * p.speed) % 1.0f) * w
        val my = h * 0.10f + p.yOffset * h * 0.56f
        val pulse = 0.35f + 0.65f * (0.5f + 0.5f * sin(t * 0.9f + p.phase))
        val tint = if (idx % 2 == 0) Color(0xFFB8A6F5) else Color(0xFF8BE2DC)
        val center = Offset(mx, my)
        val r = 12f * p.size
        drawCircle(
            color = tint.copy(alpha = 0.05f * pulse * alphaScale),
            radius = r,
            center = center
        )
        drawCircle(
            color = tint.copy(alpha = 0.13f * pulse * alphaScale),
            radius = r * 0.45f,
            center = center
        )
    }

    // 3 staggered graceful falling comets with luminous tails & trailing stardust
    drawFallingComet(
        w = w, h = h, t = t,
        offsetSec = 0.4f, periodSec = 5.6f, durationSec = 1.35f,
        startXFrac = 0.14f, startYFrac = 0.10f,
        travelXFrac = 0.66f, travelYFrac = 0.24f,
        tailLength = 125f, tint = Color(0xFFE0ECFF), alphaScale = alphaScale
    )
    drawFallingComet(
        w = w, h = h, t = t,
        offsetSec = 3.1f, periodSec = 7.8f, durationSec = 1.45f,
        startXFrac = 0.86f, startYFrac = 0.18f,
        travelXFrac = -0.58f, travelYFrac = 0.22f,
        tailLength = 110f, tint = Color(0xFFE6D8FF), alphaScale = alphaScale * 0.92f
    )
    drawFallingComet(
        w = w, h = h, t = t,
        offsetSec = 5.5f, periodSec = 9.4f, durationSec = 1.25f,
        startXFrac = 0.32f, startYFrac = 0.07f,
        travelXFrac = 0.54f, travelYFrac = 0.19f,
        tailLength = 95f, tint = Color(0xFFFFF1D6), alphaScale = alphaScale * 0.85f
    )
}

/**
 * Refined Night Rain particle effect: two parallax depth layers of fine wind-slanted rain streaks
 * and soft expanding water ripples across the dark lake reflection zone.
 */
private fun DrawScope.drawAtmosphericRainScene(
    w: Float,
    h: Float,
    t: Float,
    particles: List<ParticleSeed>,
    alphaScale: Float
) {
    // Far layer: ultra-fine soft misty rain streaks
    val farRainColor = Color(0xFF93C5FD).copy(alpha = 0.20f * alphaScale)
    particles.drop(34).take(36).forEach { p ->
        val progress = (p.yOffset + t * (0.48f + p.speed * 0.42f)) % 1.0f
        val x = ((p.xFrac * 1.15f - progress * 0.12f) % 1.0f + 1.0f) % 1.0f * w
        val y = progress * h * 0.86f
        val len = 14f + p.size * 12f
        drawLine(
            color = farRainColor,
            start = Offset(x + len * 0.16f, y - len),
            end = Offset(x, y),
            strokeWidth = 1.1f,
            cap = StrokeCap.Round
        )
    }

    // Near layer: crisp delicate silver-blue rain streaks + subtle lake ripples
    val nearRainTailColor = Color(0xFFBAE6FD).copy(alpha = 0.16f * alphaScale)
    val nearRainHeadColor = Color(0xFFBAE6FD).copy(alpha = 0.40f * alphaScale)
    particles.take(30).forEach { p ->
        val progress = (p.yOffset + t * (0.62f + p.speed * 0.48f)) % 1.0f
        val landY = h * (0.56f + (p.phase / 6.28f) * 0.28f)
        val x = w * 0.04f + p.xFrac * w * 0.92f - progress * 24f
        val y = progress * landY
        val len = 20f + p.size * 16f

        if (progress < 0.88f) {
            val midX = x + len * 0.08f
            val midY = y - len * 0.5f
            drawLine(
                color = nearRainTailColor,
                start = Offset(x + len * 0.16f, y - len),
                end = Offset(midX, midY),
                strokeWidth = 1.25f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = nearRainHeadColor,
                start = Offset(midX, midY),
                end = Offset(x, y),
                strokeWidth = 1.55f,
                cap = StrokeCap.Round
            )
        } else {
            val splash = (progress - 0.88f) / 0.12f
            val rAlpha = (1f - splash) * 0.42f * alphaScale
            val rx = 6f + splash * 22f
            val ry = 1.8f + splash * 4.8f
            drawOval(
                color = Color(0xFFBAE6FD).copy(alpha = rAlpha),
                topLeft = Offset(x - rx, landY - ry),
                size = Size(rx * 2f, ry * 2f),
                style = Stroke(width = 1.3f)
            )
        }
    }
}

/**
 * Refined Moonlit Ocean particle effect: quiet pinprick stars above, gentle horizontal
 * silver moonlight water shimmer bands, and faint bioluminescent sea sparkles.
 */
private fun DrawScope.drawMoonlitOceanScene(
    w: Float,
    h: Float,
    t: Float,
    particles: List<ParticleSeed>,
    alphaScale: Float
) {
    // Distant tranquil sky stars
    drawPinprickStarfield(
        w = w,
        h = h,
        t = t,
        particles = particles.take(28),
        yMinFrac = 0.05f,
        yMaxFrac = 0.44f,
        alphaScale = alphaScale * 0.78f
    )

    // Soft shimmering horizontal moonlight reflection glints dancing on dark water
    particles.drop(28).take(26).forEachIndexed { idx, p ->
        val depth = p.yOffset // 0 near horizon, 1 closer to foreground
        val y = h * (0.52f + depth * 0.34f) + sin(t * 1.1f + p.phase) * (2.5f + depth * 3.5f)
        val xCenter = w * (0.08f + p.xFrac * 0.84f) + sin(t * 0.55f + p.phase) * 14f
        val shimmer = (0.5f + 0.5f * sin(t * (1.5f + p.speed) + p.phase)).pow(2)
        val halfLen = (10f + depth * 28f) * (0.65f + 0.45f * shimmer)
        val glintColor = if (idx % 3 == 0) Color(0xFFCCFBF1) else Color(0xFFE2E8F0)
        val alpha = (0.16f + 0.26f * shimmer) * alphaScale
        val stroke = 1.6f + depth * 1.4f
        drawLine(
            color = glintColor.copy(alpha = alpha * 0.42f),
            start = Offset(xCenter - halfLen, y),
            end = Offset(xCenter + halfLen, y),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = glintColor.copy(alpha = alpha),
            start = Offset(xCenter - halfLen * 0.48f, y),
            end = Offset(xCenter + halfLen * 0.48f, y),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }

    // Tiny bioluminescent plankton sparks drifting gently along lower swells
    particles.drop(54).take(16).forEach { p ->
        val sx = ((p.xFrac + t * 0.010f) % 1.0f) * w
        val sy = h * 0.62f + p.yOffset * h * 0.22f + sin(t * 1.3f + p.phase) * 4f
        val glow = (0.5f + 0.5f * sin(t * 2.0f + p.phase)).pow(2)
        drawCircle(
            color = Color(0xFF5EEAD4).copy(alpha = 0.20f * glow * alphaScale),
            radius = 5.5f * p.size,
            center = Offset(sx, sy)
        )
        drawCircle(
            color = Color(0xFFE0F2FE).copy(alpha = 0.65f * glow * alphaScale),
            radius = 1.5f * p.size,
            center = Offset(sx, sy)
        )
    }
}

/**
 * Refined Night Storm particle effect: soft atmospheric sheet-lightning illumination pulsing
 * gently inside distant clouds (eye-safe, no harsh flash or cartoon bolt) + fine wind-driven rain.
 */
private fun DrawScope.drawAtmosphericStormScene(
    w: Float,
    h: Float,
    t: Float,
    particles: List<ParticleSeed>,
    alphaScale: Float
) {
    // Organic double-pulse distant sheet-lightning cloud illumination
    val cycle = t % 6.2f
    val pulseA = if (cycle in 0.2f..0.85f) {
        sin(((cycle - 0.2f) / 0.65f) * PI).toFloat().pow(2)
    } else 0f
    val pulseB = if (cycle in 0.95f..1.45f) {
        sin(((cycle - 0.95f) / 0.50f) * PI).toFloat().pow(2) * 0.72f
    } else 0f
    val sheetGlow = maxOf(pulseA, pulseB)

    if (sheetGlow > 0.02f) {
        drawLayeredGlow(
            center = Offset(w * 0.52f, h * 0.34f),
            radius = minOf(w, h) * 0.62f,
            color = Color(0xFFC4B5FD),
            peakAlpha = sheetGlow * 0.24f * alphaScale,
            layers = 5
        )
        drawLayeredGlow(
            center = Offset(w * 0.70f, h * 0.44f),
            radius = minOf(w, h) * 0.34f,
            color = Color(0xFFA78BFA),
            peakAlpha = sheetGlow * 0.14f * alphaScale,
            layers = 3
        )
    }

    // Wind-slanted nocturnal storm rain streaks
    drawAtmosphericRainScene(w, h, t * 1.24f, particles, alphaScale * 0.84f)
}

/**
 * Refined Cozy Fire particle effect: warm breathing hearth glow, delicate floating embers
 * & glowing sparks drifting upward on natural thermal currents, and whisper-thin smoke wisps.
 */
private fun DrawScope.drawCampfireEmbersScene(
    w: Float,
    h: Float,
    t: Float,
    particles: List<ParticleSeed>,
    alphaScale: Float
) {
    val fireX = w * 0.50f
    val fireBaseY = h * 0.74f

    // Faint quiet stars twinkling high above the trees
    drawPinprickStarfield(
        w = w,
        h = h,
        t = t,
        particles = particles.take(18),
        yMinFrac = 0.05f,
        yMaxFrac = 0.34f,
        alphaScale = alphaScale * 0.55f
    )

    // Warm organically flickering ambient hearth glow rising from fire center
    val flicker = 0.84f + 0.10f * sin(t * 2.9f) + 0.06f * sin(t * 5.3f + 1.1f)
    drawLayeredGlow(
        center = Offset(fireX, fireBaseY),
        radius = minOf(w, h) * 0.48f,
        color = Color(0xFFF59E0B),
        peakAlpha = 0.20f * flicker * alphaScale,
        layers = 5
    )

    // Whisper-thin translucent smoke curls rising gently above the flames
    for (i in 0..4) {
        val life = ((t * 0.16f) + i * 0.20f) % 1.0f
        val sx = fireX + sin(t * 0.9f + i * 1.7f) * (16f + life * 26f)
        val sy = fireBaseY - 40f - life * h * 0.34f
        val sr = 24f + life * 48f
        val sAlpha = sin(life * PI).toFloat() * 0.09f * alphaScale
        drawLayeredGlow(
            center = Offset(sx, sy),
            radius = sr,
            color = Color(0xFFD6CEC4),
            peakAlpha = sAlpha,
            layers = 3
        )
    }

    // 44 fine floating embers & sparks drifting up on warm meandering air currents
    particles.take(44).forEachIndexed { idx, p ->
        val life = (p.yOffset + t * (0.11f + p.speed * 0.16f)) % 1.0f
        val spread = 32f + life * w * 0.34f
        val driftX = (p.xFrac - 0.5f) * spread + sin(t * (1.4f + p.speed) + p.phase) * (12f + life * 16f)
        val ex = fireX + driftX
        val ey = fireBaseY - life * h * 0.62f
        val fade = (sin(life * PI).toFloat() * (1.0f - life * 0.35f)).coerceIn(0f, 1f)
        val sparkle = 0.65f + 0.35f * sin(t * 5.2f + p.phase)
        val coreR = (1.1f + p.size * 1.45f) * (1.05f - life * 0.45f)
        val emberCenter = Offset(ex, ey)

        drawCircle(
            color = Color(0xFFF97316).copy(alpha = 0.11f * fade * sparkle * alphaScale),
            radius = coreR * 4.2f,
            center = emberCenter
        )
        drawCircle(
            color = Color(0xFFF97316).copy(alpha = 0.28f * fade * sparkle * alphaScale),
            radius = coreR * 2.1f,
            center = emberCenter
        )
        val emberCore = if (idx % 3 == 0) Color(0xFFFEF3C7) else Color(0xFFFBBF24)
        drawCircle(
            color = emberCore.copy(alpha = 0.92f * fade * sparkle * alphaScale),
            radius = coreR,
            center = emberCenter
        )
    }
}

/**
 * Refined Firefly Woods particle effect: soft golden-green fireflies drifting organically
 * through the trees and pulsing gently in and out, paired with whisper-soft forest mist.
 */
private fun DrawScope.drawFireflyWoodsScene(
    w: Float,
    h: Float,
    t: Float,
    particles: List<ParticleSeed>,
    alphaScale: Float
) {
    // Whisper-soft cool silver-teal mist slowly drifting across mid-woods
    val mistShift = sin(t * 0.22f) * 28f
    drawRect(
        color = Color(0xFF74B9B3).copy(alpha = 0.055f * alphaScale),
        topLeft = Offset(mistShift * 0.25f, h * 0.48f),
        size = Size(w, h * 0.22f)
    )
    drawRect(
        color = Color(0xFF74B9B3).copy(alpha = 0.035f * alphaScale),
        topLeft = Offset(mistShift * 0.25f, h * 0.54f),
        size = Size(w, h * 0.10f)
    )

    // 36 organic wandering fireflies pulsing asynchronously
    particles.take(36).forEachIndexed { idx, p ->
        val fx = ((p.xFrac + sin(t * (0.28f + p.speed * 0.18f) + p.phase) * 0.06f) * w).coerceIn(0f, w)
        val fy = ((0.22f + p.yOffset * 0.60f + cos(t * (0.24f + p.speed * 0.16f) + p.phase * 1.3f) * 0.05f) * h).coerceIn(0f, h)
        val rawWave = 0.5f + 0.5f * sin(t * (1.25f + p.speed * 0.9f) + p.phase)
        val pulse = rawWave.pow(2.4f)
        if (pulse > 0.04f) {
            val haloR = (10f + p.size * 8.5f) * (0.75f + 0.35f * pulse)
            val haloTint = if (idx % 3 == 0) Color(0xFFBEF264) else Color(0xFF86EFAC)
            val ffCenter = Offset(fx, fy)
            drawCircle(
                color = Color(0xFF4ADE80).copy(alpha = 0.10f * pulse * alphaScale),
                radius = haloR,
                center = ffCenter
            )
            drawCircle(
                color = haloTint.copy(alpha = 0.28f * pulse * alphaScale),
                radius = haloR * 0.48f,
                center = ffCenter
            )
            drawCircle(
                color = Color(0xFFFEF9C3).copy(alpha = 0.92f * pulse * alphaScale),
                radius = 1.6f + p.size * 1.25f,
                center = ffCenter
            )
        }
    }
}

/**
 * Instrumental / Singing Bowls scene: warm candlelit & harmonic bokeh orbs drifting peacefully.
 */
private fun DrawScope.drawInstrumentalBokehScene(
    w: Float,
    h: Float,
    t: Float,
    particles: List<ParticleSeed>,
    alphaScale: Float
) {
    drawPinprickStarfield(
        w = w,
        h = h,
        t = t,
        particles = particles.take(22),
        yMinFrac = 0.06f,
        yMaxFrac = 0.52f,
        alphaScale = alphaScale * 0.55f
    )

    val tones = arrayOf(Color(0xFFE5B59B), Color(0xFFF3D5A5), Color(0xFFB8A6E8))
    particles.take(16).forEachIndexed { idx, p ->
        val life = (p.yOffset + t * (0.032f + p.speed * 0.025f)) % 1.0f
        val bx = w * (0.10f + p.xFrac * 0.80f) + sin(t * 0.35f + p.phase) * 22f
        val by = h * (0.88f - life * 0.72f)
        val fade = sin(life * PI).toFloat()
        val pulse = 0.72f + 0.28f * sin(t * 0.85f + p.phase)
        val radius = (18f + p.size * 26f) * (0.88f + 0.12f * pulse)
        val tint = tones[idx % tones.size]
        drawLayeredGlow(
            center = Offset(bx, by),
            radius = radius,
            color = tint,
            peakAlpha = 0.18f * fade * pulse * alphaScale,
            layers = 3
        )
        if (idx % 4 == 0) {
            drawCircle(
                color = tint.copy(alpha = 0.12f * fade * alphaScale),
                radius = radius * 1.15f,
                center = Offset(bx, by),
                style = Stroke(width = 1.2f)
            )
        }
    }
}

/**
 * Night Train scene: peaceful dark countryside horizon with warm passing window lights.
 */
private fun DrawScope.drawNightTrainScene(
    w: Float,
    h: Float,
    t: Float,
    particles: List<ParticleSeed>,
    alphaScale: Float
) {
    drawPinprickStarfield(
        w = w,
        h = h,
        t = t * 0.5f,
        particles = particles.take(28),
        yMinFrac = 0.06f,
        yMaxFrac = 0.52f,
        alphaScale = alphaScale * 0.72f
    )

    val horizonY = h * 0.62f
    // Subtle dark distant rail horizon band
    drawLine(
        color = Color(0xFF475569).copy(alpha = 0.20f * alphaScale),
        start = Offset(0f, horizonY),
        end = Offset(w, horizonY),
        strokeWidth = 1.5f
    )

    // Drifting warm window lights gliding serenely right-to-left
    val span = w * 1.35f
    for (i in 0..7) {
        val seed = particles[i]
        val speed = 62f + (i % 3) * 26f
        val x = w * 1.18f - ((t * speed + seed.xFrac * span) % span)
        val y = horizonY - (12f + (i % 3) * 14f)
        val wWidth = 22f + seed.size * 18f
        val glowAlpha = (0.24f + 0.10f * sin(t * 1.4f + seed.phase)) * alphaScale
        drawLayeredGlow(
            center = Offset(x, y),
            radius = wWidth * 1.35f,
            color = Color(0xFFF3C68F),
            peakAlpha = glowAlpha * 0.65f,
            layers = 3
        )
        drawRoundRect(
            color = Color(0xFFFEF3C7).copy(alpha = glowAlpha * 1.1f),
            topLeft = Offset(x - wWidth * 0.45f, y - 4f),
            size = Size(wWidth * 0.9f, 8f),
            cornerRadius = CornerRadius(4f, 4f)
        )
    }
}

/**
 * City Ambience scene: soft out-of-focus midnight rain bokeh lights reflected below gentle droplets.
 */
private fun DrawScope.drawCityRainBokehScene(
    w: Float,
    h: Float,
    t: Float,
    particles: List<ParticleSeed>,
    alphaScale: Float
) {
    val palette = arrayOf(
        Color(0xFFF3C68F),
        Color(0xFF74B9B3),
        Color(0xFFB8A6E8),
        Color(0xFFE5B59B)
    )
    particles.take(18).forEachIndexed { idx, p ->
        val bx = w * (0.06f + p.xFrac * 0.88f)
        val by = h * (0.48f + p.yOffset * 0.34f)
        val shimmer = 0.55f + 0.45f * sin(t * (0.65f + p.speed * 0.6f) + p.phase)
        val r = 14f + p.size * 20f
        drawLayeredGlow(
            center = Offset(bx, by),
            radius = r,
            color = palette[idx % palette.size],
            peakAlpha = 0.16f * shimmer * alphaScale,
            layers = 3
        )
    }
    drawAtmosphericRainScene(w, h, t * 0.72f, particles.take(36), alphaScale * 0.55f)
}

/**
 * Bedroom Fan / Breeze scene: slow translucent wind ribbons drifting effortlessly across the dark.
 */
private fun DrawScope.drawFanWindRibbonsScene(
    w: Float,
    h: Float,
    t: Float,
    alphaScale: Float,
    reusablePath: Path
) {
    val ribbons = 5
    for (i in 0 until ribbons) {
        val baseY = h * (0.24f + i * 0.13f)
        val drift = (t * (0.14f + i * 0.03f) + i * 0.7f)
        val step = (w / 20f).coerceAtLeast(18f)
        reusablePath.reset()
        var prevX = 0f
        var prevY = baseY + sin(drift) * 16f
        reusablePath.moveTo(prevX, prevY)
        var x = step
        while (x <= w + step) {
            val nx = x / w
            val y = baseY + sin(nx * 2.2f * PI.toFloat() - drift) * (16f + i * 3f)
            val midX = (prevX + x) * 0.5f
            val midY = (prevY + y) * 0.5f
            reusablePath.quadraticTo(prevX, prevY, midX, midY)
            prevX = x
            prevY = y
            x += step
        }
        val tint = if (i % 2 == 0) Color(0xFF94D2CC) else Color(0xFFB8A6E8)
        drawPath(
            path = reusablePath,
            color = tint.copy(alpha = (0.10f + 0.04f * sin(t * 0.6f + i)) * alphaScale),
            style = Stroke(width = 2.2f + (i % 2) * 1.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

/**
 * Refined Northern Lights particle effect: ethereal shifting aurora curtains with smooth
 * width-proportional Bézier curves, crisp arctic pinprick stars, and an occasional falling comet.
 */
private fun DrawScope.drawNorthernLightsScene(
    w: Float,
    h: Float,
    t: Float,
    particles: List<ParticleSeed>,
    alphaScale: Float,
    reusableCurtainPath: Path
) {
    drawPinprickStarfield(
        w = w,
        h = h,
        t = t,
        particles = particles.take(32),
        yMinFrac = 0.05f,
        yMaxFrac = 0.45f,
        alphaScale = alphaScale * 0.85f
    )

    // 3 gossamer undulating aurora veils softly breathing in upper sky
    val curtainSpecs = listOf(
        Triple(0.20f, Color(0xFF34D399), 0.38f),
        Triple(0.28f, Color(0xFF5EEAD4), 0.30f),
        Triple(0.35f, Color(0xFFA78BFA), 0.24f)
    )
    val step = (w / 24f).coerceAtLeast(16f)
    curtainSpecs.forEachIndexed { idx, (yFrac, tint, speed) ->
        val baseY = h * yFrac
        val curtainHeight = h * (0.14f + idx * 0.025f)
        val breathe = 0.72f + 0.28f * sin(t * 0.55f + idx * 1.8f)
        reusableCurtainPath.reset()
        reusableCurtainPath.moveTo(0f, baseY + curtainHeight)
        var prevX = 0f
        var prevY = baseY + sin(t * speed + idx * 1.4f) * (20f + idx * 5f)
        reusableCurtainPath.lineTo(prevX, prevY)
        var x = step
        while (x <= w + step) {
            val nx = x / w
            val wave = sin(nx * (2.6f + idx * 0.6f) * PI.toFloat() + t * speed + idx * 1.4f) * (20f + idx * 5f)
            val ripple = cos(nx * 5.2f * PI.toFloat() - t * speed * 0.5f) * 7f
            val curY = baseY + wave + ripple
            reusableCurtainPath.quadraticTo(prevX, prevY, (prevX + x) * 0.5f, (prevY + curY) * 0.5f)
            prevX = x
            prevY = curY
            x += step
        }
        reusableCurtainPath.lineTo(w, prevY)
        reusableCurtainPath.lineTo(w, baseY + curtainHeight)
        reusableCurtainPath.close()
        drawPath(
            path = reusableCurtainPath,
            color = tint.copy(alpha = 0.11f * breathe * alphaScale)
        )
    }

    // Occasional quiet arctic shooting star / falling comet
    drawFallingComet(
        w = w, h = h, t = t,
        offsetSec = 1.8f, periodSec = 8.8f, durationSec = 1.30f,
        startXFrac = 0.22f, startYFrac = 0.10f,
        travelXFrac = 0.54f, travelYFrac = 0.18f,
        tailLength = 105f, tint = Color(0xFFCCFBF1), alphaScale = alphaScale * 0.90f
    )
}

private fun DrawScope.drawPinprickStarfield(
    w: Float,
    h: Float,
    t: Float,
    particles: List<ParticleSeed>,
    yMinFrac: Float,
    yMaxFrac: Float,
    alphaScale: Float
) {
    particles.forEachIndexed { idx, p ->
        val twinkle = 0.22f + 0.78f * (0.5f + 0.5f * sin(t * (1.0f + p.speed * 1.1f) + p.phase)).pow(1.6f)
        val sx = p.xFrac * w
        val sy = h * yMinFrac + p.yOffset * h * (yMaxFrac - yMinFrac)
        val starColor = when (idx % 4) {
            0 -> Color(0xFFF8FAFC)
            1 -> Color(0xFFDBEAFE)
            2 -> Color(0xFFEDE9FE)
            else -> Color(0xFFFEF3C7)
        }
        val radius = 0.9f + p.size * 1.15f
        if (idx % 3 == 0) {
            drawCircle(
                color = starColor.copy(alpha = 0.18f * twinkle * alphaScale),
                radius = radius * 3.0f,
                center = Offset(sx, sy)
            )
        }
        drawCircle(
            color = starColor.copy(alpha = 0.85f * twinkle * alphaScale),
            radius = radius,
            center = Offset(sx, sy)
        )
    }
}

private fun DrawScope.drawFallingComet(
    w: Float,
    h: Float,
    t: Float,
    offsetSec: Float,
    periodSec: Float,
    durationSec: Float,
    startXFrac: Float,
    startYFrac: Float,
    travelXFrac: Float,
    travelYFrac: Float,
    tailLength: Float,
    tint: Color,
    alphaScale: Float
) {
    val cycle = (t + offsetSec) % periodSec
    if (cycle >= durationSec) return

    val p = (cycle / durationSec).coerceIn(0f, 1f)
    val headX = (startXFrac + p * travelXFrac) * w
    val headY = (startYFrac + p * travelYFrac) * h

    val dx = travelXFrac * w
    val dy = travelYFrac * h
    val len = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
    val ux = dx / len
    val uy = dy / len

    val envelope = sin(p * PI).toFloat().pow(0.85f) * alphaScale

    // Segmented soft tail (avoids linearGradient shader allocation per frame)
    val segments = 5
    for (s in 0 until segments) {
        val f0 = s.toFloat() / segments.toFloat()
        val f1 = (s + 1).toFloat() / segments.toFloat()
        val fade = f1 * f1
        val startPt = Offset(headX - ux * tailLength * (1f - f0), headY - uy * tailLength * (1f - f0))
        val endPt = Offset(headX - ux * tailLength * (1f - f1), headY - uy * tailLength * (1f - f1))
        drawLine(
            color = tint.copy(alpha = 0.28f * fade * envelope),
            start = startPt,
            end = endPt,
            strokeWidth = 5.0f * (0.4f + 0.6f * f1),
            cap = StrokeCap.Round
        )
        if (s >= 2) {
            drawLine(
                color = Color.White.copy(alpha = 0.72f * fade * envelope),
                start = startPt,
                end = endPt,
                strokeWidth = 2.0f,
                cap = StrokeCap.Round
            )
        }
    }
    drawLayeredGlow(
        center = Offset(headX, headY),
        radius = 12f,
        color = tint,
        peakAlpha = 0.55f * envelope,
        layers = 3
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.90f * envelope),
        radius = 2.6f,
        center = Offset(headX, headY)
    )
    for (i in 1..3) {
        val frac = i * 0.22f
        val gx = headX - ux * tailLength * frac
        val gy = headY - uy * tailLength * frac + sin(t * 9f + i * 2f) * 2.5f
        drawCircle(
            color = tint.copy(alpha = (0.65f - frac * 0.7f).coerceAtLeast(0f) * envelope),
            radius = 1.6f,
            center = Offset(gx, gy)
        )
    }
}

private class CrescentPathCache {
    private var cachedRadius: Float = -1f
    private val fullMoon = Path()
    private val cutOut = Path()
    val crescent = Path()

    fun getPathForRadius(radius: Float): Path {
        if (kotlin.math.abs(radius - cachedRadius) > 0.25f) {
            cachedRadius = radius
            fullMoon.reset()
            fullMoon.addOval(Rect(-radius, -radius, radius, radius))
            val cutCx = radius * 0.42f
            val cutCy = -radius * 0.16f
            val cutR = radius * 0.78f
            cutOut.reset()
            cutOut.addOval(Rect(cutCx - cutR, cutCy - cutR, cutCx + cutR, cutCy + cutR))
            crescent.reset()
            crescent.op(fullMoon, cutOut, PathOperation.Difference)
        }
        return crescent
    }
}

/**
 * Refined minimalist glowing crescent moon emblem for Explore hero & Bedside clock.
 */
@Composable
fun CrescentMoonEmblem(
    isAudioPlaying: Boolean,
    isPaused: Boolean = false,
    modifier: Modifier = Modifier
) {
    var t by remember { mutableFloatStateOf(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val crescentCache = remember { CrescentPathCache() }
    val shouldAnimate = isAudioPlaying && !isPaused

    LaunchedEffect(shouldAnimate, lifecycleOwner) {
        if (!shouldAnimate) return@LaunchedEffect
        var accumulatedSec = t
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastNanos = -1L
            while (true) {
                withFrameNanos { nanos ->
                    if (lastNanos >= 0L) {
                        accumulatedSec += ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.25f)
                        t = accumulatedSec
                    }
                    lastNanos = nanos
                }
                delay(33L)
            }
        }
    }
    Canvas(modifier = modifier) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val r = minOf(size.width, size.height) * 0.32f
        val bobY = if (shouldAnimate) sin(t * 1.25f) * 3.5f else 0f
        val center = Offset(size.width * 0.50f, size.height * 0.52f + bobY)
        val glowPulse = if (shouldAnimate) 0.75f + 0.25f * sin(t * 1.4f) else 0.85f

        drawLayeredGlow(
            center = center,
            radius = r * 2.2f,
            color = Color(0xFFF3D5A5),
            peakAlpha = 0.26f * glowPulse,
            layers = 4
        )

        val crescentPath = crescentCache.getPathForRadius(r)
        translate(left = center.x, top = center.y) {
            drawPath(
                path = crescentPath,
                color = Color(0xFFF3DFC1).copy(alpha = 0.92f)
            )
        }

        val s1 = 0.40f + 0.60f * (0.5f + 0.5f * sin(t * 1.9f))
        val s2 = 0.40f + 0.60f * (0.5f + 0.5f * sin(t * 1.5f + 2.1f))
        drawCircle(
            color = Color(0xFFFEF3C7).copy(alpha = 0.85f * s1),
            radius = 2.4f,
            center = Offset(size.width * 0.20f, size.height * 0.26f)
        )
        drawCircle(
            color = Color(0xFFD8C9FF).copy(alpha = 0.78f * s2),
            radius = 2.0f,
            center = Offset(size.width * 0.82f, size.height * 0.30f)
        )
        drawCircle(
            color = Color(0xFFA7DCD8).copy(alpha = 0.70f * s1),
            radius = 1.6f,
            center = Offset(size.width * 0.78f, size.height * 0.76f)
        )
    }
}

@Composable
fun MiniWaveformBadge(
    color: Color,
    isPaused: Boolean = false,
    modifier: Modifier = Modifier
) {
    val heights = if (isPaused) {
        listOf(0.35f, 0.58f, 0.35f)
    } else {
        val transition = rememberInfiniteTransition(label = "eq_wave")
        val p1 by transition.animateFloat(
            initialValue = 0.3f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse),
            label = "bar1"
        )
        val p2 by transition.animateFloat(
            initialValue = 0.9f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(tween(540, easing = LinearEasing), RepeatMode.Reverse),
            label = "bar2"
        )
        val p3 by transition.animateFloat(
            initialValue = 0.4f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(tween(360, easing = LinearEasing), RepeatMode.Reverse),
            label = "bar3"
        )
        listOf(p1, p2, p3)
    }

    Row(
        modifier = modifier
            .width(18.dp)
            .height(14.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        heights.forEach { frac ->
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(14.dp)
            ) {
                val barH = size.height * frac
                drawRoundRect(
                    color = color,
                    topLeft = Offset(0f, size.height - barH),
                    size = Size(size.width, barH),
                    cornerRadius = CornerRadius(2f, 2f)
                )
            }
        }
    }
}
