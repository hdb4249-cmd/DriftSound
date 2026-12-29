package com.brgvlabs.driftsound.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.brgvlabs.driftsound.ads.StudioPassPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.sleepSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "driftsound_sleep_settings"
)

enum class SleepGradientTheme(val label: String) {
    MIDNIGHT_AURORA("Midnight Aurora"),
    DEEP_ABYSS("Deep Abyss"),
    WARM_EMBER("Warm Ember"),
    LUNAR_INDIGO("Lunar Indigo")
}

const val MAX_WARM_EYE_CARE_TINT = 0.65f

data class SleepAppearanceSettings(
    val oledPureBlack: Boolean = true,
    val nightBrightness: Float = 0.85f,
    val warmEyeCareTint: Float = 0.20f,
    val animatedGradientEnabled: Boolean = true,
    val gradientTheme: SleepGradientTheme = SleepGradientTheme.MIDNIGHT_AURORA,
    val visualSceneName: String = "AUTO",
    val visualIntensity: Float = 0.85f,
    val breathingGuideEnabled: Boolean = false,
    val showPhotoBackdrop: Boolean = false,
    val userMasterVolume: Float = 1.0f,
    val timerFadeOutSeconds: Int = 30,
    val pauseTimerWhenAudioPaused: Boolean = true,
    val synthWaveLfoEnabled: Boolean = false
)

class SleepPreferencesStore(private val context: Context) {

    private object Keys {
        val OLED_PURE_BLACK = booleanPreferencesKey("oled_pure_black")
        val NIGHT_BRIGHTNESS = floatPreferencesKey("night_brightness")
        val WARM_EYE_CARE_TINT = floatPreferencesKey("warm_eye_care_tint")
        val ANIMATED_GRADIENT = booleanPreferencesKey("animated_gradient")
        val GRADIENT_THEME = stringPreferencesKey("gradient_theme")
        val VISUAL_SCENE = stringPreferencesKey("visual_scene")
        val VISUAL_INTENSITY = floatPreferencesKey("visual_intensity")
        val BREATHING_GUIDE_ENABLED = booleanPreferencesKey("breathing_guide_enabled")
        val SHOW_PHOTO_BACKDROP = booleanPreferencesKey("show_photo_backdrop")
        val USER_MASTER_VOLUME = floatPreferencesKey("user_master_volume")
        val TIMER_FADE_OUT_SECONDS = androidx.datastore.preferences.core.intPreferencesKey("timer_fade_out_seconds")
        val PAUSE_TIMER_WHEN_PAUSED = booleanPreferencesKey("pause_timer_when_paused")
        val SYNTH_WAVE_LFO_ENABLED = booleanPreferencesKey("synth_wave_lfo_enabled")
        val NOTIFICATION_PROMPT_SHOWN = booleanPreferencesKey("notification_prompt_shown")
        val STUDIO_PASS_UNTIL_MILLIS = longPreferencesKey("studio_pass_until_millis")
    }

    val settingsFlow: Flow<SleepAppearanceSettings> = context.sleepSettingsDataStore.data
        .catch {
            emit(androidx.datastore.preferences.core.emptyPreferences())
        }
        .map { prefs ->
            val themeName = prefs[Keys.GRADIENT_THEME] ?: SleepGradientTheme.MIDNIGHT_AURORA.name
            val theme = runCatching { SleepGradientTheme.valueOf(themeName) }
                .getOrDefault(SleepGradientTheme.MIDNIGHT_AURORA)
            val rawBrightness = prefs[Keys.NIGHT_BRIGHTNESS]
            val rawWarmTint = prefs[Keys.WARM_EYE_CARE_TINT]
            val rawIntensity = prefs[Keys.VISUAL_INTENSITY]
            val rawMasterVol = prefs[Keys.USER_MASTER_VOLUME]
            val rawFadeSec = prefs[Keys.TIMER_FADE_OUT_SECONDS] ?: 30
            SleepAppearanceSettings(
                oledPureBlack = prefs[Keys.OLED_PURE_BLACK] ?: true,
                nightBrightness = (rawBrightness?.takeIf { it.isFinite() } ?: 0.85f).coerceIn(0.15f, 1.0f),
                warmEyeCareTint = (rawWarmTint?.takeIf { it.isFinite() } ?: 0.20f).coerceIn(0.0f, MAX_WARM_EYE_CARE_TINT),
                animatedGradientEnabled = prefs[Keys.ANIMATED_GRADIENT] ?: true,
                gradientTheme = theme,
                visualSceneName = prefs[Keys.VISUAL_SCENE]?.takeIf { it.isNotBlank() } ?: "AUTO",
                visualIntensity = (rawIntensity?.takeIf { it.isFinite() } ?: 0.85f).coerceIn(0.15f, 1.0f),
                breathingGuideEnabled = prefs[Keys.BREATHING_GUIDE_ENABLED] ?: false,
                showPhotoBackdrop = prefs[Keys.SHOW_PHOTO_BACKDROP] ?: false,
                userMasterVolume = (rawMasterVol?.takeIf { it.isFinite() } ?: 1.0f).coerceIn(0.0f, 1.0f),
                timerFadeOutSeconds = rawFadeSec.coerceIn(15, 120),
                pauseTimerWhenAudioPaused = prefs[Keys.PAUSE_TIMER_WHEN_PAUSED] ?: true,
                synthWaveLfoEnabled = prefs[Keys.SYNTH_WAVE_LFO_ENABLED] ?: false
            )
        }

