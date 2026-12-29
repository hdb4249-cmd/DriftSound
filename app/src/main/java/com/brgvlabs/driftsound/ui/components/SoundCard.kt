package com.brgvlabs.driftsound.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsRailway
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Forest
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.brgvlabs.driftsound.R
import com.brgvlabs.driftsound.data.model.SoundEntity

@Composable
fun SoundCard(
    sound: SoundEntity,
    isPlaying: Boolean,
    isPaused: Boolean = false,
    isLoading: Boolean = false,
    currentVolume: Float,
    onTogglePlay: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onVolumeChange: (Float) -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var showAttributionDialog by remember { mutableStateOf(false) }
    val attributionCredit = sound.attributionText?.takeIf { sound.attributionRequired && it.isNotBlank() }

    val cardScale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "card_bounce_scale"
    )

    val badgeScale by animateFloatAsState(
        targetValue = if (isPlaying && !isPaused) 1.10f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "badge_bounce_scale"
    )

    Card(
        onClick = { if (!isLoading) onTogglePlay() },
        enabled = !isLoading,
        interactionSource = interactionSource,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = cardScale
                scaleY = cardScale
            }
            .testTag("sound_card_${sound.id}"),
        shape = RoundedCornerShape(24.dp),
        border = if (isPlaying) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f))
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
        },
        colors = CardDefaults.cardColors(
            containerColor = if (isPlaying) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
            } else {
                MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
            },
            disabledContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isPlaying) 4.dp else 1.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp)
            ) {
                // Top Row: Sound Icon on left, Favorite & Play/Remove on right
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .graphicsLayer {
                                scaleX = badgeScale
                                scaleY = badgeScale
                            }
                            .clip(CircleShape)
                            .background(
                                if (isPlaying) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = getIconForName(sound.iconName, sound.category),
                            contentDescription = null,
                            tint = if (isPlaying) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onToggleFavorite,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("fav_button_${sound.id}")
                        ) {
                            Icon(
                                imageVector = if (sound.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = stringResource(
                                    if (sound.isFavorite) R.string.cd_remove_favorite else R.string.cd_add_favorite
                                ),
                                tint = if (sound.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(2.dp))

                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isPlaying) MaterialTheme.colorScheme.secondary
                                    else MaterialTheme.colorScheme.primary
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Close else Icons.Default.PlayArrow,
                                    contentDescription = stringResource(
                                        if (isPlaying) R.string.cd_remove_from_mix else R.string.action_play
                                    ),
                                    tint = if (isPlaying) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Title with fixed 2-line slot so grid rows align without height jitter
                Text(
                    text = sound.displayName,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        lineHeight = 20.sp
                    ),
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(4.dp))

                val context = LocalContext.current
                val qualityBadge = remember(context, sound.source, sound.license) {
                    formatSoundQualityBadge(context, sound.source, sound.license)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!sound.localFilePath.isNullOrBlank()) {
                            Icon(
                                imageVector = Icons.Default.OfflinePin,
                                contentDescription = stringResource(R.string.cd_offline_ready),
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier
                                    .size(13.dp)
                                    .padding(end = 3.dp)
                            )
                        }
                        Text(
                            text = "${sound.category} • $qualityBadge",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isPlaying) {
                        Spacer(modifier = Modifier.width(6.dp))
                        MiniWaveformBadge(
                            color = MaterialTheme.colorScheme.primary,
                            isPaused = isPaused
                        )
                    }
                }

                if (attributionCredit != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = attributionCredit,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { showAttributionDialog = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("credit_info_button_${sound.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = stringResource(R.string.cd_track_credits, sound.displayName),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Slim non-jumping bottom level bar while active (adjust full slider in Active Mix / Mixer tab)
            if (isPlaying) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(currentVolume.coerceIn(0f, 1f))
                            .height(3.dp)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }
        }
    }

    if (showAttributionDialog && attributionCredit != null) {
        Dialog(onDismissRequest = { showAttributionDialog = false }) {
            EyeCareDialogCard(shape = RoundedCornerShape(20.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    Text(
                        text = stringResource(R.string.dialog_track_credits_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = sound.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = sound.license,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = attributionCredit,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showAttributionDialog = false }) {
                            Text(stringResource(R.string.action_close))
                        }
                    }
                }
            }
        }
    }
}

private fun formatSoundQualityBadge(
    context: android.content.Context,
    source: String,
    license: String
): String {
    val clean = license.trim()
    return when {
        clean.startsWith("Full Track •", ignoreCase = true) ->
            clean.substringAfter("•").trim().ifEmpty { context.getString(R.string.badge_full_track) }
        clean.startsWith("Field Recording •", ignoreCase = true) ->
            clean.substringAfter("•").trim().ifEmpty { context.getString(R.string.badge_field_audio) }
        clean.startsWith("24/7 Live", ignoreCase = true) -> context.getString(R.string.badge_live_247)
        clean.contains("32s Loop", ignoreCase = true) -> context.getString(R.string.badge_stereo_loop)
        source == "generated" -> context.getString(R.string.badge_stereo_loop)
        source == "radiobrowser" -> context.getString(R.string.badge_live_247)
        source == "archive" || source == "openverse" -> context.getString(R.string.badge_full_track)
        source == "wikimedia" -> context.getString(R.string.badge_field_audio)
        else -> context.getString(R.string.badge_soothing)
    }
}

private fun getIconForName(iconName: String, category: String): ImageVector {
    return when {
        iconName == "spa" -> Icons.Default.Spa
        iconName == "pets" -> Icons.Default.Pets
        iconName == "flight" -> Icons.Default.Flight
        iconName == "album" -> Icons.Default.Album
        iconName == "headphones" || category.equals("Binaural", ignoreCase = true) -> Icons.Default.Headphones
        iconName == "water" || category.equals("Water", ignoreCase = true) -> Icons.Default.Waves
        category.equals("Instrumental", ignoreCase = true) ||
            category.equals("Sleep Music", ignoreCase = true) ||
            iconName == "music_note" -> Icons.Default.MusicNote
        category.equals("Live Radio", ignoreCase = true) || iconName == "radio" -> Icons.Default.Radio
        category.equals("Rain", ignoreCase = true) || iconName == "water_drop" -> Icons.Default.WaterDrop
        category.equals("Ocean", ignoreCase = true) || iconName == "waves" -> Icons.Default.Waves
        category.equals("Thunder", ignoreCase = true) || iconName == "thunderstorm" -> Icons.Default.Thunderstorm
        category.equals("Forest", ignoreCase = true) || iconName == "forest" -> Icons.Default.Forest
        category.equals("Campfire", ignoreCase = true) || iconName == "local_fire_department" -> Icons.Default.LocalFireDepartment
        category.equals("City Ambience", ignoreCase = true) || iconName == "apartment" -> Icons.Default.Apartment
        category.equals("Train", ignoreCase = true) || iconName == "directions_railway" -> Icons.Default.DirectionsRailway
        category.equals("Fan", ignoreCase = true) || iconName == "mode_fan" -> Icons.Default.Air
        iconName == "blur_on" -> Icons.Default.BlurOn
        category.contains("Noise", ignoreCase = true) -> Icons.Default.GraphicEq
        category.equals("Night Crickets", ignoreCase = true) -> Icons.Default.NightsStay
        else -> Icons.Default.Equalizer
    }
}
