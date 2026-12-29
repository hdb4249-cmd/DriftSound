package com.brgvlabs.driftsound.ui.components

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.brgvlabs.driftsound.R
import com.brgvlabs.driftsound.ads.StudioPassPolicy
import com.brgvlabs.driftsound.data.preferences.MAX_WARM_EYE_CARE_TINT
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

/**
 * Full-screen bedside OLED Sleep Mode overlay featuring pure #000000 backdrop,
 * animated gradient aurora, crescent moon emblem, dimmed clock with burn-in drift,
 * linked sleep timer end-time indicator, and collapsible bedtime dimmer drawer.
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
    isPaused: Boolean = false,
    isTransientlyPaused: Boolean = false,
    masterVolume: Float = 1.0f,
    onMasterVolumeChange: ((Float) -> Unit)? = null,
    onTogglePauseResume: (() -> Unit)? = null,
    onSelectVisualScene: (VisualScene) -> Unit = {},
    onToggleBreathingGuide: () -> Unit = {},
    onBrightnessChange: (Float) -> Unit,
    onWarmEyeCareChange: (Float) -> Unit,
    onGradientThemeSelected: (SleepGradientTheme) -> Unit,
    onOpenTimerDialog: () -> Unit,
    onExtendTimer: ((Int) -> Unit)? = null,
    onStopAll: () -> Unit,
    onExitSleepMode: () -> Unit,
    isStudioPassActive: Boolean = false
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
        var anchoredTimerEndMillis by remember { mutableLongStateOf(0L) }
        var showControlsDrawer by remember { mutableStateOf(false) }

        BackHandler(enabled = visible) {
            if (showControlsDrawer) {
                showControlsDrawer = false
            } else {
                onExitSleepMode()
            }
        }
        var isMinimalChrome by remember { mutableStateOf(false) }
        var hasShownTapToShowHint by remember { mutableStateOf(false) }
        var showTapToShowHint by remember { mutableStateOf(false) }
        var driftPhase by remember { mutableFloatStateOf(0f) }

        val context = LocalContext.current
        val density = LocalDensity.current
        var is24Hour by remember { mutableStateOf(DateFormat.is24HourFormat(context)) }
        val lifecycleOwner = LocalLifecycleOwner.current

        LaunchedEffect(visible, lifecycleOwner) {
            if (visible) {
                isMinimalChrome = false
                showControlsDrawer = false
                hasShownTapToShowHint = false
                showTapToShowHint = false
                is24Hour = DateFormat.is24HourFormat(context)
            }
            if (!visible) return@LaunchedEffect
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    nowMillis = System.currentTimeMillis()
                    is24Hour = DateFormat.is24HourFormat(context)
                    delay(15_000L)
                }
            }
        }

        LaunchedEffect(isMinimalChrome) {
            if (isMinimalChrome && !hasShownTapToShowHint) {
                hasShownTapToShowHint = true
                showTapToShowHint = true
                delay(2_600L)
                showTapToShowHint = false
            } else if (!isMinimalChrome) {
                showTapToShowHint = false
            }
        }

        LaunchedEffect(visible, lifecycleOwner) {
            if (!visible) return@LaunchedEffect
            var accumulatedSec = driftPhase
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                var lastNanos = -1L
                while (true) {
                    withFrameNanos { nanos ->
                        if (lastNanos >= 0L) {
                            accumulatedSec += ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 12f)
                            driftPhase = accumulatedSec
                        }
                        lastNanos = nanos
                    }
                    delay(10_000L)
                }
            }
        }

        val clockText = remember(nowMillis, is24Hour) {
            val pattern = if (is24Hour) "HH:mm" else "h:mm"
            SimpleDateFormat(pattern, Locale.getDefault()).format(Date(nowMillis))
        }
        val amPmText = remember(nowMillis, is24Hour) {
            if (is24Hour) "" else SimpleDateFormat("a", Locale.getDefault()).format(Date(nowMillis))
        }
        val dateText = remember(nowMillis) {
            SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(Date(nowMillis))
        }

        val audioSummary = buildList {
            if (!synthSummary.isNullOrBlank()) add(synthSummary)
            addAll(activeMix.values.map { it.sound.displayName })
        }

        val isBreathingActive = breathingGuideEnabled || selectedScene == VisualScene.BREATHING
        val maxDriftPx = with(density) { 9.dp.toPx() }
        val targetDriftOffset = IntOffset(
            x = (sin(driftPhase * 0.08f) * maxDriftPx).roundToInt(),
            y = (cos(driftPhase * 0.06f) * maxDriftPx).roundToInt()
        )
        val animatedDriftOffset by animateIntOffsetAsState(
            targetValue = targetDriftOffset,
            animationSpec = tween(durationMillis = 8000),
            label = "oled_burn_in_drift"
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(OledPureBlack)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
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
                isPaused = isPaused,
                intensityMultiplier = 0.65f,
                modifier = Modifier.fillMaxSize()
            )

            AmbientVisualizerCanvas(
                activeMix = activeMix,
                scene = selectedScene,
                intensity = (visualIntensity * 0.82f).coerceIn(0.22f, 0.90f),
                isSynthPlaying = isSynthPlaying,
                isPaused = isPaused,
                showBreathingGuide = breathingGuideEnabled,
                modifier = Modifier.fillMaxSize()
            )

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val maxDrawerHeight = maxHeight * 0.60f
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
                                        contentDescription = null,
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
                                            contentDescription = null,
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

                                if (timerSecondsLeft > 0 && onExtendTimer != null) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(
                                        onClick = { onExtendTimer(15) },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
                                        modifier = Modifier.testTag("sleep_mode_extend_timer_pill")
                                    ) {
                                        Text(
                                            text = stringResource(R.string.sleep_timer_plus_15m_short),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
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

                    // Center: Gentle drifting Crescent Moon emblem (hidden when breathing halo takes center stage) + Dimmed Clock + 4-7-8 Cue
                    Column(
                        modifier = Modifier.offset { animatedDriftOffset },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (!isBreathingActive) {
                            CrescentMoonEmblem(
                                isAudioPlaying = audioSummary.isNotEmpty(),
                                isPaused = isPaused,
                                modifier = Modifier
                                    .size(98.dp)
                                    .testTag("sleep_mode_cartoon_moon")
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                        }

                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.Center
                        ) {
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
                            if (amPmText.isNotEmpty()) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = amPmText,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.62f),
                                    modifier = Modifier.padding(bottom = 14.dp)
                                )
                            }
                        }
                        Text(
                            text = dateText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.70f)
                        )

                        if (isBreathingActive) {
                            Spacer(modifier = Modifier.height(14.dp))
                            BreathingCuePill(isPaused = isPaused)
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        if (!isMinimalChrome) {
                            if (audioSummary.isNotEmpty()) {
                                Surface(
                                    shape = CircleShape,
                                    color = if (isPaused) {
                                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.20f)
                                    } else {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                                    }
                                ) {
                                    Text(
                                        text = when {
                                            isTransientlyPaused -> stringResource(R.string.label_paused_focus)
                                            isPaused -> stringResource(R.string.label_paused_user)
                                            else -> audioSummary.joinToString(" • ")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isPaused) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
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

                        LaunchedEffect(timerSecondsLeft) {
                            if (timerSecondsLeft <= 0L) {
                                anchoredTimerEndMillis = 0L
                            } else {
                                val expectedEndMillis = System.currentTimeMillis() + timerSecondsLeft * 1000L
                                if (anchoredTimerEndMillis == 0L || kotlin.math.abs(expectedEndMillis - anchoredTimerEndMillis) > 2_500L) {
                                    anchoredTimerEndMillis = expectedEndMillis
                                }
                            }
                        }

                        if (timerSecondsLeft > 0) {
                            Spacer(modifier = Modifier.height(10.dp))
                            val targetEndMillis = if (anchoredTimerEndMillis > 0L) {
                                anchoredTimerEndMillis
                            } else {
                                System.currentTimeMillis() + timerSecondsLeft * 1000L
                            }
                            val endTimeText = remember(targetEndMillis, is24Hour) {
                                val pattern = if (is24Hour) "HH:mm" else "h:mm a"
                                SimpleDateFormat(pattern, Locale.getDefault())
                                    .format(Date(targetEndMillis))
                            }
                            Surface(
                                onClick = onOpenTimerDialog,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
                                modifier = Modifier.testTag("sleep_mode_fade_pill")
                            ) {
                                Text(
                                    text = stringResource(R.string.sleep_mode_fade_pill, endTimeText),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        }

                        val tapToShowHintAlpha by animateFloatAsState(
                            targetValue = if (showTapToShowHint) 1f else 0f,
                            animationSpec = tween(durationMillis = 350),
                            label = "tap_to_show_hint_alpha"
                        )
                        Text(
                            text = stringResource(R.string.sleep_mode_tap_to_show),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier
                                .padding(top = 12.dp)
                                .alpha(tapToShowHintAlpha)
                        )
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
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = maxDrawerHeight),
                                    shape = RoundedCornerShape(24.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                                    colors = CardDefaults.cardColors(
                                        containerColor = Color(0xFF0A0A12).copy(alpha = 0.90f)
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .verticalScroll(rememberScrollState())
                                            .padding(16.dp),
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
                                                val isLocked = StudioPassPolicy.isThemeLocked(theme, isStudioPassActive)
                                                FilterChip(
                                                    selected = selected,
                                                    onClick = { onGradientThemeSelected(theme) },
                                                    label = { Text(theme.label, fontSize = 11.sp) },
                                                    trailingIcon = if (isLocked) {
                                                        {
                                                            Icon(
                                                                imageVector = Icons.Default.Lock,
                                                                contentDescription = stringResource(R.string.cd_studio_pass_locked),
                                                                tint = MaterialTheme.colorScheme.tertiary,
                                                                modifier = Modifier.size(13.dp)
                                                            )
                                                        }
                                                    } else null,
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
                                                contentDescription = null,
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
                                                contentDescription = null,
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
                                                valueRange = 0.0f..MAX_WARM_EYE_CARE_TINT,
                                                colors = SliderDefaults.colors(
                                                    thumbColor = MaterialTheme.colorScheme.tertiary,
                                                    activeTrackColor = MaterialTheme.colorScheme.tertiary
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("sleep_mode_warm_slider")
                                            )
                                            Text(
                                                text = stringResource(R.string.label_percent, (appearance.warmEyeCareTint / MAX_WARM_EYE_CARE_TINT * 100).toInt()),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        if (onMasterVolumeChange != null) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.secondary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = stringResource(R.string.label_volume_short),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.width(46.dp)
                                                )
                                                Slider(
                                                    value = masterVolume,
                                                    onValueChange = onMasterVolumeChange,
                                                    valueRange = 0.0f..1.0f,
                                                    colors = SliderDefaults.colors(
                                                        thumbColor = MaterialTheme.colorScheme.secondary,
                                                        activeTrackColor = MaterialTheme.colorScheme.secondary
                                                    ),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .testTag("sleep_mode_volume_slider")
                                                )
                                                Text(
                                                    text = stringResource(R.string.label_percent, (masterVolume * 100).toInt()),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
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
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(
                                            if (showControlsDrawer) R.string.sleep_mode_hide_panel else R.string.sleep_mode_scene_and_glow
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (audioSummary.isNotEmpty() && onTogglePauseResume != null) {
                                    OutlinedButton(
                                        onClick = onTogglePauseResume,
                                        shape = CircleShape,
                                        border = BorderStroke(
                                            1.dp,
                                            if (isPaused) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                            else MaterialTheme.colorScheme.surfaceVariant
                                        ),
                                        modifier = Modifier
                                            .height(54.dp)
                                            .testTag("sleep_mode_pause_resume_button")
                                    ) {
                                        Icon(
                                            imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                            contentDescription = stringResource(
                                                if (isPaused) R.string.action_resume else R.string.action_pause
                                            ),
                                            tint = if (isPaused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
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
                                        contentDescription = null,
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
}
