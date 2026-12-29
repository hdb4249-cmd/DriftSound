package com.brgvlabs.driftsound

import com.brgvlabs.driftsound.ui.components.SplashTimings
import com.brgvlabs.driftsound.ui.components.effectiveSplashFontScaleFactor
import com.brgvlabs.driftsound.ui.components.shouldShowSplashForLaunch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashSequenceTest {

    @Test
    fun splashTotalDuration_staysWithinBudget() {
        assertTrue(SplashTimings.TOTAL_SPLASH_MS <= 2500f)
        assertEquals(2400f, SplashTimings.TOTAL_SPLASH_MS, 0.01f)
    }

    @Test
    fun splashPhases_haveValidOrderAndOverlap() {
        assertTrue(SplashTimings.STUDIO_FADE_OUT_START_MS > 0f)
        assertTrue(SplashTimings.STUDIO_FADE_OUT_END_MS > SplashTimings.STUDIO_FADE_OUT_START_MS)
        assertTrue(SplashTimings.APP_FADE_IN_START_MS <= SplashTimings.STUDIO_FADE_OUT_END_MS)
        assertTrue(SplashTimings.APP_FADE_IN_END_MS > SplashTimings.APP_FADE_IN_START_MS)
        assertTrue(SplashTimings.APP_EXIT_START_MS > SplashTimings.APP_FADE_IN_END_MS)
        assertEquals(SplashTimings.TOTAL_SPLASH_MS, SplashTimings.APP_EXIT_END_MS, 0.01f)
    }

    @Test
    fun shouldShowSplashForLaunch_skipsOnNotificationOrRestoredState() {
        assertTrue(shouldShowSplashForLaunch(fromNotification = false, isStateRestored = false))
        assertFalse(shouldShowSplashForLaunch(fromNotification = true, isStateRestored = false))
        assertFalse(shouldShowSplashForLaunch(fromNotification = false, isStateRestored = true))
        assertFalse(shouldShowSplashForLaunch(fromNotification = true, isStateRestored = true))
    }

    @Test
    fun effectiveSplashFontScaleFactor_preservesNormalAndCapsLargeScales() {
        assertEquals(1.0f, effectiveSplashFontScaleFactor(0.85f), 0.001f)
        assertEquals(1.0f, effectiveSplashFontScaleFactor(1.0f), 0.001f)
        assertEquals(1.0f, effectiveSplashFontScaleFactor(1.3f), 0.001f)
        // At 2.0x system font scale, effective rendered size is capped at 1.35x.
        assertEquals(1.35f, 2.0f * effectiveSplashFontScaleFactor(2.0f), 0.001f)
    }
}
