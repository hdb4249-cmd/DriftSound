package com.brgvlabs.driftsound.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.brgvlabs.driftsound.data.preferences.SleepAppearanceSettings

val LocalSleepAppearance = compositionLocalOf { SleepAppearanceSettings() }

fun computeWarmEyeCareAlpha(warmEyeCareTint: Float): Float {
    return (warmEyeCareTint * 0.28f).coerceIn(0f, 0.22f)
}

/**
 * Software night-dim scrim calibrated to complement hardware [android.view.WindowManager.LayoutParams.screenBrightness].
 * Hardware backlight handles 100% -> 55%; below 55%, a subtle extra scrim ramps smoothly up to 36%
 * so content stays legible even at 15% without harsh double-dimming.
 */
fun computeNightDimScrimAlpha(nightBrightness: Float): Float {
    return ((0.55f - nightBrightness) / 0.40f * 0.36f).coerceIn(0f, 0.36f)
}

/**
 * Rounded dialog container that blends the active Warm Eye-Care tint and night dimming into the
 * card surface with a restrained top wash so dialog text and buttons remain crisp at low brightness.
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
    val warmSurface = lerp(
        start = MaterialTheme.colorScheme.surface,
        stop = Color(0xFFFF7A00),
        fraction = (warmAlpha * 0.45f).coerceIn(0f, 0.12f)
    )
    val tintedContainer = lerp(
        start = warmSurface,
        stop = Color.Black,
        fraction = (dimAlpha * 0.65f).coerceIn(0f, 0.28f)
    )
    val warmOverlayAlpha = (warmAlpha * 0.32f).coerceIn(0f, 0.08f)
    val dimOverlayAlpha = (dimAlpha * 0.30f).coerceIn(0f, 0.12f)

    Card(
        modifier = modifier,
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = tintedContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = elevation)
    ) {
        Box {
            Box(modifier = Modifier.verticalScroll(rememberScrollState())) {
                content()
            }
            if (warmOverlayAlpha > 0.005f) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(Color(0xFFFF7A00).copy(alpha = warmOverlayAlpha))
                )
            }
            if (dimOverlayAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(Color.Black.copy(alpha = dimOverlayAlpha))
                )
            }
        }
    }
}
