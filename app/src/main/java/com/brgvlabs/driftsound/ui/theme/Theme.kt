package com.brgvlabs.driftsound.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DriftSoundOledColorScheme = darkColorScheme(
  primary = ImmersiveLavenderPrimary,
  onPrimary = ImmersiveDeepPurpleOnPrimary,
  primaryContainer = ImmersiveContainerPrimary,
  onPrimaryContainer = Color.White,
  secondary = ImmersiveTealSecondary,
  onSecondary = Color(0xFF05201E),
  secondaryContainer = OledSurfaceVariant,
  onSecondaryContainer = Color.White,
  tertiary = ImmersiveGoldTertiary,
  background = OledPureBlack,
  onBackground = OnImmersiveText,
  surface = OledSurface,
  onSurface = OnImmersiveText,
  surfaceVariant = OledSurfaceVariant,
  onSurfaceVariant = OnImmersiveSubtext,
  error = ImmersiveError,
  onError = OnImmersiveError,
  errorContainer = ImmersiveErrorContainer,
  onErrorContainer = OnImmersiveErrorContainer,
  outline = OledBorderSubtle
)

private val DriftSoundMidnightColorScheme = darkColorScheme(
  primary = ImmersiveLavenderPrimary,
  onPrimary = ImmersiveDeepPurpleOnPrimary,
  primaryContainer = ImmersiveContainerPrimary,
  onPrimaryContainer = Color.White,
  secondary = ImmersiveTealSecondary,
  onSecondary = Color(0xFF05201E),
  secondaryContainer = ImmersiveSurfaceVariant,
  onSecondaryContainer = Color.White,
  tertiary = ImmersiveGoldTertiary,
  background = ImmersiveBackground,
  onBackground = OnImmersiveText,
  surface = ImmersiveSurface,
  onSurface = OnImmersiveText,
  surfaceVariant = ImmersiveSurfaceVariant,
  onSurfaceVariant = OnImmersiveSubtext,
  error = ImmersiveError,
  onError = OnImmersiveError,
  errorContainer = ImmersiveErrorContainer,
  onErrorContainer = OnImmersiveErrorContainer,
  outline = Color(0xFF2E3044)
)

@Composable
fun DriftSoundTheme(
  oledPureBlack: Boolean = true,
  content: @Composable () -> Unit,
) {
  val colorScheme = if (oledPureBlack) {
    DriftSoundOledColorScheme
  } else {
    DriftSoundMidnightColorScheme
  }

  MaterialTheme(colorScheme = colorScheme, typography = Typography, content = content)
}
