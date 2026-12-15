package com.example.ui.screens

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.repository.SleepAudioQualityFilter
import com.example.ui.components.ActiveMixerBar
import com.example.ui.components.AmbientVisualizerCanvas
import com.example.ui.components.CartoonMoonMascot
import com.example.ui.components.CategoryChipRow
import com.example.ui.components.SleepTimerDialog
import com.example.ui.components.SoundCard
import com.example.ui.components.VisualScene
import com.example.ui.viewmodel.SoundViewModel

private data class QuickBedtimePreset(
    val title: String,
    val soundIds: List<String>
)

@Composable
fun HomeScreen(
    viewModel: SoundViewModel,
    onOpenVisuals: () -> Unit,
    onOpenNightDisplay: () -> Unit,
    onOpenStats: () -> Unit = {},
    onOpenMixer: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val categories = viewModel.allCategories
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedTags by viewModel.selectedTags.collectAsStateWithLifecycle()
    val filteredSounds by viewModel.filteredSounds.collectAsStateWithLifecycle()
    val activeMix by viewModel.activeMix.collectAsStateWithLifecycle()
    val synthState by viewModel.synthState.collectAsStateWithLifecycle()
    val loadingIds by viewModel.loadingSoundIds.collectAsStateWithLifecycle()
    val isDiscoveringOnline by viewModel.isDiscoveringOnline.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBannerMessage.collectAsStateWithLifecycle()
    val timerSecondsLeft by viewModel.timerRemainingSeconds.collectAsStateWithLifecycle()
    val keyboardController = LocalSoftwareKeyboardController.current

    var showTimerDialog by remember { mutableStateOf(false) }

    val anyActiveCount = activeMix.size + if (synthState.isPlaying) 1 else 0

    val quickPresets = remember {
        listOf(
            QuickBedtimePreset("Piano & Rain", listOf("inst_slow_piano", "ambient_gentle_rain")),
            QuickBedtimePreset("Harp & Ocean", listOf("inst_celestial_harp", "ambient_ocean_waves")),
            QuickBedtimePreset("Rainy Cabin", listOf("ambient_gentle_rain", "ambient_campfire_crackline")),
            QuickBedtimePreset("Deep Drift", listOf("dsp_pink_noise", "ambient_ocean_waves")),
            QuickBedtimePreset("Night Storm", listOf("ambient_distant_thunder", "ambient_gentle_rain", "ambient_forest_wind")),
            QuickBedtimePreset("Sleeper Train", listOf("ambient_night_train", "dsp_brown_noise"))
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
                synthLabel = "${synthState.noiseColor.label} Synth"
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
                // Header Banner with Live Visual Effects
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        Spacer(modifier = Modifier.height(8.dp))
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(152.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .clickable { onOpenVisuals() },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                val heroContext = LocalContext.current
                                val heroRequest = remember(heroContext) {
                                    ImageRequest.Builder(heroContext)
                                        .data(R.drawable.img_hero_banner_1784793495825)
                                        .crossfade(160)
                                        .build()
                                }
                                AsyncImage(
                                    model = heroRequest,
                                    contentDescription = "Night ambient background",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.verticalGradient(
                                                colors = listOf(
                                                    Color.Black.copy(alpha = 0.42f),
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
                                        hideCenterMoon = true,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        onClick = onOpenStats,
                                        shape = RoundedCornerShape(18.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                                        modifier = Modifier.testTag("open_stats_pill")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.BarChart,
                                                contentDescription = "Weekly Sleep Statistics",
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "Stats",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontWeight = FontWeight.SemiBold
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
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Brightness4,
                                                contentDescription = "Night Display & Brightness",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text(
                                                text = "Display",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontWeight = FontWeight.SemiBold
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
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.AutoAwesome,
                                                contentDescription = "Open Visuals",
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "Visuals",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "DriftSound",
                                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onBackground
                                        )
                                        Text(
                                            text = if (anyActiveCount == 0) "Tap any card to rest • No login"
                                            else "$anyActiveCount soothing sound${if (anyActiveCount > 1) "s" else ""} playing",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    CartoonMoonMascot(
                                        isAudioPlaying = anyActiveCount > 0,
                                        modifier = Modifier
                                            .size(60.dp)
                                            .testTag("home_cartoon_moon")
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Search Bar + Wikimedia Global Discover Action
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { viewModel.updateSearchQuery(it) },
                                placeholder = { Text("Search piano, guitar, rain, natural...") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Search,
                                        contentDescription = "Search"
                                    )
                                },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                            Icon(
                                                imageVector = Icons.Default.Clear,
                                                contentDescription = "Clear search"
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

                            Spacer(modifier = Modifier.width(8.dp))

                            Surface(
                                onClick = {
                                    keyboardController?.hide()
                                    viewModel.discoverGlobalSounds()
                                },
                                enabled = !isDiscoveringOnline,
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier
                                    .height(54.dp)
                                    .testTag("discover_global_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    if (isDiscoveringOnline) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Public,
                                            contentDescription = "Search online sleep tracks",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Text(
                                        text = "Online",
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
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Clear,
                                        contentDescription = "Dismiss",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Interactive Tag Search Row (Natural, Instrumental, Slow Piano, etc.)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tag,
                                contentDescription = "Filter by tags",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(16.dp)
                            )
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
                                    label = { Text("Clear tags") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Clear,
                                            contentDescription = "Clear selected tags",
                                            modifier = Modifier.size(15.dp)
                                        )
                                    },
                                    modifier = Modifier.testTag("clear_tags_chip")
                                )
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
                                    contentDescription = "Sleep-Safe Filter active",
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Sleep-Safe Filter: Soothing long tracks & 24/7 streams only",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        // Category Chips
                        CategoryChipRow(
                            categories = categories,
                            selectedCategory = selectedCategory,
                            onCategorySelected = { viewModel.selectCategory(it) }
                        )

                        // Quick Bedtime Mixes Strip (Free for all)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            quickPresets.forEach { preset ->
                                AssistChip(
                                    onClick = { viewModel.playQuickPreset(preset.soundIds) },
                                    label = { Text(preset.title) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = "Play ${preset.title}",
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
                                    contentDescription = "No sounds found",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = if (selectedCategory == "Favorites") "No Favorite Sounds Yet" else "No Matching Local Sounds",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (selectedCategory == "Favorites") {
                                        "Tap the heart icon on any sound card to save it here."
                                    } else {
                                        "Tap Search Online to discover more sleep music, nature sounds, and live streams."
                                    },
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
                                            Text("Search Online")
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
                                        Text("Show All")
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
                            isLoading = loadingIds.contains(sound.id),
                            currentVolume = volume,
                            onTogglePlay = { viewModel.toggleSoundPlayback(sound) },
                            onVolumeChange = { vol -> viewModel.updateSoundVolume(sound.id, vol) },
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
            onEnterSleepMode = { viewModel.setSleepModeActive(true) }
        )
    }
}
