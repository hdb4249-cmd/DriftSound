package com.brgvlabs.driftsound.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
  outline = Color(0xFF2E3044)
)

private val DriftSoundLightColorScheme = lightColorScheme(
  primary = Color(0xFF4F46E5),
  onPrimary = Color.White,
  primaryContainer = Color(0xFFE0E7FF),
  secondary = Color(0xFF0D9488),
  onSecondary = Color.White,
  tertiary = Color(0xFFD97706),
  background = Color(0xFFF8FAFC),
  onBackground = Color(0xFF0F172A),
  surface = Color.White,
  onSurface = Color(0xFF0F172A),
  surfaceVariant = Color(0xFFF1F5F9),
  onSurfaceVariant = Color(0xFF475569)
)

@Composable
fun DriftSoundTheme(
  darkTheme: Boolean = true,
  oledPureBlack: Boolean = true,
  content: @Composable () -> Unit,
) {
  val colorScheme = when {
    !darkTheme -> DriftSoundLightColorScheme
    oledPureBlack -> DriftSoundOledColorScheme
    else -> DriftSoundMidnightColorScheme
  }

  MaterialTheme(colorScheme = colorScheme, typography = Typography, content = content)
}
