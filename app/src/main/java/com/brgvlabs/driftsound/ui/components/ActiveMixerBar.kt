package com.brgvlabs.driftsound.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.brgvlabs.driftsound.R
import com.brgvlabs.driftsound.ads.StudioPassPolicy
import com.brgvlabs.driftsound.playback.ActiveSoundState
import java.util.Locale

@Composable
fun ActiveMixerBar(
    activeSounds: Map<String, ActiveSoundState>,
    timerSecondsLeft: Long,
    onStopAll: () -> Unit,
    onVolumeChange: (String, Float) -> Unit,
    onRemoveSound: (String) -> Unit,
    onOpenTimerDialog: () -> Unit,
    onSaveMixClicked: (String) -> Unit,
    isSynthPlaying: Boolean = false,
    synthLabel: String? = null,
    isPaused: Boolean = false,
    isTransientlyPaused: Boolean = false,
    onTogglePauseResume: (() -> Unit)? = null,
    isStudioPassActive: Boolean = false,
    savedMixCount: Int = 0,
    onRequestStudioPass: ((onUnlocked: () -> Unit) -> Unit)? = null,
    fadeOutSeconds: Int = 30,
    modifier: Modifier = Modifier
) {
    if (activeSounds.isEmpty() && !isSynthPlaying) return

    var isExpanded by remember { mutableStateOf(false) }
    var showSaveMixDialog by remember { mutableStateOf(false) }

    val totalActiveCount = activeSounds.size + if (isSynthPlaying) 1 else 0
    val defaultSynthLabel = stringResource(R.string.label_dsp_noise_synth)
    val summaryText = buildList {
        if (isSynthPlaying) add(synthLabel ?: defaultSynthLabel)
        addAll(activeSounds.values.map { it.sound.displayName })
    }.joinToString(", ")

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(12.dp)
            .testTag("active_mixer_bar"),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.96f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            // Header Row: Active Count & Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = activeSounds.isNotEmpty()) { isExpanded = !isExpanded }
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "$totalActiveCount",
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                activeSounds.isNotEmpty() && isSynthPlaying ->
                                    stringResource(R.string.mixer_bar_active_with_synth_title, activeSounds.size)
                                activeSounds.isNotEmpty() ->
                                    stringResource(R.string.mixer_bar_active_title, activeSounds.size)
                                else ->
                                    stringResource(R.string.mixer_bar_synth_playing)
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                isTransientlyPaused -> stringResource(R.string.label_paused_focus)
                                isPaused -> stringResource(R.string.label_paused_user)
                                else -> summaryText
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isPaused) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Sleep Timer Pill
                    IconButton(
                        onClick = onOpenTimerDialog,
                        modifier = Modifier.testTag("timer_pill_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = stringResource(R.string.label_sleep_timer),
                            tint = if (timerSecondsLeft > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (onTogglePauseResume != null) {
                        IconButton(
                            onClick = onTogglePauseResume,
                            modifier = Modifier.testTag("pause_resume_button")
                        ) {
                            Icon(
                                imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = stringResource(
                                    if (isPaused) R.string.action_resume else R.string.action_pause
                                ),
                                tint = if (isPaused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // Expand/Collapse Toggle (when mixer sounds are active)
                    if (activeSounds.isNotEmpty()) {
                        IconButton(onClick = { isExpanded = !isExpanded }) {
                            Icon(
                                imageVector = if (isExpanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                                contentDescription = stringResource(
                                    if (isExpanded) R.string.mixer_bar_collapse else R.string.mixer_bar_expand
                                ),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // Stop All Button
                    IconButton(
                        onClick = onStopAll,
                        modifier = Modifier.testTag("stop_all_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = stringResource(R.string.action_stop_all),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // Sleep Timer Banner if running
            if (timerSecondsLeft > 0) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val formattedTimer = formatTimer(timerSecondsLeft)
                    val timerLabel = if (timerSecondsLeft in 1..fadeOutSeconds.coerceIn(15, 120).toLong()) {
                        stringResource(R.string.mixer_bar_timer_remaining_fading, formattedTimer)
                    } else {
                        stringResource(R.string.mixer_bar_timer_remaining, formattedTimer)
                    }
                    Text(
                        text = timerLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Expanded Individual Sliders
            AnimatedVisibility(visible = isExpanded && activeSounds.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(top = 12.dp)
                ) {
                    activeSounds.values.forEach { activeState ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = activeState.sound.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1.2f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Slider(
                                value = activeState.volume,
                                onValueChange = { onVolumeChange(activeState.sound.id, it) },
                                valueRange = 0.0f..1.0f,
                                modifier = Modifier.weight(2f)
                            )

                            IconButton(
                                onClick = { onRemoveSound(activeState.sound.id) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.mixer_bar_remove_sound),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        val isSaveLocked = !StudioPassPolicy.canSaveAdditionalSlot(savedMixCount, isStudioPassActive)
                        Button(
                            onClick = {
                                if (isSaveLocked && onRequestStudioPass != null) {
                                    onRequestStudioPass { showSaveMixDialog = true }
                                } else {
                                    showSaveMixDialog = true
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = if (isSaveLocked) Icons.Default.Lock else Icons.Default.Save,
                                contentDescription = if (isSaveLocked) stringResource(R.string.cd_studio_pass_locked) else null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_save_sound_mix))
                        }
                    }
                }
            }
        }
    }

    if (showSaveMixDialog) {
        var mixNameText by remember { mutableStateOf("") }
        Dialog(onDismissRequest = { showSaveMixDialog = false }) {
            EyeCareDialogCard(
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.dialog_save_preset_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (isSynthPlaying) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.dialog_save_mix_synth_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = mixNameText,
                        onValueChange = { mixNameText = it },
                        label = { Text(stringResource(R.string.dialog_save_preset_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("mix_name_input")
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showSaveMixDialog = false }) {
                            Text(stringResource(R.string.action_cancel))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            enabled = mixNameText.isNotBlank(),
                            onClick = {
                                if (mixNameText.isNotBlank()) {
                                    onSaveMixClicked(mixNameText.trim())
                                    showSaveMixDialog = false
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
}

private fun formatTimer(totalSeconds: Long): String {
    val mins = totalSeconds / 60
    val secs = totalSeconds % 60
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}
