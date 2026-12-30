package com.brgvlabs.driftsound.ui.screens

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Brightness4
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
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
import androidx.annotation.StringRes
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brgvlabs.driftsound.R
import com.brgvlabs.driftsound.ads.StudioPassPolicy
import com.brgvlabs.driftsound.data.repository.SleepAudioQualityFilter
import com.brgvlabs.driftsound.ui.components.ActiveMixerBar
import com.brgvlabs.driftsound.ui.components.AmbientVisualizerCanvas
import com.brgvlabs.driftsound.ui.components.CategoryChipRow
import com.brgvlabs.driftsound.ui.components.CrescentMoonEmblem
import com.brgvlabs.driftsound.ui.components.SleepTimerDialog
import com.brgvlabs.driftsound.ui.components.SoundCard
import com.brgvlabs.driftsound.ui.components.VisualScene
import com.brgvlabs.driftsound.ui.viewmodel.SoundViewModel

private data class QuickBedtimePreset(
    @param:StringRes val titleRes: Int,
    val tracks: List<Pair<String, Float>>
)

@Composable
fun HomeScreen(
    viewModel: SoundViewModel,
    onOpenVisuals: () -> Unit,
    onOpenNightDisplay: () -> Unit,
    onOpenStats: () -> Unit = {},
    onRequestStudioPass: ((onUnlocked: () -> Unit) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val categories = viewModel.allCategories
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedTags by viewModel.selectedTags.collectAsStateWithLifecycle()
    val filteredSounds by viewModel.filteredSounds.collectAsStateWithLifecycle()
    val remoteSearchResultCount by viewModel.remoteSearchResultCount.collectAsStateWithLifecycle()
    val activeMix by viewModel.activeMix.collectAsStateWithLifecycle()
    val isPaused by viewModel.isPaused.collectAsStateWithLifecycle()
    val isTransientlyPaused by viewModel.isTransientlyPaused.collectAsStateWithLifecycle()
    val customMixes by viewModel.customMixes.collectAsStateWithLifecycle()
    val synthState by viewModel.synthState.collectAsStateWithLifecycle()
    val loadingIds by viewModel.loadingSoundIds.collectAsStateWithLifecycle()
    val isDiscoveringOnline by viewModel.isDiscoveringOnline.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBannerMessage.collectAsStateWithLifecycle()
    val timerSecondsLeft by viewModel.timerRemainingSeconds.collectAsStateWithLifecycle()
    val isStudioPassActive by viewModel.isStudioPassActive.collectAsStateWithLifecycle()
    val studioPassRemainingMillis by viewModel.studioPassRemainingMillis.collectAsStateWithLifecycle()
    val appearance by viewModel.appearanceSettings.collectAsStateWithLifecycle()
    val keyboardController = LocalSoftwareKeyboardController.current

    var showTimerDialog by remember { mutableStateOf(false) }
    var showTagFilters by remember { mutableStateOf(false) }

    val anyActiveCount = activeMix.size + if (synthState.isPlaying) 1 else 0

    val quickPresets = remember {
        listOf(
            QuickBedtimePreset(
                R.string.home_preset_piano_rain,
                listOf("inst_slow_piano" to 0.82f, "ambient_gentle_rain" to 0.42f)
            ),
            QuickBedtimePreset(
                R.string.home_preset_harp_ocean,
                listOf("inst_celestial_harp" to 0.80f, "ambient_ocean_waves" to 0.48f)
            ),
            QuickBedtimePreset(
                R.string.home_preset_rainy_cabin,
                listOf("ambient_gentle_rain" to 0.58f, "ambient_campfire_crackline" to 0.52f)
            ),
            QuickBedtimePreset(
                R.string.home_preset_deep_drift,
                listOf("dsp_pink_noise" to 0.55f, "ambient_ocean_waves" to 0.48f)
            ),
            QuickBedtimePreset(
                R.string.home_preset_night_storm,
                listOf("ambient_distant_thunder" to 0.48f, "ambient_gentle_rain" to 0.65f, "ambient_forest_wind" to 0.35f)
            ),
            QuickBedtimePreset(
                R.string.home_preset_sleeper_train,
                listOf("ambient_night_train" to 0.68f, "dsp_brown_noise" to 0.42f)
            )
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            ActiveMixerBar(
                activeSounds = activeMix,
                timerSecondsLeft = timerSecondsLeft,
                onStopAll = { viewModel.stopAllPlayback() },
                onVolumeChange = { soundId, vol -> viewModel.updateSoundVolume(soundId, vol) },
                onRemoveSound = { soundId -> viewModel.stopSound(soundId) },
                onOpenTimerDialog = { showTimerDialog = true },
                onSaveMixClicked = { name -> viewModel.saveCurrentMix(name) },
                isSynthPlaying = synthState.isPlaying,
                synthLabel = stringResource(R.string.label_synth_named, synthState.noiseColor.label),
                isPaused = isPaused,
                isTransientlyPaused = isTransientlyPaused,
                onTogglePauseResume = { viewModel.togglePauseResume() },
                isStudioPassActive = isStudioPassActive,
                savedMixCount = customMixes.size,
                onRequestStudioPass = onRequestStudioPass,
                fadeOutSeconds = appearance.timerFadeOutSeconds
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 155.dp),
                contentPadding = PaddingValues(bottom = 100.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
            ) {
                // Header Banner with Live Visual Effects (compact for faster sound grid access above the fold)
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        Spacer(modifier = Modifier.height(6.dp))
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(118.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .clickable { onOpenVisuals() },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                Image(
                                    painter = painterResource(id = R.drawable.img_hero_banner_1784793495825),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.verticalGradient(
                                                colors = listOf(
                                                    Color.Black.copy(alpha = 0.44f),
                                                    MaterialTheme.colorScheme.background.copy(alpha = 0.92f)
                                                )
                                            )
                                        )
                                )
                                if (anyActiveCount > 0) {
                                    AmbientVisualizerCanvas(
                                        activeMix = activeMix,
                                        scene = VisualScene.AUTO,
                                        intensity = 0.72f,
                                        isSynthPlaying = synthState.isPlaying,
                                        isPaused = isPaused,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.End),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        onClick = onOpenStats,
                                        shape = RoundedCornerShape(18.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                                        modifier = Modifier.testTag("open_stats_pill")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.BarChart,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = stringResource(R.string.nav_stats),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Surface(
                                        onClick = onOpenNightDisplay,
                                        shape = RoundedCornerShape(18.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                                        modifier = Modifier.testTag("open_night_display_pill")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Brightness4,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = stringResource(R.string.home_display_pill),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Surface(
                                        onClick = onOpenVisuals,
                                        shape = RoundedCornerShape(18.dp),
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.88f),
                                        modifier = Modifier.testTag("open_visuals_pill")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.AutoAwesome,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = stringResource(R.string.nav_visuals),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.app_name),
                                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onBackground
                                        )
                                        Text(
                                            text = if (anyActiveCount == 0) {
                                                stringResource(R.string.home_subtitle_idle)
                                            } else {
                                                pluralStringResource(R.plurals.home_subtitle_playing, anyActiveCount, anyActiveCount)
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    CrescentMoonEmblem(
                                        isAudioPlaying = anyActiveCount > 0,
                                        isPaused = isPaused,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("home_cartoon_moon")
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        if (onRequestStudioPass != null) {
                            Surface(
                                onClick = { onRequestStudioPass {} },
                                shape = RoundedCornerShape(14.dp),
                                color = if (isStudioPassActive) {
                                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("home_studio_pass_pill")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.WorkspacePremium,
                                            contentDescription = null,
                                            tint = if (isStudioPassActive) {
                                                MaterialTheme.colorScheme.tertiary
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            },
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (isStudioPassActive) {
                                                stringResource(
                                                    R.string.studio_pass_home_pill_active,
                                                    StudioPassPolicy.formatRemainingCompact(studioPassRemainingMillis)
                                                )
                                            } else {
                                                stringResource(R.string.studio_pass_home_pill_locked)
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = stringResource(
                                            if (isStudioPassActive) R.string.action_view else R.string.studio_pass_watch_ad_cta
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isStudioPassActive) {
                                            MaterialTheme.colorScheme.tertiary
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }

                        // Search Bar + Tags Toggle + Global Discover Action
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { viewModel.updateSearchQuery(it) },
                                placeholder = { Text(stringResource(R.string.home_search_placeholder)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Search,
                                        contentDescription = null
                                    )
                                },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                            Icon(
                                                imageVector = Icons.Default.Clear,
                                                contentDescription = stringResource(R.string.cd_clear_search)
                                            )
                                        }
                                    }
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = {
                                    keyboardController?.hide()
                                    viewModel.discoverGlobalSounds()
                                }),
                                shape = RoundedCornerShape(16.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surface
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("search_bar_input")
                            )

                            Spacer(modifier = Modifier.width(6.dp))

                            Surface(
                                onClick = {
                                    keyboardController?.hide()
                                    viewModel.discoverGlobalSounds()
                                },
                                enabled = !isDiscoveringOnline,
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier
                                    .height(52.dp)
                                    .testTag("discover_global_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    if (isDiscoveringOnline) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(17.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Public,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                    Text(
                                        text = stringResource(R.string.home_online_button),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        statusBanner?.let { msg ->
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { viewModel.clearStatusMessage() },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Clear,
                                        contentDescription = stringResource(R.string.action_dismiss),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        // Category Chips (Favorites right after All, auto-scrolling LazyRow)
                        CategoryChipRow(
                            categories = categories,
                            selectedCategory = selectedCategory,
                            onCategorySelected = { viewModel.selectCategory(it) }
                        )

                        // Quick Bedtime Mixes Strip + collapsible Tags toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(bottom = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val tagsExpanded = showTagFilters || searchQuery.isNotBlank() || selectedTags.isNotEmpty()
                            FilterChip(
                                selected = tagsExpanded,
                                onClick = { showTagFilters = !showTagFilters },
                                label = {
                                    Text(
                                        text = if (selectedTags.isEmpty()) {
                                            stringResource(R.string.home_tags_toggle)
                                        } else {
                                            stringResource(R.string.home_tags_active_count, selectedTags.size)
                                        }
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Tag,
                                        contentDescription = stringResource(R.string.cd_filter_by_tags),
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.testTag("toggle_tags_chip")
                            )

                            quickPresets.forEach { preset ->
                                val presetTitle = stringResource(preset.titleRes)
                                AssistChip(
                                    onClick = { viewModel.playQuickPresetWithVolumes(preset.tracks) },
                                    label = { Text(presetTitle) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    colors = AssistChipDefaults.assistChipColors(
                                        containerColor = MaterialTheme.colorScheme.surface
                                    )
                                )
                            }
                        }

                        // Expandable Tag Search Row (shown when Search/Tags are active or toggled open)
                        if (showTagFilters || searchQuery.isNotBlank() || selectedTags.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SleepAudioQualityFilter.ALL_TAGS.forEach { tag ->
                                    val isSelected = tag.id in selectedTags
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = { viewModel.toggleSearchTag(tag.id) },
                                        label = {
                                            Text(
                                                text = tag.label,
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                            containerColor = MaterialTheme.colorScheme.surface
                                        ),
                                        modifier = Modifier.testTag("tag_chip_${tag.id}")
                                    )
                                }
                                if (selectedTags.isNotEmpty()) {
                                    AssistChip(
                                        onClick = { viewModel.clearSearchTags() },
                                        label = { Text(stringResource(R.string.home_clear_tags)) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Clear,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        },
                                        modifier = Modifier.testTag("clear_tags_chip")
                                    )
                                }
                            }
                        }

                        if (searchQuery.isNotBlank() || selectedTags.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.28f))
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("sleep_safe_filter_badge"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Spa,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = stringResource(R.string.home_sleep_safe_banner),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else if (remoteSearchResultCount > 0) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f))
                                    .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
                                    .testTag("remote_results_banner"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = pluralStringResource(
                                        R.plurals.home_remote_results_chip,
                                        remoteSearchResultCount,
                                        remoteSearchResultCount
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { viewModel.clearRemoteSearchResults() },
                                    modifier = Modifier.testTag("clear_remote_results_button")
                                ) {
                                    Text(
                                        text = stringResource(R.string.action_clear_results),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                }

                // Grid of Sounds or Empty State
                if (filteredSounds.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Default.NightsStay,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = stringResource(
                                        if (selectedCategory == "Favorites") R.string.home_empty_favorites_title
                                        else R.string.home_empty_local_title
                                    ),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = stringResource(
                                        if (selectedCategory == "Favorites") R.string.home_empty_favorites_body
                                        else R.string.home_empty_local_body
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (selectedCategory != "Favorites") {
                                        Button(
                                            onClick = {
                                                viewModel.discoverGlobalSounds(searchQuery.ifBlank { null })
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.testTag("empty_state_search_online_button")
                                        ) {
                                            Text(stringResource(R.string.home_search_online_button))
                                        }
                                    }
                                    Button(
                                        onClick = {
                                            viewModel.updateSearchQuery("")
                                            viewModel.clearSearchTags()
                                            viewModel.selectCategory("All")
                                        },
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text(stringResource(R.string.home_show_all_button))
                                    }
                                }
                            }
                        }
                    }
                } else {
                    items(filteredSounds, key = { it.id }, contentType = { "sound_card" }) { sound ->
                        val activeState = activeMix[sound.id]
                        val isPlaying = activeState != null
                        val volume = activeState?.volume ?: sound.defaultVolume

                        SoundCard(
                            sound = sound,
                            isPlaying = isPlaying,
                            isPaused = isPaused,
                            isLoading = loadingIds.contains(sound.id),
                            currentVolume = volume,
                            onTogglePlay = { viewModel.toggleSoundPlayback(sound) },
                            onToggleFavorite = { viewModel.toggleFavorite(sound) }
                        )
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
