package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.dsp.NoiseGenerator
import com.example.dsp.NoiseType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("DriftSound", appName)
  }

  @Test
  fun `dsp noise generator produces valid wav file`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val wavFile = NoiseGenerator.getOrGenerateNoiseFile(context, NoiseType.WHITE)
    assertTrue(wavFile.exists())
    assertTrue(wavFile.length() > 44)
  }
}
