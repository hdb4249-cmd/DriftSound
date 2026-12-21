package com.brgvlabs.driftsound

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.annotation.StringRes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.brgvlabs.driftsound.ui.components.AnimatedSleepGradientBackground
import com.brgvlabs.driftsound.ui.components.BedsideSleepModeOverlay
import com.brgvlabs.driftsound.ui.components.LocalSleepAppearance
import com.brgvlabs.driftsound.ui.components.NightDisplayDialog
import com.brgvlabs.driftsound.ui.components.SleepTimerDialog
import com.brgvlabs.driftsound.ui.components.computeNightDimScrimAlpha
import com.brgvlabs.driftsound.ui.components.computeWarmEyeCareAlpha
import com.brgvlabs.driftsound.ui.screens.HomeScreen
import com.brgvlabs.driftsound.ui.screens.MixerScreen
import com.brgvlabs.driftsound.ui.screens.SettingsScreen
import com.brgvlabs.driftsound.ui.screens.StatsScreen
import com.brgvlabs.driftsound.ui.screens.SynthScreen
import com.brgvlabs.driftsound.ui.screens.VisualsScreen
import com.brgvlabs.driftsound.ui.theme.DriftSoundTheme
import com.brgvlabs.driftsound.ui.viewmodel.SoundViewModel

class MainActivity : ComponentActivity() {

    private val soundViewModel: SoundViewModel by viewModels()

    private val requestNotificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            // Notification permission result handled gracefully
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        setContent {
            val appearance by soundViewModel.appearanceSettings.collectAsStateWithLifecycle()
            DriftSoundTheme(
                oledPureBlack = appearance.oledPureBlack
            ) {
                DriftSoundApp(
                    viewModel = soundViewModel,
                    onRequestNotificationPermission = ::checkAndRequestNotificationPermission
                )
            }
        }
    }

    private fun checkAndRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

sealed class NavRoute(
    val route: String,
    @StringRes val titleRes: Int,
    val activeIcon: ImageVector,
    val inactiveIcon: ImageVector
) {
    object Home : NavRoute("home", R.string.nav_explore, Icons.Filled.GraphicEq, Icons.Outlined.GraphicEq)
    object Synth : NavRoute("synth", R.string.nav_synth, Icons.Filled.Equalizer, Icons.Outlined.Equalizer)
    object Visuals : NavRoute("visuals", R.string.nav_visuals, Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome)
    object Mixer : NavRoute("mixer", R.string.nav_mixer, Icons.Filled.Tune, Icons.Outlined.Tune)
    object Settings : NavRoute("settings", R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings)
    object Stats : NavRoute("stats", R.string.nav_stats, Icons.Filled.Equalizer, Icons.Outlined.Equalizer)
}

