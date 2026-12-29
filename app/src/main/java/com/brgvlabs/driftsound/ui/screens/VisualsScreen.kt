package com.brgvlabs.driftsound.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brgvlabs.driftsound.R
import com.brgvlabs.driftsound.ads.StudioPassPolicy
import com.brgvlabs.driftsound.data.preferences.MAX_WARM_EYE_CARE_TINT
import com.brgvlabs.driftsound.ui.components.AmbientVisualizerCanvas
import com.brgvlabs.driftsound.ui.components.AnimatedSleepGradientBackground
import com.brgvlabs.driftsound.ui.components.CenteredBreathingGuideOverlay
import com.brgvlabs.driftsound.ui.components.CuratedVisualBackdrops
import com.brgvlabs.driftsound.ui.components.SleepTimerDialog
import com.brgvlabs.driftsound.ui.components.VisualScene
import com.brgvlabs.driftsound.ui.theme.OledPureBlack
import com.brgvlabs.driftsound.ui.viewmodel.SoundViewModel
import java.util.Locale

@Composable
fun VisualsScreen(
    viewModel: SoundViewModel,
    onRequestStudioPass: ((onUnlocked: () -> Unit) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val activeMix by viewModel.activeMix.collectAsStateWithLifecycle()
    val synthState by viewModel.synthState.collectAsStateWithLifecycle()
    val selectedScene by viewModel.selectedVisualScene.collectAsStateWithLifecycle()
    val visualIntensity by viewModel.visualIntensity.collectAsStateWithLifecycle()
    val breathingGuideEnabled by viewModel.breathingGuideEnabled.collectAsStateWithLifecycle()
    val showPhotoBackdrop by viewModel.showPhotoBackdrop.collectAsStateWithLifecycle()
    val appearance by viewModel.appearanceSettings.collectAsStateWithLifecycle()
    val backdrops by viewModel.curatedBackdrops.collectAsStateWithLifecycle()
    val backdropIndex by viewModel.currentBackdropIndex.collectAsStateWithLifecycle()
    val timerSecondsLeft by viewModel.timerRemainingSeconds.collectAsStateWithLifecycle()
    val isPaused by viewModel.isPaused.collectAsStateWithLifecycle()
    val isStudioPassActive by viewModel.isStudioPassActive.collectAsStateWithLifecycle()

    var showTimerDialog by remember { mutableStateOf(false) }
    var isTuningExpanded by remember { mutableStateOf(false) }

    val effectiveShowPhotoBackdrop = showPhotoBackdrop &&
        !StudioPassPolicy.isPhotoBackdropLocked(isStudioPassActive)
    val currentBackdrop = backdrops.getOrNull(backdropIndex) ?: CuratedVisualBackdrops.AURORA_LAKE
    val canCyclePhotos = backdrops.size > 1
    val anyAudioActive = activeMix.isNotEmpty() || synthState.isPlaying
    val isBreathingActive = breathingGuideEnabled || selectedScene == VisualScene.BREATHING

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (appearance.oledPureBlack) OledPureBlack else MaterialTheme.colorScheme.background)
            .testTag("visuals_screen")
    ) {
        // High-resolution scene-matched photography with instant, flicker-free direct crossfade
        if (effectiveShowPhotoBackdrop) {
            Crossfade(
                targetState = currentBackdrop,
                animationSpec = tween(durationMillis = 550),
                label = "curated_backdrop_crossfade"
            ) { backdrop ->
                Image(
                    painter = painterResource(id = backdrop.drawableResId),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.56f),
                                Color.Black.copy(alpha = 0.24f),
                                OledPureBlack.copy(alpha = 0.90f)
                            )
                        )
                    )
            )
        }

        val effectiveGradientTheme = if (StudioPassPolicy.isThemeLocked(appearance.gradientTheme, isStudioPassActive)) {
            com.brgvlabs.driftsound.data.preferences.SleepGradientTheme.MIDNIGHT_AURORA
        } else {
            appearance.gradientTheme
        }
        AnimatedSleepGradientBackground(
            enabled = appearance.animatedGradientEnabled && !effectiveShowPhotoBackdrop,
            oledPureBlack = appearance.oledPureBlack,
            gradientTheme = effectiveGradientTheme,
            isAudioActive = anyAudioActive,
            isPaused = isPaused,
            intensityMultiplier = 0.62f,
            drawBaseBackground = false,
            modifier = Modifier.fillMaxSize()
        )

        // Subtle atmospheric particle effects (comets, twinkling stars, embers, fireflies, fine rain, breathing orb)
        AmbientVisualizerCanvas(
            activeMix = activeMix,
            scene = selectedScene,
            intensity = visualIntensity,
            isSynthPlaying = synthState.isPlaying,
            isPaused = isPaused,
            showBreathingGuide = breathingGuideEnabled,
            modifier = Modifier.fillMaxSize()
        )

        // Foreground Bedside Studio Controls
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val maxBottomCardHeight = maxHeight * 0.65f
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.visuals_title),
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        val sceneLabel = stringResource(selectedScene.labelResId)
                        Text(
                            text = when {
                                isBreathingActive && anyAudioActive ->
                                    stringResource(R.string.visuals_subtitle_breathing_active, sceneLabel)
                                isBreathingActive ->
                                    stringResource(R.string.visuals_subtitle_breathing_idle)
                                activeMix.isNotEmpty() ->
                                    pluralStringResource(
                                        R.plurals.visuals_subtitle_sounds_syncing,
                                        activeMix.size,
                                        activeMix.size,
                                        sceneLabel
                                    )
                                synthState.isPlaying ->
                                    stringResource(
                                        R.string.visuals_subtitle_synth_syncing,
                                        synthState.noiseColor.label,
                                        sceneLabel
                                    )
                                else ->
                                    stringResource(R.string.visuals_subtitle_idle)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    // Self-explanatory 2-option Background Switcher: Dark Sky vs Scenic Photo
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.62f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                    ) {
                        Row(
                            modifier = Modifier.padding(3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            BackgroundModeOption(
                                label = stringResource(R.string.visuals_mode_dark),
                                icon = Icons.Default.DarkMode,
                                selected = !effectiveShowPhotoBackdrop,
                                onClick = { viewModel.setPhotoBackdropEnabled(false) },
                                testTag = "background_mode_dark"
                            )
                            val isPhotoLocked = StudioPassPolicy.isPhotoBackdropLocked(isStudioPassActive)
                            BackgroundModeOption(
                                label = stringResource(R.string.visuals_mode_photo),
                                icon = if (isPhotoLocked) Icons.Default.Lock else Icons.Default.PhotoLibrary,
                                selected = effectiveShowPhotoBackdrop,
                                onClick = {
                                    if (isPhotoLocked && onRequestStudioPass != null) {
                                        onRequestStudioPass { viewModel.setPhotoBackdropEnabled(true) }
                                    } else {
                                        viewModel.setPhotoBackdropEnabled(true)
                                    }
                                },
                                testTag = "toggle_photo_backdrop_button"
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Scene Selector Chips + 4-7-8 Breathing Overlay Toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = isBreathingActive,
                        onClick = { viewModel.toggleBreathingGuide() },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Air,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(
                                text = stringResource(R.string.label_breathing_478),
                                fontWeight = if (isBreathingActive) FontWeight.SemiBold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.88f),
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondary,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondary,
                            containerColor = Color.Black.copy(alpha = 0.56f),
                            labelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.90f)
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isBreathingActive,
                            borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
                            selectedBorderColor = MaterialTheme.colorScheme.secondary
                        ),
                        modifier = Modifier.testTag("visual_breathing_toggle")
                    )

                    VisualScene.entries.forEach { scene ->
                        val isSelected = scene == selectedScene
                        FilterChip(
                            selected = isSelected,
                            onClick = { viewModel.selectVisualScene(scene) },
                            label = {
                                Text(
                                    text = stringResource(scene.labelResId),
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.88f),
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                containerColor = Color.Black.copy(alpha = 0.52f),
                                labelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.88f)
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSelected,
                                borderColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                selectedBorderColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.testTag("visual_scene_${scene.name}")
                        )
                    }
                }

                // Photo Caption Bar (shows Next Photo button ONLY in Auto Mix where all 8 stunning photos rotate)
                AnimatedVisibility(
                    visible = effectiveShowPhotoBackdrop,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.Black.copy(alpha = 0.52f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = 12.dp,
                                    end = if (canCyclePhotos) 6.dp else 12.dp,
                                    top = if (canCyclePhotos) 5.dp else 8.dp,
                                    bottom = if (canCyclePhotos) 5.dp else 8.dp
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (canCyclePhotos) {
                                    "${currentBackdrop.title} • ${backdropIndex + 1}/${backdrops.size}"
                                } else {
                                    currentBackdrop.title
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.82f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (canCyclePhotos) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    onClick = { viewModel.cycleVisualBackdrop() },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                                    modifier = Modifier.testTag("cycle_backdrop_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = stringResource(R.string.visuals_next_photo),
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Center Stage: Live In-Halo 4-7-8 Breathing Guidance (only shown when Breathing is active)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = isBreathingActive,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    CenteredBreathingGuideOverlay(isPaused = isPaused)
                }
            }

            // Bottom Bedside Launch Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxBottomCardHeight),
                shape = RoundedCornerShape(26.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                )
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Linked Sleep Timer Banner
                    AnimatedVisibility(visible = timerSecondsLeft > 0) {
                        val m = timerSecondsLeft / 60
                        val s = timerSecondsLeft % 60
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val formattedTimer = String.format(Locale.US, "%02d:%02d", m, s)
                            Text(
                                text = stringResource(R.string.visuals_timer_banner, formattedTimer),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.tertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { viewModel.cancelSleepTimer() },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("visuals_cancel_timer_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.cd_cancel_sleep_timer),
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    // Primary Half-Asleep Action Row: Launch Bedside Sleep + Sleep Timer
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { viewModel.setSleepModeActive(true) },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .weight(1.22f)
                                .height(52.dp)
                                .testTag("visuals_sleep_mode_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bedtime,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.visuals_start_sleep_mode),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = { showTimerDialog = true },
                            shape = CircleShape,
                            border = BorderStroke(
                                1.dp,
                                if (timerSecondsLeft > 0) MaterialTheme.colorScheme.tertiary
                                else MaterialTheme.colorScheme.surfaceVariant
                            ),
                            modifier = Modifier
                                .weight(0.92f)
                                .height(52.dp)
                                .testTag("visuals_sleep_timer_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Timer,
                                contentDescription = null,
                                tint = if (timerSecondsLeft > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (timerSecondsLeft > 0) {
                                    String.format(Locale.US, "%02d:%02d", timerSecondsLeft / 60, timerSecondsLeft % 60)
                                } else {
                                    stringResource(R.string.label_timer_short)
                                },
                                color = if (timerSecondsLeft > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Compact Tuning Toggle + Quick Stop
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = { isTuningExpanded = !isTuningExpanded },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier.testTag("visuals_tune_toggle")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(
                                        R.string.visuals_tune_summary,
                                        (visualIntensity * 100).toInt(),
                                        (appearance.nightBrightness * 100).toInt()
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = if (isTuningExpanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                                    contentDescription = stringResource(
                                        if (isTuningExpanded) R.string.cd_collapse_sliders else R.string.cd_expand_sliders
                                    ),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        if (anyAudioActive) {
                            TextButton(
                                onClick = { viewModel.stopAllPlayback() },
                                modifier = Modifier.testTag("visuals_stop_audio_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Stop,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.action_stop), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            Text(
                                text = stringResource(R.string.visuals_idle_no_audio),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Expandable Effects Intensity, Brightness & Warm Eye-Care Sliders
                    AnimatedVisibility(
                        visible = isTuningExpanded,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.label_glow),
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.width(62.dp)
                                )
                                Slider(
                                    value = visualIntensity,
                                    onValueChange = { viewModel.setVisualIntensity(it) },
                                    valueRange = 0.15f..1.0f,
                                    modifier = Modifier.weight(1f),
                                    colors = SliderDefaults.colors(
                                        thumbColor = MaterialTheme.colorScheme.primary,
                                        activeTrackColor = MaterialTheme.colorScheme.primary
                                    )
                                )
                                Text(
                                    text = stringResource(R.string.label_percent, (visualIntensity * 100).toInt()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.BrightnessLow,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.label_bright),
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.width(62.dp)
                                )
                                Slider(
                                    value = appearance.nightBrightness,
                                    onValueChange = { viewModel.setNightBrightness(it) },
                                    valueRange = 0.15f..1.0f,
                                    modifier = Modifier.weight(1f),
                                    colors = SliderDefaults.colors(
                                        thumbColor = MaterialTheme.colorScheme.secondary,
                                        activeTrackColor = MaterialTheme.colorScheme.secondary
                                    )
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
                                    modifier = Modifier.width(62.dp)
                                )
                                Slider(
                                    value = appearance.warmEyeCareTint,
                                    onValueChange = { viewModel.setWarmEyeCareTint(it) },
                                    valueRange = 0.0f..MAX_WARM_EYE_CARE_TINT,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("visuals_warm_tint_slider"),
                                    colors = SliderDefaults.colors(
                                        thumbColor = MaterialTheme.colorScheme.tertiary,
                                        activeTrackColor = MaterialTheme.colorScheme.tertiary
                                    )
                                )
                                Text(
                                    text = stringResource(R.string.label_percent, (appearance.warmEyeCareTint / MAX_WARM_EYE_CARE_TINT * 100).toInt()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }

    if (showTimerDialog) {
        SleepTimerDialog(
            currentRemainingSeconds = timerSecondsLeft,
            onSetTimer = { mins -> viewModel.setSleepTimer(mins) },
            onCancelTimer = { viewModel.cancelSleepTimer() },
            onDismiss = { showTimerDialog = false },
            showSleepModeOption = true,
            onEnterSleepMode = { viewModel.setSleepModeActive(true) },
            isStudioPassActive = isStudioPassActive,
            onRequestStudioPass = onRequestStudioPass,
            onExtendTimer = { mins -> viewModel.extendSleepTimer(mins) },
            fadeOutSeconds = appearance.timerFadeOutSeconds
        )
    }
}

@Composable
private fun BackgroundModeOption(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f),
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f)
            )
        }
    }
}
