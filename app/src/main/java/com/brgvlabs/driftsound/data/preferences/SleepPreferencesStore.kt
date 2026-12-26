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
    val gradientTheme: SleepGradientTheme = SleepGradientTheme.MIDNIGHT_AURORA
)

class SleepPreferencesStore(private val context: Context) {

    private object Keys {
        val OLED_PURE_BLACK = booleanPreferencesKey("oled_pure_black")
        val NIGHT_BRIGHTNESS = floatPreferencesKey("night_brightness")
        val WARM_EYE_CARE_TINT = floatPreferencesKey("warm_eye_care_tint")
        val ANIMATED_GRADIENT = booleanPreferencesKey("animated_gradient")
        val GRADIENT_THEME = stringPreferencesKey("gradient_theme")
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
            SleepAppearanceSettings(
                oledPureBlack = prefs[Keys.OLED_PURE_BLACK] ?: true,
                nightBrightness = (rawBrightness?.takeIf { it.isFinite() } ?: 0.85f).coerceIn(0.15f, 1.0f),
                warmEyeCareTint = (rawWarmTint?.takeIf { it.isFinite() } ?: 0.20f).coerceIn(0.0f, MAX_WARM_EYE_CARE_TINT),
                animatedGradientEnabled = prefs[Keys.ANIMATED_GRADIENT] ?: true,
                gradientTheme = theme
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
