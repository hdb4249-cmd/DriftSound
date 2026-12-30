package com.brgvlabs.driftsound

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.core.net.toUri
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.annotation.StringRes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.util.Locale
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.brgvlabs.driftsound.ads.AdBannerBar
import com.brgvlabs.driftsound.ads.ConsentAndAdsManager
import com.brgvlabs.driftsound.ads.RewardedAdManager
import com.brgvlabs.driftsound.ads.StudioPassDialog
import com.brgvlabs.driftsound.ads.StudioPassPolicy
import com.brgvlabs.driftsound.data.preferences.SleepGradientTheme
import com.brgvlabs.driftsound.ui.components.AnimatedSleepGradientBackground
import com.brgvlabs.driftsound.ui.components.BedsideSleepModeOverlay
import com.brgvlabs.driftsound.playback.PlaybackService
import com.brgvlabs.driftsound.ui.components.DriftSplashBackground
import com.brgvlabs.driftsound.ui.components.LocalSleepAppearance
import com.brgvlabs.driftsound.ui.components.NightDisplayDialog
import com.brgvlabs.driftsound.ui.components.SleepTimerDialog
import com.brgvlabs.driftsound.ui.components.SplashSequenceOverlay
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
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val soundViewModel: SoundViewModel by viewModels()
    private lateinit var consentAndAdsManager: ConsentAndAdsManager
    private lateinit var rewardedAdManager: RewardedAdManager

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

        consentAndAdsManager = ConsentAndAdsManager.getInstance(applicationContext)
        rewardedAdManager = RewardedAdManager(applicationContext)

        val launchedFromNotification = intent?.getBooleanExtra(PlaybackService.EXTRA_FROM_NOTIFICATION, false) == true
        if (!soundViewModel.shouldShowSplashForLaunch(
                fromNotification = launchedFromNotification,
                isStateRestored = savedInstanceState != null
            )
        ) {
            soundViewModel.skipSplash()
        }

        setContent {
            val appearance by soundViewModel.appearanceSettings.collectAsStateWithLifecycle()
            val showSplash by soundViewModel.showSplash.collectAsStateWithLifecycle()

            LaunchedEffect(showSplash) {
                consentAndAdsManager.gatherConsentAndInitAds(
                    activity = this@MainActivity,
                    allowShowingForm = !showSplash
                )
            }

            DriftSoundTheme(
                oledPureBlack = appearance.oledPureBlack
            ) {
                val appRevealAlpha by animateFloatAsState(
                    targetValue = if (showSplash) 0f else 1f,
                    animationSpec = tween(durationMillis = 220),
                    label = "app_reveal_alpha"
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(DriftSplashBackground)
                ) {
                    if (!showSplash) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = appRevealAlpha }
                        ) {
                            DriftSoundApp(
                                viewModel = soundViewModel,
                                consentAndAdsManager = consentAndAdsManager,
                                rewardedAdManager = rewardedAdManager,
                                showSplash = showSplash,
                                onRequestNotificationPermission = ::checkAndRequestNotificationPermission
                            )
                        }
                    } else {
                        SplashSequenceOverlay(
                            onFinished = { soundViewModel.markSplashFinished() }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(PlaybackService.EXTRA_FROM_NOTIFICATION, false)) {
            soundViewModel.skipSplash()
        }
    }

    override fun onResume() {
        super.onResume()
        soundViewModel.refreshStudioPassState()
    }

    override fun onDestroy() {
        rewardedAdManager.release()
        super.onDestroy()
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
    @param:StringRes val titleRes: Int,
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
    consentAndAdsManager: ConsentAndAdsManager,
    rewardedAdManager: RewardedAdManager,
    showSplash: Boolean = false,
    onRequestNotificationPermission: () -> Unit = {}
) {
    val navController = rememberNavController()
    val navItems = listOf(NavRoute.Home, NavRoute.Synth, NavRoute.Visuals, NavRoute.Mixer, NavRoute.Settings)

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: NavRoute.Home.route

    val appearance by viewModel.appearanceSettings.collectAsStateWithLifecycle()
    val isSleepModeActive by viewModel.isSleepModeActive.collectAsStateWithLifecycle()
    val activeMix by viewModel.activeMix.collectAsStateWithLifecycle()
    val isPaused by viewModel.isPaused.collectAsStateWithLifecycle()
    val isTransientlyPaused by viewModel.isTransientlyPaused.collectAsStateWithLifecycle()
    val userMasterVolume by viewModel.userMasterVolume.collectAsStateWithLifecycle()
    val selectedVisualScene by viewModel.selectedVisualScene.collectAsStateWithLifecycle()
    val visualIntensity by viewModel.visualIntensity.collectAsStateWithLifecycle()
    val breathingGuideEnabled by viewModel.breathingGuideEnabled.collectAsStateWithLifecycle()
    val synthState by viewModel.synthState.collectAsStateWithLifecycle()
    val timerSecondsLeft by viewModel.timerRemainingSeconds.collectAsStateWithLifecycle()
    val isStudioPassActive by viewModel.isStudioPassActive.collectAsStateWithLifecycle()
    val studioPassRemainingMillis by viewModel.studioPassRemainingMillis.collectAsStateWithLifecycle()
    val effectiveAppearance = remember(appearance, isStudioPassActive) {
        if (StudioPassPolicy.isThemeLocked(appearance.gradientTheme, isStudioPassActive)) {
            appearance.copy(gradientTheme = SleepGradientTheme.MIDNIGHT_AURORA)
        } else {
            appearance
        }
    }

    val canRequestAds by consentAndAdsManager.canRequestAds.collectAsStateWithLifecycle()
    val isPrivacyOptionsRequired by consentAndAdsManager.isPrivacyOptionsRequired.collectAsStateWithLifecycle()
    val isRewardedAdReady by rewardedAdManager.isAdReady.collectAsStateWithLifecycle()
    val isRewardedAdLoading by rewardedAdManager.isLoadingAd.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    var showNightDisplayDialog by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showStudioPassDialog by remember { mutableStateOf(false) }
    var studioPassUnavailableMessage by remember { mutableStateOf<String?>(null) }
    var pendingUnlockedAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val context = LocalContext.current
    val adsDisabledMsg = stringResource(R.string.studio_pass_ads_disabled_message)
    val unavailableAdMsg = stringResource(R.string.studio_pass_unavailable_message)
    val earnedSnackbarMsg = stringResource(R.string.studio_pass_earned_snackbar)
    val privacyPolicyMissingMsg = stringResource(R.string.settings_privacy_policy_missing)
    val privacyOptionsErrorMsg = stringResource(R.string.settings_privacy_error)

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(canRequestAds) {
        rewardedAdManager.updateCanRequestAds(canRequestAds)
    }

    LaunchedEffect(isRewardedAdReady) {
        if (isRewardedAdReady && studioPassUnavailableMessage == unavailableAdMsg) {
            studioPassUnavailableMessage = null
        }
    }

    val requestStudioPass: (() -> Unit) -> Unit = { onUnlocked ->
        studioPassUnavailableMessage = if (BuildConfig.ADMOB_REWARDED_ID.isBlank()) adsDisabledMsg else null
        pendingUnlockedAction = onUnlocked
        showStudioPassDialog = true
        if (canRequestAds && !isRewardedAdReady && !isStudioPassActive) {
            rewardedAdManager.preloadAdIfNeeded()
        }
    }

    val handleGradientThemeSelected: (SleepGradientTheme) -> Unit = { theme ->
        if (StudioPassPolicy.isThemeLocked(theme, isStudioPassActive)) {
            requestStudioPass { viewModel.setSleepGradientTheme(theme) }
        } else {
            viewModel.setSleepGradientTheme(theme)
        }
    }

    // Sync Activity hardware window brightness when dimmed below 100%
    LaunchedEffect(appearance.nightBrightness) {
        val window = context.findActivity()?.window ?: return@LaunchedEffect
        val params = window.attributes
        val safeBrightness = if (appearance.nightBrightness.isFinite()) appearance.nightBrightness else 0.85f
        params.screenBrightness = if (safeBrightness >= 0.98f) {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        } else {
            safeBrightness.coerceIn(0.15f, 1.0f)
        }
        window.attributes = params
    }

    // Keep screen awake only while OLED Bedside Sleep Mode is active; automatically clears when timer ends
    DisposableEffect(isSleepModeActive) {
        val window = context.findActivity()?.window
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
            val startDestId = runCatching { navController.graph.findStartDestination().id }.getOrNull()
            if (startDestId != null) {
                navController.navigate(route) {
                    popUpTo(startDestId) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
    }

    val openStats: () -> Unit = {
        if (currentRoute != NavRoute.Stats.route) {
            runCatching {
                navController.navigate(NavRoute.Stats.route) {
                    launchSingleTop = true
                }
            }
        }
    }

    val anyAudioActive = activeMix.isNotEmpty() || synthState.isPlaying

    LaunchedEffect(anyAudioActive, showSplash) {
        if (anyAudioActive &&
            !showSplash &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED &&
            viewModel.shouldPromptForNotificationPermission()
        ) {
            viewModel.markNotificationPromptShown()
            runCatching { onRequestNotificationPermission() }
        }
    }

    CompositionLocalProvider(LocalSleepAppearance provides effectiveAppearance) {
    Box(modifier = Modifier.fillMaxSize()) {
        // Pure OLED black + optional soothing animated gradient backdrop across the whole app
        AnimatedSleepGradientBackground(
            enabled = effectiveAppearance.animatedGradientEnabled && currentRoute != NavRoute.Visuals.route && !isSleepModeActive,
            oledPureBlack = effectiveAppearance.oledPureBlack,
            gradientTheme = effectiveAppearance.gradientTheme,
            isAudioActive = anyAudioActive,
            isPaused = isPaused,
            modifier = Modifier.fillMaxSize()
        )

        val showBannerOnRoute = currentRoute == NavRoute.Home.route ||
            currentRoute == NavRoute.Mixer.route ||
            currentRoute == NavRoute.Stats.route
        val showMiniPlayerOnRoute = anyAudioActive && !isSleepModeActive &&
            (currentRoute == NavRoute.Synth.route || currentRoute == NavRoute.Settings.route)
        val activeCount = activeMix.size + if (synthState.isPlaying) 1 else 0
        val activeSummary = remember(activeMix, synthState.isPlaying, synthState.noiseColor) {
            buildList {
                if (synthState.isPlaying) add("${synthState.noiseColor.label} Synth")
                addAll(activeMix.values.map { it.sound.displayName })
            }.joinToString(" • ")
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                Column {
                    if (showMiniPlayerOnRoute) {
                        MiniNowPlayingBar(
                            activeCount = activeCount,
                            summary = activeSummary,
                            isPaused = isPaused,
                            timerSecondsLeft = timerSecondsLeft,
                            onOpenMixer = { navigateToTab(NavRoute.Mixer.route) },
                            onTogglePauseResume = { viewModel.togglePauseResume() },
                            onStopAll = { viewModel.stopAllPlayback() }
                        )
                    }
                    AdBannerBar(
                        canRequestAds = canRequestAds,
                        visible = showBannerOnRoute && !isStudioPassActive && !isSleepModeActive
                    )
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
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = NavRoute.Home.route,
                modifier = Modifier
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding()
            ) {
                composable(NavRoute.Home.route) {
                    HomeScreen(
                        viewModel = viewModel,
                        onOpenVisuals = { navigateToTab(NavRoute.Visuals.route) },
                        onOpenNightDisplay = { showNightDisplayDialog = true },
                        onOpenStats = openStats,
                        onRequestStudioPass = requestStudioPass
                    )
                }

                composable(NavRoute.Synth.route) {
                    SynthScreen(
                        viewModel = viewModel,
                        onRequestStudioPass = requestStudioPass
                    )
                }

                composable(NavRoute.Visuals.route) {
                    VisualsScreen(
                        viewModel = viewModel,
                        onRequestStudioPass = requestStudioPass
                    )
                }

                composable(NavRoute.Mixer.route) {
                    MixerScreen(
                        viewModel = viewModel,
                        onOpenStats = openStats,
                        onRequestStudioPass = requestStudioPass
                    )
                }

                composable(NavRoute.Settings.route) {
                    SettingsScreen(
                        viewModel = viewModel,
                        onOpenStats = openStats,
                        isPrivacyOptionsRequired = isPrivacyOptionsRequired,
                        onOpenPrivacyOptions = {
                            val activity = context.findActivity() ?: return@SettingsScreen
                            consentAndAdsManager.showPrivacyOptionsForm(activity) { err ->
                                if (!err.isNullOrBlank()) {
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar(privacyOptionsErrorMsg)
                                    }
                                }
                            }
                        },
                        onOpenPrivacyPolicy = {
                            val url = BuildConfig.PRIVACY_POLICY_URL.trim()
                            val uri = runCatching { url.toUri() }.getOrNull()
                            val isValidHttp = uri != null &&
                                (uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)) &&
                                !uri.host.isNullOrBlank()
                            if (isValidHttp) {
                                val opened = runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                }.isSuccess
                                if (!opened) {
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar(privacyPolicyMissingMsg)
                                    }
                                }
                            } else {
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar(privacyPolicyMissingMsg)
                                }
                            }
                        },
                        onRequestStudioPass = requestStudioPass
                    )
                }

                composable(NavRoute.Stats.route) {
                    StatsScreen(
                        viewModel = viewModel,
                        onNavigateBack = {
                            if (navController.currentDestination?.route == NavRoute.Stats.route) {
                                navController.popBackStack()
                            }
                        }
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
            appearance = effectiveAppearance,
            activeMix = activeMix,
            selectedScene = selectedVisualScene,
            visualIntensity = visualIntensity,
            breathingGuideEnabled = breathingGuideEnabled,
            isSynthPlaying = synthState.isPlaying,
            synthSummary = synthSummary,
            timerSecondsLeft = timerSecondsLeft,
            isPaused = isPaused,
            isTransientlyPaused = isTransientlyPaused,
            masterVolume = userMasterVolume,
            onMasterVolumeChange = { viewModel.setMasterVolume(it) },
            onTogglePauseResume = { viewModel.togglePauseResume() },
            onSelectVisualScene = { viewModel.selectVisualScene(it) },
            onToggleBreathingGuide = { viewModel.toggleBreathingGuide() },
            onBrightnessChange = { viewModel.setNightBrightness(it) },
            onWarmEyeCareChange = { viewModel.setWarmEyeCareTint(it) },
            onGradientThemeSelected = handleGradientThemeSelected,
            onOpenTimerDialog = { showSleepTimerDialog = true },
            onExtendTimer = { mins -> viewModel.extendSleepTimer(mins) },
            onStopAll = { viewModel.stopAllPlayback() },
            onExitSleepMode = { viewModel.setSleepModeActive(false) },
            isStudioPassActive = isStudioPassActive
        )

        // Global non-blocking Warm Eye-Care Blue-Light Filter Overlay
        val warmAlpha = computeWarmEyeCareAlpha(effectiveAppearance.warmEyeCareTint)
        if (warmAlpha > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFFF7A00).copy(alpha = warmAlpha))
            )
        }

        // Calibrated software dim scrim (supplements hardware brightness only below 55% to prevent double-dimming)
        val dimAlpha = computeNightDimScrimAlpha(effectiveAppearance.nightBrightness)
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
            appearance = effectiveAppearance,
            onOledToggle = { viewModel.setOledPureBlack(it) },
            onAnimatedGradientToggle = { viewModel.setAnimatedGradientEnabled(it) },
            onBrightnessChange = { viewModel.setNightBrightness(it) },
            onWarmEyeCareChange = { viewModel.setWarmEyeCareTint(it) },
            onGradientThemeSelected = handleGradientThemeSelected,
            onEnterSleepMode = { viewModel.setSleepModeActive(true) },
            onDismiss = { showNightDisplayDialog = false },
            isStudioPassActive = isStudioPassActive
        )
    }

    if (showSleepTimerDialog) {
        SleepTimerDialog(
            currentRemainingSeconds = timerSecondsLeft,
            onSetTimer = { mins -> viewModel.setSleepTimer(mins) },
            onCancelTimer = { viewModel.cancelSleepTimer() },
            onDismiss = { showSleepTimerDialog = false },
            isStudioPassActive = isStudioPassActive,
            onRequestStudioPass = requestStudioPass,
            onExtendTimer = { mins -> viewModel.extendSleepTimer(mins) },
            fadeOutSeconds = appearance.timerFadeOutSeconds
        )
    }

    if (showStudioPassDialog) {
        StudioPassDialog(
            isStudioPassActive = isStudioPassActive,
            remainingMillis = studioPassRemainingMillis,
            isAdReady = isRewardedAdReady,
            isLoadingAd = isRewardedAdLoading,
            unavailableMessage = studioPassUnavailableMessage,
            onWatchAd = {
                val activity = context.findActivity()
                if (BuildConfig.ADMOB_REWARDED_ID.isBlank() || activity == null) {
                    studioPassUnavailableMessage = adsDisabledMsg
                    return@StudioPassDialog
                }
                if (!canRequestAds || !isRewardedAdReady) {
                    rewardedAdManager.preloadAdIfNeeded()
                    studioPassUnavailableMessage = unavailableAdMsg
                    return@StudioPassDialog
                }
                studioPassUnavailableMessage = null
                rewardedAdManager.showRewardedAd(
                    activity = activity,
                    onRewardEarned = {
                        val actionToRun = pendingUnlockedAction
                        pendingUnlockedAction = null
                        viewModel.grantStudioPass24Hours()
                        showStudioPassDialog = false
                        actionToRun?.invoke()
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar(earnedSnackbarMsg)
                        }
                    },
                    onUnavailable = {
                        studioPassUnavailableMessage = unavailableAdMsg
                    }
                )
            },
            onDismiss = {
                showStudioPassDialog = false
                studioPassUnavailableMessage = null
                pendingUnlockedAction = null
            }
        )
    }
    }
}

@Composable
private fun MiniNowPlayingBar(
    activeCount: Int,
    summary: String,
    isPaused: Boolean,
    timerSecondsLeft: Long,
    onOpenMixer: () -> Unit,
    onTogglePauseResume: () -> Unit,
    onStopAll: () -> Unit
) {
    Surface(
        onClick = onOpenMixer,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("mini_now_playing_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (isPaused) {
                            stringResource(R.string.label_paused)
                        } else {
                            pluralStringResource(R.plurals.mini_player_playing_count, activeCount, activeCount)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isPaused) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                    )
                    if (timerSecondsLeft > 0L) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Timer,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(11.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = String.format(Locale.US, "%02d:%02d", timerSecondsLeft / 60, timerSecondsLeft % 60),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                    }
                }
                if (summary.isNotBlank()) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onTogglePauseResume,
                    modifier = Modifier.testTag("mini_player_pause_resume")
                ) {
                    Icon(
                        imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = stringResource(
                            if (isPaused) R.string.action_resume else R.string.action_pause
                        ),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = onStopAll,
                    modifier = Modifier.testTag("mini_player_stop")
                ) {
                    Icon(
                        imageVector = Icons.Default.Stop,
                        contentDescription = stringResource(R.string.cd_stop_audio),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
