package com.brgvlabs.driftsound.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Brightness4
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.brgvlabs.driftsound.R
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.brgvlabs.driftsound.data.preferences.SleepAppearanceSettings
import com.brgvlabs.driftsound.data.preferences.SleepGradientTheme
import com.brgvlabs.driftsound.playback.ActiveSoundState
import com.brgvlabs.driftsound.ui.theme.OledPureBlack
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

val LocalSleepAppearance = compositionLocalOf { SleepAppearanceSettings() }

fun computeWarmEyeCareAlpha(warmEyeCareTint: Float): Float {
    return (warmEyeCareTint * 0.28f).coerceIn(0f, 0.22f)
}

/**
 * Software night-dim scrim calibrated to complement hardware [WindowManager.LayoutParams.screenBrightness].
 * Hardware backlight handles 100% -> 55%; below 55%, a subtle extra scrim ramps smoothly up to 36%
 * so content stays legible even at 15% without harsh double-dimming.
 */
fun computeNightDimScrimAlpha(nightBrightness: Float): Float {
    return ((0.55f - nightBrightness) / 0.40f * 0.36f).coerceIn(0f, 0.36f)
}

/**
 * Rounded dialog container that applies the active Warm Eye-Care tint and calibrated night dim scrim
 * directly inside the Dialog window so dialogs never flash bright white/blue over a dimmed screen.
 */
@Composable
fun EyeCareDialogCard(
    modifier: Modifier = Modifier,
    appearance: SleepAppearanceSettings = LocalSleepAppearance.current,
    shape: Shape = RoundedCornerShape(24.dp),
    elevation: Dp = 8.dp,
    content: @Composable () -> Unit
) {
    val warmAlpha = computeWarmEyeCareAlpha(appearance.warmEyeCareTint)
    val dimAlpha = computeNightDimScrimAlpha(appearance.nightBrightness)
    Card(
        modifier = modifier,
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = elevation)
    ) {
        Box {
            content()
            if (warmAlpha > 0.005f) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(Color(0xFFFF7A00).copy(alpha = warmAlpha))
                )
            }
            if (dimAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(Color.Black.copy(alpha = dimAlpha))
                )
            }
        }
    }
}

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

/**
 * Full-screen bedside OLED Sleep Mode overlay featuring pure #000000 backdrop,
 * animated gradient aurora, cartoon mascot, dimmed clock with burn-in drift,
 * linked sleep timer countdown, and collapsible bedtime dimmer drawer.
 */
