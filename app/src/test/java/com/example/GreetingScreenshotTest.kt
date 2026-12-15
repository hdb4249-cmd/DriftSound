package com.example

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.example.data.model.SoundEntity
import com.example.ui.components.SoundCard
import com.example.ui.theme.DriftSoundTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel8, sdk = [36])
class GreetingScreenshotTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun sound_card_screenshot() {
    val sampleSound = SoundEntity(
      id = "dsp_pink_noise",
      displayName = "Warm Pink Noise",
      category = "Pink Noise",
      source = "generated",
      iconName = "blur_on",
      defaultVolume = 0.75f,
      isFavorite = true
    )

    composeTestRule.setContent {
      DriftSoundTheme {
        SoundCard(
          sound = sampleSound,
          isPlaying = true,
          currentVolume = 0.75f,
          onTogglePlay = {},
          onVolumeChange = {},
          onToggleFavorite = {}
        )
      }
    }

    composeTestRule.onRoot().captureRoboImage(filePath = "src/test/screenshots/sound_card.png")
  }
}
