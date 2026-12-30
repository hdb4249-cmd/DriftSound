package com.brgvlabs.driftsound.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.brgvlabs.driftsound.R
import com.brgvlabs.driftsound.ads.StudioPassPolicy

@Composable
fun SleepTimerDialog(
    currentRemainingSeconds: Long,
    onSetTimer: (Int) -> Unit,
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit,
    showSleepModeOption: Boolean = false,
    onEnterSleepMode: (() -> Unit)? = null,
    isStudioPassActive: Boolean = false,
    onRequestStudioPass: ((onUnlocked: () -> Unit) -> Unit)? = null,
    onExtendTimer: ((Int) -> Unit)? = null,
    fadeOutSeconds: Int = 30
) {
    var startOledSleepModeWithTimer by remember { mutableStateOf(showSleepModeOption) }

    Dialog(onDismissRequest = onDismiss) {
        EyeCareDialogCard(
            shape = RoundedCornerShape(24.dp),
            elevation = 10.dp
        ) {
            Column(
                modifier = Modifier
                    .padding(24.dp)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.label_sleep_timer),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(8.dp))

                val fadeLabel = when (fadeOutSeconds.coerceIn(15, 120)) {
                    60 -> "1 minute"
                    120 -> "2 minutes"
                    else -> "${fadeOutSeconds.coerceIn(15, 120)} seconds"
                }
                Text(
                    text = stringResource(R.string.sleep_timer_description, fadeLabel),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                if (showSleepModeOption && onEnterSleepMode != null) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bedtime,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.sleep_timer_start_oled),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.sleep_timer_auto_end_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = startOledSleepModeWithTimer,
                            onCheckedChange = { startOledSleepModeWithTimer = it },
                            modifier = Modifier.testTag("timer_auto_sleep_mode_switch")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                val presetMinutes = StudioPassPolicy.ALL_SLEEP_TIMER_MINUTES

                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    presetMinutes.chunked(2).forEach { rowMinutes ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            rowMinutes.forEach { min ->
                                val isLocked = StudioPassPolicy.isSleepTimerLocked(min, isStudioPassActive)
                                val label = if (min >= 120 && min % 60 == 0) {
                                    pluralStringResource(R.plurals.sleep_timer_preset_hours, min / 60, min / 60)
                                } else {
                                    pluralStringResource(R.plurals.sleep_timer_preset_minutes, min, min)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val applyTimer = {
                                            onSetTimer(min)
                                            if (showSleepModeOption && startOledSleepModeWithTimer) {
                                                onEnterSleepMode?.invoke()
                                            }
                                            onDismiss()
                                        }
                                        if (isLocked && onRequestStudioPass != null) {
                                            onRequestStudioPass(applyTimer)
                                        } else {
                                            applyTimer()
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("timer_option_$min"),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text(text = label, maxLines = 1)
                                    if (isLocked) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Icon(
                                            imageVector = Icons.Default.Lock,
                                            contentDescription = stringResource(R.string.cd_studio_pass_locked),
                                            tint = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                            if (rowMinutes.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                if (currentRemainingSeconds > 0 && onExtendTimer != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = { onExtendTimer(15) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .testTag("timer_extend_15m_button")
                    ) {
                        Text(stringResource(R.string.sleep_timer_extend_15m))
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (currentRemainingSeconds > 0) {
                        TextButton(
                            onClick = {
                                onCancelTimer()
                                onDismiss()
                            }
                        ) {
                            Text(stringResource(R.string.sleep_timer_cancel), color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    Button(onClick = onDismiss) {
                        Text(stringResource(R.string.action_close))
                    }
                }
            }
        }
    }
}
