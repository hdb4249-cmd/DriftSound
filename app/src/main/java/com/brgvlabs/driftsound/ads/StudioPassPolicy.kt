package com.brgvlabs.driftsound.ads

import com.brgvlabs.driftsound.data.preferences.SleepGradientTheme
import kotlin.math.ceil

object StudioPassPolicy {
    const val STUDIO_PASS_DURATION_MILLIS: Long = 24L * 60L * 60L * 1000L
    const val FREE_SAVED_SLOT_LIMIT: Int = 1

    val FREE_SLEEP_TIMER_MINUTES: Set<Int> = setOf(15, 30, 45, 60)
    val ALL_SLEEP_TIMER_MINUTES: List<Int> = listOf(15, 30, 45, 60, 90, 120, 480)

    /**
     * Prevents rolling the device clock backward to stretch a 24-hour Studio Pass indefinitely.
     * Any timestamp expired or beyond now + 24h is clamped safely.
     */
    fun clampStudioPassUntil(storedUntilMillis: Long, nowMillis: Long): Long {
        if (storedUntilMillis <= nowMillis) return 0L
        return minOf(storedUntilMillis, nowMillis + STUDIO_PASS_DURATION_MILLIS)
    }

    fun computeGrantedPassUntil(nowMillis: Long): Long {
        return nowMillis + STUDIO_PASS_DURATION_MILLIS
    }

    fun remainingStudioPassMillis(storedUntilMillis: Long, nowMillis: Long): Long {
        val clamped = clampStudioPassUntil(storedUntilMillis, nowMillis)
        return (clamped - nowMillis).coerceAtLeast(0L)
    }

    fun isStudioPassActive(storedUntilMillis: Long, nowMillis: Long): Boolean {
        return remainingStudioPassMillis(storedUntilMillis, nowMillis) > 0L
    }

    fun isSleepTimerLocked(minutes: Int, isPassActive: Boolean): Boolean {
        return !isPassActive && minutes !in FREE_SLEEP_TIMER_MINUTES
    }

    fun canSaveAdditionalSlot(existingCount: Int, isPassActive: Boolean): Boolean {
        return isPassActive || existingCount < FREE_SAVED_SLOT_LIMIT
    }

    fun isThemeLocked(theme: SleepGradientTheme, isPassActive: Boolean): Boolean {
        return !isPassActive && theme != SleepGradientTheme.MIDNIGHT_AURORA
    }

    fun isPhotoBackdropLocked(isPassActive: Boolean): Boolean {
        return !isPassActive
    }

    fun formatRemainingCompact(remainingMillis: Long): String {
        if (remainingMillis <= 0L) return "0m"
        val totalMinutes = ceil(remainingMillis / 60_000.0).toLong().coerceAtLeast(1L)
        return if (totalMinutes >= 60L) {
            val hours = totalMinutes / 60L
            "${hours}h"
        } else {
            "${totalMinutes}m"
        }
    }
}