@Composable
fun BedsideSleepModeOverlay(
    visible: Boolean,
    appearance: SleepAppearanceSettings,
    activeMix: Map<String, ActiveSoundState>,
    selectedScene: VisualScene,
    visualIntensity: Float = 0.85f,
    breathingGuideEnabled: Boolean = false,
    isSynthPlaying: Boolean,
    synthSummary: String?,
    timerSecondsLeft: Long,
    onSelectVisualScene: (VisualScene) -> Unit = {},
    onToggleBreathingGuide: () -> Unit = {},
    onBrightnessChange: (Float) -> Unit,
    onWarmEyeCareChange: (Float) -> Unit,
    onGradientThemeSelected: (SleepGradientTheme) -> Unit,
    onOpenTimerDialog: () -> Unit,
    onStopAll: () -> Unit,
    onExitSleepMode: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        BackHandler(enabled = visible) {
            onExitSleepMode()
        }

        var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
        var showControlsDrawer by remember { mutableStateOf(false) }
        var isMinimalChrome by remember { mutableStateOf(false) }
        var driftPhase by remember { mutableFloatStateOf(0f) }

        val lifecycleOwner = LocalLifecycleOwner.current

        LaunchedEffect(visible, lifecycleOwner) {
            if (visible) {
                isMinimalChrome = false
                showControlsDrawer = false
            }
            if (!visible) return@LaunchedEffect
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    nowMillis = System.currentTimeMillis()
                    delay(15_000L)
                }
            }
        }

        LaunchedEffect(visible, lifecycleOwner) {
            if (!visible) return@LaunchedEffect
            var accumulatedSec = 0f
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                var lastNanos = -1L
                while (true) {
                    withFrameNanos { nanos ->
                        if (lastNanos >= 0L) {
                            accumulatedSec += ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 1f)
                            driftPhase = accumulatedSec
                        }
                        lastNanos = nanos
                    }
                    delay(500L)
                }
            }
        }

        val clockText = remember(nowMillis) {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nowMillis))
        }
        val dateText = remember(nowMillis) {
            SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(Date(nowMillis))
        }

        val audioSummary = buildList {
            if (!synthSummary.isNullOrBlank()) add(synthSummary)
            addAll(activeMix.values.map { it.sound.displayName })
        }

        val isBreathingActive = breathingGuideEnabled || selectedScene == VisualScene.BREATHING
        val driftX = (sin(driftPhase * 0.08f) * 6f).roundToInt()
        val driftY = (cos(driftPhase * 0.06f) * 6f).roundToInt()

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(OledPureBlack)
                .clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null
                ) {
                    if (showControlsDrawer) {
                        showControlsDrawer = false
                    } else {
                        isMinimalChrome = !isMinimalChrome
                    }
                }
                .testTag("bedside_sleep_mode_overlay")
        ) {
            AnimatedSleepGradientBackground(
                enabled = true,
                oledPureBlack = true,
                gradientTheme = appearance.gradientTheme,
                isAudioActive = audioSummary.isNotEmpty(),
                intensityMultiplier = 0.65f,
                modifier = Modifier.fillMaxSize()
            )

            AmbientVisualizerCanvas(
                activeMix = activeMix,
                scene = selectedScene,
                intensity = (visualIntensity * 0.82f).coerceIn(0.22f, 0.90f),
                isSynthPlaying = isSynthPlaying,
                showBreathingGuide = breathingGuideEnabled,
                modifier = Modifier.fillMaxSize()
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top Row: Minimal OLED badge + Sleep Timer quick pill + Close button (fades in minimal view)
                AnimatedVisibility(
                    visible = !isMinimalChrome,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFF0E0E16).copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Bedtime,
                                    contentDescription = stringResource(R.string.cd_oled_sleep_mode),
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(selectedScene.labelResId),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.84f)
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                onClick = onOpenTimerDialog,
                                shape = CircleShape,
                                color = if (timerSecondsLeft > 0) {
                                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.18f)
                                } else {
                                    Color(0xFF0E0E16).copy(alpha = 0.72f)
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (timerSecondsLeft > 0) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                ),
                                modifier = Modifier.testTag("sleep_mode_timer_pill")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Timer,
                                        contentDescription = stringResource(R.string.label_sleep_timer),
                                        tint = if (timerSecondsLeft > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (timerSecondsLeft > 0) {
                                            String.format(Locale.US, "%02d:%02d", timerSecondsLeft / 60, timerSecondsLeft % 60)
                                        } else {
                                            stringResource(R.string.label_timer_short)
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (timerSecondsLeft > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(6.dp))

                            IconButton(
                                onClick = onExitSleepMode,
                                modifier = Modifier.testTag("exit_sleep_mode_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.cd_exit_sleep_mode),
                                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                                )
                            }
                        }
                    }
                }

                // Center: Gentle drifting Cartoon Mascot (hidden when breathing halo takes center stage) + Dimmed Clock + 4-7-8 Cue
                Column(
                    modifier = Modifier.offset { IntOffset(driftX, driftY) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (!isBreathingActive) {
                        CartoonMoonMascot(
                            isAudioPlaying = audioSummary.isNotEmpty(),
                            modifier = Modifier
                                .size(98.dp)
                                .testTag("sleep_mode_cartoon_moon")
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                    }

                    Text(
                        text = clockText,
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = 74.sp,
                            fontWeight = FontWeight.Light,
                            letterSpacing = 2.sp,
                            fontFeatureSettings = "tnum"
                        ),
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.84f)
                    )
                    Text(
                        text = dateText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.70f)
                    )

                    if (isBreathingActive) {
                        Spacer(modifier = Modifier.height(14.dp))
                        BreathingCuePill()
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    if (!isMinimalChrome) {
                        if (audioSummary.isNotEmpty()) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                            ) {
                                Text(
                                    text = audioSummary.joinToString(" • "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        } else {
                            Text(
                                text = stringResource(R.string.sleep_mode_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f)
                            )
                        }
                    }

                    if (timerSecondsLeft > 0) {
                        Spacer(modifier = Modifier.height(10.dp))
                        val m = timerSecondsLeft / 60
                        val s = timerSecondsLeft % 60
                        val formattedTimer = String.format(Locale.US, "%02d:%02d", m, s)
                        Surface(
                            onClick = onOpenTimerDialog,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
                            modifier = Modifier.testTag("sleep_mode_fade_pill")
                        ) {
                            Text(
                                text = stringResource(R.string.sleep_mode_fade_pill, formattedTimer),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                // Bottom: Collapsible Scene & Glow Drawer + Large Sleepy-Thumb Action Pills
                AnimatedVisibility(
                    visible = !isMinimalChrome,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AnimatedVisibility(
                            visible = showControlsDrawer,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(24.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                                colors = CardDefaults.cardColors(
                                    containerColor = Color(0xFF0A0A12).copy(alpha = 0.90f)
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.sleep_mode_scene_title),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        FilterChip(
                                            selected = isBreathingActive,
                                            onClick = onToggleBreathingGuide,
                                            label = { Text(stringResource(R.string.label_breathing_478), fontSize = 11.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.30f),
                                                selectedLabelColor = MaterialTheme.colorScheme.secondary
                                            ),
                                            modifier = Modifier.testTag("sleep_mode_breathing_chip")
                                        )
                                        VisualScene.entries.forEach { scene ->
                                            val selected = scene == selectedScene
                                            FilterChip(
                                                selected = selected,
                                                onClick = { onSelectVisualScene(scene) },
                                                label = { Text(stringResource(scene.labelResId), fontSize = 11.sp) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                                )
                                            )
                                        }
                                    }

                                    Text(
                                        text = stringResource(R.string.sleep_mode_ambient_glow),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        SleepGradientTheme.entries.forEach { theme ->
                                            val selected = theme == appearance.gradientTheme
                                            FilterChip(
                                                selected = selected,
                                                onClick = { onGradientThemeSelected(theme) },
                                                label = { Text(theme.label, fontSize = 11.sp) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                                )
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.BrightnessLow,
                                            contentDescription = stringResource(R.string.cd_night_brightness),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.label_dim),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.width(46.dp)
                                        )
                                        Slider(
                                            value = appearance.nightBrightness,
                                            onValueChange = onBrightnessChange,
                                            valueRange = 0.15f..1.0f,
                                            colors = SliderDefaults.colors(
                                                thumbColor = MaterialTheme.colorScheme.primary,
                                                activeTrackColor = MaterialTheme.colorScheme.primary
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("sleep_mode_brightness_slider")
                                        )
                                        Text(
                                            text = stringResource(R.string.label_percent, (appearance.nightBrightness * 100).toInt()),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Bedtime,
                                            contentDescription = stringResource(R.string.cd_warm_eyecare_tint),
                                            tint = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.label_warm),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.width(46.dp)
                                        )
                                        Slider(
                                            value = appearance.warmEyeCareTint,
                                            onValueChange = onWarmEyeCareChange,
                                            valueRange = 0.0f..0.65f,
                                            colors = SliderDefaults.colors(
                                                thumbColor = MaterialTheme.colorScheme.tertiary,
                                                activeTrackColor = MaterialTheme.colorScheme.tertiary
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("sleep_mode_warm_slider")
                                        )
                                        Text(
                                            text = stringResource(R.string.label_percent, (appearance.warmEyeCareTint / 0.65f * 100).toInt()),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { showControlsDrawer = !showControlsDrawer },
                                shape = CircleShape,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(54.dp)
                                    .testTag("sleep_mode_customize_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = stringResource(R.string.cd_scene_glow_settings),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (showControlsDrawer) "Hide Panel" else "Scene & Glow",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (audioSummary.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = onStopAll,
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                                    modifier = Modifier
                                        .height(54.dp)
                                        .testTag("sleep_mode_stop_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Stop,
                                        contentDescription = stringResource(R.string.cd_stop_audio),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            Button(
                                onClick = onExitSleepMode,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.88f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(54.dp)
                                    .testTag("sleep_mode_wake_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WbSunny,
                                    contentDescription = stringResource(R.string.cd_wake_screen),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.sleep_mode_wake), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Quick Night Display & Brightness Control Dialog accessible from any tab.
 */
@Composable
fun NightDisplayDialog(
    appearance: SleepAppearanceSettings,
    onOledToggle: (Boolean) -> Unit,
    onAnimatedGradientToggle: (Boolean) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onWarmEyeCareChange: (Float) -> Unit,
    onGradientThemeSelected: (SleepGradientTheme) -> Unit,
    onEnterSleepMode: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        EyeCareDialogCard(
            appearance = appearance,
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Brightness4,
                            contentDescription = stringResource(R.string.cd_night_display),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.night_dialog_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
                    }
                }

                // Pure Black Background toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_oled_toggle_title), style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(R.string.settings_oled_toggle_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = appearance.oledPureBlack,
                        onCheckedChange = onOledToggle,
                        modifier = Modifier.testTag("oled_black_switch")
                    )
                }

                // Animated Sleep Gradients toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_gradient_toggle_title), style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(R.string.settings_gradient_toggle_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = appearance.animatedGradientEnabled,
                        onCheckedChange = onAnimatedGradientToggle,
                        modifier = Modifier.testTag("animated_gradient_switch")
                    )
                }

                // Gradient Palette Selector
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SleepGradientTheme.entries.forEach { theme ->
                        FilterChip(
                            selected = theme == appearance.gradientTheme,
                            onClick = { onGradientThemeSelected(theme) },
                            label = { Text(theme.label, fontSize = 11.sp) }
                        )
                    }
                }

                // Night Brightness Slider
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.settings_brightness_title), style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(R.string.label_percent, (appearance.nightBrightness * 100).toInt()),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = appearance.nightBrightness,
                        onValueChange = onBrightnessChange,
                        valueRange = 0.15f..1.0f,
                        modifier = Modifier.testTag("night_brightness_slider")
                    )
                }

                // Warm Eye-Care Blue-Light Filter Slider
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.settings_warm_filter_title), style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(R.string.label_percent, (appearance.warmEyeCareTint / 0.65f * 100).toInt()),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    Slider(
                        value = appearance.warmEyeCareTint,
                        onValueChange = onWarmEyeCareChange,
                        valueRange = 0.0f..0.65f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.tertiary,
                            activeTrackColor = MaterialTheme.colorScheme.tertiary
                        ),
                        modifier = Modifier.testTag("warm_eyecare_slider")
                    )
                }

                Button(
                    onClick = {
                        onDismiss()
                        onEnterSleepMode()
                    },
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("launch_sleep_mode_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Bedtime,
                        contentDescription = stringResource(R.string.night_dialog_enter_sleep_mode),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.night_dialog_enter_sleep_mode))
                }
            }
        }
    }
}
