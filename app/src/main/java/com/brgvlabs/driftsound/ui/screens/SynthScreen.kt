package com.brgvlabs.driftsound.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.annotation.StringRes
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.brgvlabs.driftsound.R
import com.brgvlabs.driftsound.ads.StudioPassPolicy
import com.brgvlabs.driftsound.data.model.SynthPreset
import com.brgvlabs.driftsound.dsp.DspNoiseProcessor
import com.brgvlabs.driftsound.dsp.SynthNoiseColor
import com.brgvlabs.driftsound.ui.components.EyeCareDialogCard
import com.brgvlabs.driftsound.ui.components.MiniWaveformBadge
import com.brgvlabs.driftsound.ui.components.SleepTimerDialog
import com.brgvlabs.driftsound.ui.viewmodel.SoundViewModel
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

private data class BuiltInSleepProfile(
    @param:StringRes val titleRes: Int,
    val color: SynthNoiseColor,
    val hpfHz: Float,
    val lpfHz: Float
)

@Composable
fun SynthScreen(
    viewModel: SoundViewModel,
    onRequestStudioPass: ((onUnlocked: () -> Unit) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val synthState by viewModel.synthState.collectAsStateWithLifecycle()
    val savedPresets by viewModel.synthPresets.collectAsStateWithLifecycle()
    val timerSecondsLeft by viewModel.timerRemainingSeconds.collectAsStateWithLifecycle()
    val isPaused by viewModel.isPaused.collectAsStateWithLifecycle()
    val isStudioPassActive by viewModel.isStudioPassActive.collectAsStateWithLifecycle()
    val appearance by viewModel.appearanceSettings.collectAsStateWithLifecycle()

    var showSaveDialog by remember { mutableStateOf(false) }
    var showTimerDialog by remember { mutableStateOf(false) }
    var pendingDeletePreset by remember { mutableStateOf<SynthPreset?>(null) }

    val builtInProfiles = remember {
        listOf(
            BuiltInSleepProfile(R.string.synth_profile_deep_sub, SynthNoiseColor.BROWN, 25f, 420f),
            BuiltInSleepProfile(R.string.synth_profile_cozy_rumble, SynthNoiseColor.BROWN, 35f, 750f),
            BuiltInSleepProfile(R.string.synth_profile_rain_hiss, SynthNoiseColor.PINK, 320f, 4200f),
            BuiltInSleepProfile(R.string.synth_profile_tinnitus_mask, SynthNoiseColor.PINK, 450f, 9200f),
            BuiltInSleepProfile(R.string.synth_profile_soft_fan, SynthNoiseColor.WHITE, 80f, 1800f),
            BuiltInSleepProfile(R.string.synth_profile_full_spectrum, SynthNoiseColor.WHITE, 20f, 16000f)
        )
    }

    val accentColor = when (synthState.noiseColor) {
        SynthNoiseColor.WHITE -> MaterialTheme.colorScheme.primary
        SynthNoiseColor.PINK -> MaterialTheme.colorScheme.tertiary
        SynthNoiseColor.BROWN -> Color(0xFFF59E0B)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header + Primary Play/Stop Pill
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.label_dsp_noise_synth),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "${synthState.noiseColor.label} • ${formatFreq(synthState.highPassHz)} – ${formatFreq(synthState.lowPassHz)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (synthState.isPlaying) {
                                Spacer(modifier = Modifier.width(8.dp))
                                MiniWaveformBadge(color = accentColor, isPaused = isPaused)
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { showTimerDialog = true },
                            modifier = Modifier.testTag("synth_timer_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Timer,
                                contentDescription = stringResource(R.string.label_sleep_timer),
                                tint = if (timerSecondsLeft > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Button(
                            onClick = { viewModel.toggleSynthPlayback() },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (synthState.isPlaying) MaterialTheme.colorScheme.secondary else accentColor,
                                contentColor = Color.Black
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("synth_play_button")
                        ) {
                            Icon(
                                imageVector = if (synthState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(if (synthState.isPlaying) R.string.action_stop else R.string.action_play),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Live Frequency Response Curve Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.GraphicEq,
                                    contentDescription = null,
                                    tint = accentColor,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.synth_filter_curve_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            if (timerSecondsLeft > 0) {
                                val m = timerSecondsLeft / 60
                                val s = timerSecondsLeft % 60
                                Text(
                                    text = String.format(Locale.US, "%02d:%02d", m, s),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        FrequencyResponseCanvas(
                            hpfHz = synthState.highPassHz,
                            lpfHz = synthState.lowPassHz,
                            isPlaying = synthState.isPlaying,
                            accentColor = accentColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(155.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.background.copy(alpha = 0.7f))
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            listOf("20 Hz", "100 Hz", "500 Hz", "2 kHz", "8 kHz", "16 kHz").forEach { tick ->
                                Text(
                                    text = tick,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                )
                            }
                        }
                    }
                }
            }

            // Noise Color Selector (White, Pink, Brown)
            item {
                Text(
                    text = stringResource(R.string.synth_noise_color_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SynthNoiseColor.entries.forEach { colorOption ->
                        val isSelected = synthState.noiseColor == colorOption
                        val optionColor = when (colorOption) {
                            SynthNoiseColor.WHITE -> MaterialTheme.colorScheme.primary
                            SynthNoiseColor.PINK -> MaterialTheme.colorScheme.tertiary
                            SynthNoiseColor.BROWN -> Color(0xFFF59E0B)
                        }
                        Card(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { viewModel.setSynthNoiseColor(colorOption) }
                                .testTag("synth_color_${colorOption.name}"),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) optionColor else MaterialTheme.colorScheme.surfaceVariant
                            ),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) optionColor.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp, horizontal = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = colorOption.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) optionColor else MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = colorOption.slopeDescription,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // High-Pass, Low-Pass & Volume Controls Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // High-Pass Filter Slider (20 Hz - 2000 Hz)
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = stringResource(R.string.synth_hpf_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = stringResource(R.string.synth_hpf_subtitle),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = accentColor.copy(alpha = 0.18f)
                                ) {
                                    Text(
                                        text = formatFreq(synthState.highPassHz),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = accentColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            Slider(
                                value = hzToLogPos(synthState.highPassHz, 20f, 2000f),
                                onValueChange = { pos ->
                                    viewModel.setSynthHighPassHz(logPosToHz(pos, 20f, 2000f))
                                },
                                onValueChangeFinished = {
                                    viewModel.commitSynthNotificationUpdate()
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = accentColor,
                                    activeTrackColor = accentColor
                                ),
                                modifier = Modifier.testTag("synth_hpf_slider")
                            )
                        }

                        // Low-Pass Filter Slider (200 Hz - 16000 Hz)
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = stringResource(R.string.synth_lpf_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = stringResource(R.string.synth_lpf_subtitle),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = accentColor.copy(alpha = 0.18f)
                                ) {
                                    Text(
                                        text = formatFreq(synthState.lowPassHz),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = accentColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            Slider(
                                value = hzToLogPos(synthState.lowPassHz, 200f, 16000f),
                                onValueChange = { pos ->
                                    viewModel.setSynthLowPassHz(logPosToHz(pos, 200f, 16000f))
                                },
                                onValueChangeFinished = {
                                    viewModel.commitSynthNotificationUpdate()
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = accentColor,
                                    activeTrackColor = accentColor
                                ),
                                modifier = Modifier.testTag("synth_lpf_slider")
                            )
                        }

                        // Output Volume Slider
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = stringResource(R.string.cd_synth_volume),
                                tint = accentColor,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Slider(
                                value = synthState.volume,
                                onValueChange = { viewModel.setSynthVolume(it) },
                                valueRange = 0f..1f,
                                colors = SliderDefaults.colors(
                                    thumbColor = accentColor,
                                    activeTrackColor = accentColor
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("synth_volume_slider")
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.label_percent, (synthState.volume * 100).toInt()),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.synth_wave_lfo_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.synth_wave_lfo_subtitle),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            androidx.compose.material3.Switch(
                                checked = synthState.waveLfoEnabled,
                                onCheckedChange = { viewModel.setSynthWaveLfoEnabled(it) },
                                modifier = Modifier.testTag("synth_wave_lfo_switch")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            val isSaveLocked = !StudioPassPolicy.canSaveAdditionalSlot(savedPresets.size, isStudioPassActive)
                            Button(
                                onClick = {
                                    if (isSaveLocked && onRequestStudioPass != null) {
                                        onRequestStudioPass { showSaveDialog = true }
                                    } else {
                                        showSaveDialog = true
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("save_synth_preset_button")
                            ) {
                                Icon(
                                    imageVector = if (isSaveLocked) Icons.Default.Lock else Icons.Default.BookmarkAdd,
                                    contentDescription = if (isSaveLocked) stringResource(R.string.cd_studio_pass_locked) else null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.synth_save_preset_button))
                            }
                        }
                    }
                }
            }

            // Sleep Frequency Quick Profiles
            item {
                Text(
                    text = stringResource(R.string.synth_profiles_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    builtInProfiles.forEach { profile ->
                        val profileTitle = stringResource(profile.titleRes)
                        AssistChip(
                            onClick = {
                                viewModel.applySynthFrequencyProfile(
                                    color = profile.color,
                                    hpfHz = profile.hpfHz,
                                    lpfHz = profile.lpfHz,
                                    autoStart = true
                                )
                            },
                            label = { Text(profileTitle) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = accentColor
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.surface
                            )
                        )
                    }
                }
            }

            // Saved Custom Synth Presets
            if (savedPresets.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.synth_saved_presets_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                items(savedPresets, key = { it.id }) { preset ->
                    SavedSynthPresetCard(
                        preset = preset,
                        onApply = { viewModel.applyCustomSynthPreset(preset) },
                        onDelete = { pendingDeletePreset = preset }
                    )
                }
            }
        }
    }

    pendingDeletePreset?.let { presetToDelete ->
        Dialog(onDismissRequest = { pendingDeletePreset = null }) {
            EyeCareDialogCard(shape = RoundedCornerShape(20.dp)) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = stringResource(R.string.dialog_delete_synth_preset_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.dialog_delete_synth_preset_body, presetToDelete.name),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { pendingDeletePreset = null }) {
                            Text(stringResource(R.string.action_cancel))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                viewModel.deleteCustomSynthPreset(presetToDelete.id)
                                pendingDeletePreset = null
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Text(stringResource(R.string.action_delete))
                        }
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        var presetName by remember { mutableStateOf("") }
        Dialog(onDismissRequest = { showSaveDialog = false }) {
            EyeCareDialogCard(
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.synth_dialog_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${synthState.noiseColor.label} • ${formatFreq(synthState.highPassHz)} – ${formatFreq(synthState.lowPassHz)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = presetName,
                        onValueChange = { presetName = it },
                        label = { Text(stringResource(R.string.synth_dialog_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showSaveDialog = false }) {
                            Text(stringResource(R.string.action_cancel))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            enabled = presetName.isNotBlank(),
                            onClick = {
                                if (presetName.isNotBlank()) {
                                    viewModel.saveCustomSynthPreset(presetName)
                                    showSaveDialog = false
                                }
                            }
                        ) {
                            Text(stringResource(R.string.action_save))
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
private fun FrequencyResponseCanvas(
    hpfHz: Float,
    lpfHz: Float,
    isPlaying: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    var animTime by remember { mutableFloatStateOf(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val curvePath = remember { Path() }
    val fillPath = remember { Path() }
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f) }

    LaunchedEffect(isPlaying, lifecycleOwner) {
        if (!isPlaying) return@LaunchedEffect
        var accumulatedSec = 0f
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastNanos = -1L
            while (true) {
                withFrameNanos { nanos ->
                    if (lastNanos >= 0L) {
                        accumulatedSec += ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.25f)
                        animTime = accumulatedSec
                    }
                    lastNanos = nanos
                }
                delay(33L)
            }
        }
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val minFreq = 20.0
        val maxFreq = 16000.0
        val minDb = -36.0
        val maxDb = 6.0

        // Horizontal dB reference lines (-24 dB, -12 dB, 0 dB)
        listOf(0.0, -12.0, -24.0).forEach { db ->
            val y = (((maxDb - db) / (maxDb - minDb)) * h).toFloat()
            drawLine(
                color = Color.White.copy(alpha = if (db == 0.0) 0.16f else 0.08f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1.2f
            )
        }

        curvePath.reset()
        fillPath.reset()
        val steps = 110

        for (i in 0..steps) {
            val frac = i.toDouble() / steps.toDouble()
            val freq = minFreq * (maxFreq / minFreq).pow(frac)
            val baseDb = DspNoiseProcessor.combinedMagnitudeDb(freq, hpfHz.toDouble(), lpfHz.toDouble())
            val shimmer = if (isPlaying) {
                sin(animTime * 4.5f + i * 0.45f) * 0.7f
            } else 0f
            val db = (baseDb + shimmer).coerceIn(minDb, maxDb)

            val x = (frac * w).toFloat()
            val y = (((maxDb - db) / (maxDb - minDb)) * h).toFloat()

            if (i == 0) {
                curvePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
            } else {
                curvePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(w, h)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    accentColor.copy(alpha = if (isPlaying) 0.42f else 0.28f),
                    accentColor.copy(alpha = 0.03f)
                )
            )
        )

        drawPath(
            path = curvePath,
            color = accentColor,
            style = Stroke(width = 3.5f, cap = StrokeCap.Round)
        )

        // Cutoff frequency dashed marker lines
        val hpfX = ((ln(hpfHz.toDouble().coerceIn(minFreq, maxFreq) / minFreq) / ln(maxFreq / minFreq)) * w).toFloat()
        val lpfX = ((ln(lpfHz.toDouble().coerceIn(minFreq, maxFreq) / minFreq) / ln(maxFreq / minFreq)) * w).toFloat()

        drawLine(
            color = Color.White.copy(alpha = 0.65f),
            start = Offset(hpfX, 0f),
            end = Offset(hpfX, h),
            strokeWidth = 2f,
            pathEffect = dashEffect
        )
        drawLine(
            color = Color.White.copy(alpha = 0.65f),
            start = Offset(lpfX, 0f),
            end = Offset(lpfX, h),
            strokeWidth = 2f,
            pathEffect = dashEffect
        )
    }
}

@Composable
private fun SavedSynthPresetCard(
    preset: SynthPreset,
    onApply: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = preset.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${preset.noiseColor.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase(Locale.ROOT) }} • ${formatFreq(preset.highPassHz)} – ${formatFreq(preset.lowPassHz)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.action_delete_preset),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
                Button(
                    onClick = onApply,
                    shape = CircleShape
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.action_play))
                }
            }
        }
    }
}

private fun hzToLogPos(hz: Float, minHz: Float, maxHz: Float): Float {
    if (!hz.isFinite()) return 0f
    val clamped = hz.coerceIn(minHz, maxHz)
    return (ln(clamped / minHz) / ln(maxHz / minHz)).coerceIn(0f, 1f)
}

private fun logPosToHz(pos: Float, minHz: Float, maxHz: Float): Float {
    if (!pos.isFinite()) return minHz
    val clamped = pos.coerceIn(0f, 1f)
    return minHz * (maxHz / minHz).pow(clamped)
}

private fun formatFreq(hz: Float): String {
    return if (hz >= 1000f) {
        String.format(Locale.US, "%.1f kHz", hz / 1000f)
    } else {
        "${hz.toInt()} Hz"
    }
}
