package com.brgvlabs.driftsound.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Brightness4
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.brgvlabs.driftsound.R
import com.brgvlabs.driftsound.ads.StudioPassPolicy
import com.brgvlabs.driftsound.data.preferences.MAX_WARM_EYE_CARE_TINT
import com.brgvlabs.driftsound.data.preferences.SleepAppearanceSettings
import com.brgvlabs.driftsound.data.preferences.SleepGradientTheme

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
    onDismiss: () -> Unit,
    isStudioPassActive: Boolean = false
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
                            contentDescription = null,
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
                        val isLocked = StudioPassPolicy.isThemeLocked(theme, isStudioPassActive)
                        FilterChip(
                            selected = theme == appearance.gradientTheme,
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
                            } else null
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
                            stringResource(R.string.label_percent, (appearance.warmEyeCareTint / MAX_WARM_EYE_CARE_TINT * 100).toInt()),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    Slider(
                        value = appearance.warmEyeCareTint,
                        onValueChange = onWarmEyeCareChange,
                        valueRange = 0.0f..MAX_WARM_EYE_CARE_TINT,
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
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.night_dialog_enter_sleep_mode))
                }
            }
        }
    }
}
