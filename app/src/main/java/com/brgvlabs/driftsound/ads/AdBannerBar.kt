package com.brgvlabs.driftsound.ads

import android.util.Log
import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.brgvlabs.driftsound.BuildConfig
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import java.util.concurrent.atomic.AtomicBoolean

private class ManagedBannerAd(
    val adView: AdView,
    val isDisposed: AtomicBoolean = AtomicBoolean(false)
)

/**
 * Compact 50dp fixed banner strip placed cleanly above the bottom navigation bar.
 * Collapses smoothly to 0dp when offline, unfilled, unconsented, or when Studio Pass is active.
 */
@Composable
fun AdBannerBar(
    canRequestAds: Boolean,
    visible: Boolean,
    modifier: Modifier = Modifier,
    adUnitId: String = BuildConfig.ADMOB_BANNER_ID
) {
    val shouldMount = canRequestAds && visible && adUnitId.isNotBlank()
    if (!shouldMount) return

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isAdLoaded by remember(context, adUnitId) { mutableStateOf(false) }

    val managedBanner = remember(context, adUnitId) {
        val disposedFlag = AtomicBoolean(false)
        try {
            val view = AdView(context).apply {
                setAdSize(AdSize.BANNER)
                this.adUnitId = adUnitId
                adListener = object : AdListener() {
                    override fun onAdLoaded() {
                        if (!disposedFlag.get()) {
                            isAdLoaded = true
                        }
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        Log.w("AdBannerBar", "Banner failed to load: ${error.message}")
                        if (!disposedFlag.get()) {
                            isAdLoaded = false
                        }
                    }
                }
                loadAd(AdRequest.Builder().build())
            }
            ManagedBannerAd(adView = view, isDisposed = disposedFlag)
        } catch (e: Exception) {
            Log.w("AdBannerBar", "Could not initialize banner ad view", e)
            null
        }
    } ?: return

    val adView = managedBanner.adView

    DisposableEffect(lifecycleOwner, managedBanner) {
        val observer = LifecycleEventObserver { _, event ->
            if (managedBanner.isDisposed.get()) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_RESUME -> try {
                    adView.resume()
                } catch (_: Exception) {
                }
                Lifecycle.Event.ON_PAUSE -> try {
                    adView.pause()
                } catch (_: Exception) {
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            managedBanner.isDisposed.set(true)
            lifecycleOwner.lifecycle.removeObserver(observer)
            try {
                adView.adListener = object : AdListener() {}
            } catch (_: Exception) {
            }
            try {
                (adView.parent as? ViewGroup)?.removeView(adView)
            } catch (_: Exception) {
            }
            try {
                adView.destroy()
            } catch (_: Exception) {
            }
        }
    }

    AnimatedVisibility(
        visible = isAdLoaded,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .testTag("ad_banner_strip")
        ) {
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .height(50.dp),
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    factory = {
                        (adView.parent as? ViewGroup)?.removeView(adView)
                        adView
                    },
                    onRelease = { view ->
                        (view.parent as? ViewGroup)?.removeView(view)
                    }
                )
            }
        }
    }
}