@Composable
fun DriftSoundApp(
    viewModel: SoundViewModel,
    onRequestNotificationPermission: () -> Unit = {}
) {
    val navController = rememberNavController()
    val navItems = listOf(NavRoute.Home, NavRoute.Synth, NavRoute.Visuals, NavRoute.Mixer, NavRoute.Settings)

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: NavRoute.Home.route

    val appearance by viewModel.appearanceSettings.collectAsStateWithLifecycle()
    val isSleepModeActive by viewModel.isSleepModeActive.collectAsStateWithLifecycle()
    val activeMix by viewModel.activeMix.collectAsStateWithLifecycle()
    val selectedVisualScene by viewModel.selectedVisualScene.collectAsStateWithLifecycle()
    val visualIntensity by viewModel.visualIntensity.collectAsStateWithLifecycle()
    val breathingGuideEnabled by viewModel.breathingGuideEnabled.collectAsStateWithLifecycle()
    val synthState by viewModel.synthState.collectAsStateWithLifecycle()
    val timerSecondsLeft by viewModel.timerRemainingSeconds.collectAsStateWithLifecycle()

    var showNightDisplayDialog by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }

    // Sync Activity hardware window brightness when dimmed below 100%
    val context = LocalContext.current
    LaunchedEffect(appearance.nightBrightness) {
        val window = (context as? Activity)?.window ?: return@LaunchedEffect
        val params = window.attributes
        params.screenBrightness = if (appearance.nightBrightness >= 0.98f) {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        } else {
            appearance.nightBrightness.coerceIn(0.08f, 1.0f)
        }
        window.attributes = params
    }

    // Keep screen awake only while OLED Bedside Sleep Mode is active; automatically clears when timer ends
    DisposableEffect(isSleepModeActive) {
        val window = (context as? Activity)?.window
        if (isSleepModeActive) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val navigateToTab: (String) -> Unit = { route ->
        if (currentRoute != route) {
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    val openStats: () -> Unit = {
        navController.navigate(NavRoute.Stats.route) {
            launchSingleTop = true
        }
    }

    val anyAudioActive = activeMix.isNotEmpty() || synthState.isPlaying

    LaunchedEffect(anyAudioActive) {
        if (anyAudioActive &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED &&
            viewModel.shouldPromptForNotificationPermission()
        ) {
            viewModel.markNotificationPromptShown()
            onRequestNotificationPermission()
        }
    }

    CompositionLocalProvider(LocalSleepAppearance provides appearance) {
    Box(modifier = Modifier.fillMaxSize()) {
        // Pure OLED black + optional soothing animated gradient backdrop across the whole app
        AnimatedSleepGradientBackground(
            enabled = appearance.animatedGradientEnabled && currentRoute != NavRoute.Visuals.route && !isSleepModeActive,
            oledPureBlack = appearance.oledPureBlack,
            gradientTheme = appearance.gradientTheme,
            isAudioActive = anyAudioActive,
            modifier = Modifier.fillMaxSize()
        )

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .testTag("bottom_navigation_bar")
                        .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                ) {
                    navItems.forEach { navRoute ->
                        val isSelected = currentRoute == navRoute.route
                        val navTitle = stringResource(navRoute.titleRes)
                        NavigationBarItem(
                            selected = isSelected,
                            onClick = { navigateToTab(navRoute.route) },
                            icon = {
                                Icon(
                                    imageVector = if (isSelected) navRoute.activeIcon else navRoute.inactiveIcon,
                                    contentDescription = null
                                )
                            },
                            label = {
                                Text(
                                    text = navTitle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primary,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            ),
                            modifier = Modifier.testTag("nav_item_${navRoute.route}")
                        )
                    }
                }
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = NavRoute.Home.route,
                modifier = Modifier.padding(innerPadding)
            ) {
                composable(NavRoute.Home.route) {
                    HomeScreen(
                        viewModel = viewModel,
                        onOpenVisuals = { navigateToTab(NavRoute.Visuals.route) },
                        onOpenNightDisplay = { showNightDisplayDialog = true },
                        onOpenStats = openStats
                    )
                }

                composable(NavRoute.Synth.route) {
                    SynthScreen(viewModel = viewModel)
                }

                composable(NavRoute.Visuals.route) {
                    VisualsScreen(viewModel = viewModel)
                }

                composable(NavRoute.Mixer.route) {
                    MixerScreen(
                        viewModel = viewModel,
                        onOpenStats = openStats
                    )
                }

                composable(NavRoute.Settings.route) {
                    SettingsScreen(
                        viewModel = viewModel,
                        onOpenStats = openStats
                    )
                }

                composable(NavRoute.Stats.route) {
                    StatsScreen(
                        viewModel = viewModel,
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
        }

        // Full-screen Bedside Sleep Mode Overlay
        val synthSummary = if (synthState.isPlaying) {
            stringResource(R.string.label_synth_named, synthState.noiseColor.label)
        } else null
        BedsideSleepModeOverlay(
            visible = isSleepModeActive,
            appearance = appearance,
            activeMix = activeMix,
            selectedScene = selectedVisualScene,
            visualIntensity = visualIntensity,
            breathingGuideEnabled = breathingGuideEnabled,
            isSynthPlaying = synthState.isPlaying,
            synthSummary = synthSummary,
            timerSecondsLeft = timerSecondsLeft,
            onSelectVisualScene = { viewModel.selectVisualScene(it) },
            onToggleBreathingGuide = { viewModel.toggleBreathingGuide() },
            onBrightnessChange = { viewModel.setNightBrightness(it) },
            onWarmEyeCareChange = { viewModel.setWarmEyeCareTint(it) },
            onGradientThemeSelected = { viewModel.setSleepGradientTheme(it) },
            onOpenTimerDialog = { showSleepTimerDialog = true },
            onStopAll = { viewModel.stopAllPlayback() },
            onExitSleepMode = { viewModel.setSleepModeActive(false) }
        )

        // Global non-blocking Warm Eye-Care Blue-Light Filter Overlay
        val warmAlpha = computeWarmEyeCareAlpha(appearance.warmEyeCareTint)
        if (warmAlpha > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFFF7A00).copy(alpha = warmAlpha))
            )
        }

        // Calibrated software dim scrim (supplements hardware brightness only below 55% to prevent double-dimming)
        val dimAlpha = computeNightDimScrimAlpha(appearance.nightBrightness)
        if (dimAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = dimAlpha))
            )
        }
    }

    if (showNightDisplayDialog) {
        NightDisplayDialog(
            appearance = appearance,
            onOledToggle = { viewModel.setOledPureBlack(it) },
            onAnimatedGradientToggle = { viewModel.setAnimatedGradientEnabled(it) },
            onBrightnessChange = { viewModel.setNightBrightness(it) },
            onWarmEyeCareChange = { viewModel.setWarmEyeCareTint(it) },
            onGradientThemeSelected = { viewModel.setSleepGradientTheme(it) },
            onEnterSleepMode = { viewModel.setSleepModeActive(true) },
            onDismiss = { showNightDisplayDialog = false }
        )
    }

    if (showSleepTimerDialog) {
        SleepTimerDialog(
            currentRemainingSeconds = timerSecondsLeft,
            onSetTimer = { mins -> viewModel.setSleepTimer(mins) },
            onCancelTimer = { viewModel.cancelSleepTimer() },
            onDismiss = { showSleepTimerDialog = false }
        )
    }
    }
}