    val studioPassUntilMillisFlow: Flow<Long> = context.sleepSettingsDataStore.data
        .catch {
            emit(androidx.datastore.preferences.core.emptyPreferences())
        }
        .map { prefs ->
            val raw = prefs[Keys.STUDIO_PASS_UNTIL_MILLIS] ?: 0L
            StudioPassPolicy.clampStudioPassUntil(raw, System.currentTimeMillis())
        }

    suspend fun setOledPureBlack(enabled: Boolean) {
        context.sleepSettingsDataStore.edit { it[Keys.OLED_PURE_BLACK] = enabled }
    }

    suspend fun setNightBrightness(brightness: Float) {
        if (!brightness.isFinite()) return
        context.sleepSettingsDataStore.edit {
            it[Keys.NIGHT_BRIGHTNESS] = brightness.coerceIn(0.15f, 1.0f)
        }
    }

    suspend fun setWarmEyeCareTint(tint: Float) {
        if (!tint.isFinite()) return
        context.sleepSettingsDataStore.edit {
            it[Keys.WARM_EYE_CARE_TINT] = tint.coerceIn(0.0f, MAX_WARM_EYE_CARE_TINT)
        }
    }

    suspend fun setAnimatedGradientEnabled(enabled: Boolean) {
        context.sleepSettingsDataStore.edit { it[Keys.ANIMATED_GRADIENT] = enabled }
    }

    suspend fun setGradientTheme(theme: SleepGradientTheme) {
        context.sleepSettingsDataStore.edit { it[Keys.GRADIENT_THEME] = theme.name }
    }

    suspend fun setVisualSceneName(sceneName: String) {
        context.sleepSettingsDataStore.edit { it[Keys.VISUAL_SCENE] = sceneName }
    }

    suspend fun setVisualIntensity(intensity: Float) {
        if (!intensity.isFinite()) return
        context.sleepSettingsDataStore.edit {
            it[Keys.VISUAL_INTENSITY] = intensity.coerceIn(0.15f, 1.0f)
        }
    }

    suspend fun setBreathingGuideEnabled(enabled: Boolean) {
        context.sleepSettingsDataStore.edit { it[Keys.BREATHING_GUIDE_ENABLED] = enabled }
    }

    suspend fun setShowPhotoBackdrop(enabled: Boolean) {
        context.sleepSettingsDataStore.edit { it[Keys.SHOW_PHOTO_BACKDROP] = enabled }
    }

    suspend fun setUserMasterVolume(volume: Float) {
        if (!volume.isFinite()) return
        context.sleepSettingsDataStore.edit {
            it[Keys.USER_MASTER_VOLUME] = volume.coerceIn(0.0f, 1.0f)
        }
    }

    suspend fun setTimerFadeOutSeconds(seconds: Int) {
        context.sleepSettingsDataStore.edit {
            it[Keys.TIMER_FADE_OUT_SECONDS] = seconds.coerceIn(15, 120)
        }
    }

    suspend fun setPauseTimerWhenAudioPaused(enabled: Boolean) {
        context.sleepSettingsDataStore.edit {
            it[Keys.PAUSE_TIMER_WHEN_PAUSED] = enabled
        }
    }

    suspend fun setSynthWaveLfoEnabled(enabled: Boolean) {
        context.sleepSettingsDataStore.edit {
            it[Keys.SYNTH_WAVE_LFO_ENABLED] = enabled
        }
    }

    suspend fun grantStudioPass24Hours(nowMillis: Long = System.currentTimeMillis()): Long {
        val grantedUntil = StudioPassPolicy.computeGrantedPassUntil(nowMillis)
        context.sleepSettingsDataStore.edit {
            it[Keys.STUDIO_PASS_UNTIL_MILLIS] = grantedUntil
        }
        return grantedUntil
    }

    suspend fun hasShownNotificationPrompt(): Boolean {
        return context.sleepSettingsDataStore.data
            .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
            .first()[Keys.NOTIFICATION_PROMPT_SHOWN] ?: false
    }

    suspend fun markNotificationPromptShown() {
        context.sleepSettingsDataStore.edit { it[Keys.NOTIFICATION_PROMPT_SHOWN] = true }
    }
}
