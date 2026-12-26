package com.brgvlabs.driftsound.ads

import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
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
import kotlin.math.roundToInt

private const val BANNER_RETRY_COOLDOWN_MS = 60_000L

private class ManagedBannerAd(
    val adView: AdView,
    val isDisposed: AtomicBoolean = AtomicBoolean(false),
    var hasAttemptedLoad: Boolean = false,
    var lastFailureElapsedMs: Long = 0L,
    var isPaused: Boolean = false,
    var attachListener: View.OnAttachStateChangeListener? = null
)

/**
 * Compact 50dp fixed banner strip placed cleanly above the bottom navigation bar.
 * Stays mounted while consent allows ads so switching tabs pauses instead of destroying
 * and re-requesting the banner, while collapsing smoothly to 0dp when hidden or unfilled.
 */
@Composable
fun AdBannerBar(
    canRequestAds: Boolean,
    visible: Boolean,
    modifier: Modifier = Modifier,
    adUnitId: String = BuildConfig.ADMOB_BANNER_ID
) {
    val canMount = canRequestAds && adUnitId.isNotBlank()
    if (!canMount) return

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isAdLoaded by remember(context, lifecycleOwner, adUnitId) { mutableStateOf(false) }

    val managedBanner = remember(context, lifecycleOwner, adUnitId) {
        val disposedFlag = AtomicBoolean(false)
        try {
            lateinit var holder: ManagedBannerAd
            val view = AdView(context).apply {
                setAdSize(AdSize.BANNER)
                this.adUnitId = adUnitId
                adListener = object : AdListener() {
                    override fun onAdLoaded() {
                        if (!disposedFlag.get()) {
                            holder.lastFailureElapsedMs = 0L
                            isAdLoaded = true
                        }
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        Log.w("AdBannerBar", "Banner failed to load: ${error.message}")
                        if (!disposedFlag.get()) {
                            holder.lastFailureElapsedMs = SystemClock.elapsedRealtime()
                            isAdLoaded = false
                        }
                    }
                }
            }
            holder = ManagedBannerAd(adView = view, isDisposed = disposedFlag)
            holder
        } catch (e: Exception) {
            Log.w("AdBannerBar", "Could not initialize banner ad view", e)
            null
        }
    } ?: return

    val adView = managedBanner.adView
    var isViewAttached by remember(managedBanner) { mutableStateOf(false) }
    var isLifecycleResumed by remember(managedBanner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    DisposableEffect(lifecycleOwner, managedBanner) {
        val observer = LifecycleEventObserver { _, event ->
            if (managedBanner.isDisposed.get()) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_RESUME -> isLifecycleResumed = true
                Lifecycle.Event.ON_PAUSE -> {
                    isLifecycleResumed = false
                    if (!managedBanner.isPaused) {
                        managedBanner.isPaused = true
                        try {
                            adView.pause()
                        } catch (_: Exception) {
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            managedBanner.isDisposed.set(true)
            lifecycleOwner.lifecycle.removeObserver(observer)
            managedBanner.attachListener?.let { listener ->
                try {
                    adView.removeOnAttachStateChangeListener(listener)
                } catch (_: Exception) {
                }
            }
            managedBanner.attachListener = null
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

    LaunchedEffect(managedBanner, visible, isViewAttached, isLifecycleResumed) {
        if (managedBanner.isDisposed.get()) return@LaunchedEffect
        if (visible && isLifecycleResumed) {
            if (managedBanner.isPaused) {
                managedBanner.isPaused = false
                try {
                    adView.resume()
                } catch (_: Exception) {
                }
            }
            val now = SystemClock.elapsedRealtime()
            val canRetryAfterFailure = managedBanner.lastFailureElapsedMs > 0L &&
                (now - managedBanner.lastFailureElapsedMs) >= BANNER_RETRY_COOLDOWN_MS
            if (isViewAttached && (!managedBanner.hasAttemptedLoad || (!isAdLoaded && canRetryAfterFailure))) {
                managedBanner.hasAttemptedLoad = true
                managedBanner.lastFailureElapsedMs = 0L
                try {
                    adView.loadAd(AdRequest.Builder().build())
                } catch (e: Exception) {
                    Log.w("AdBannerBar", "Banner loadAd failed", e)
                    managedBanner.lastFailureElapsedMs = SystemClock.elapsedRealtime()
                }
            }
        } else if (!managedBanner.isPaused) {
            managedBanner.isPaused = true
            try {
                adView.pause()
            } catch (_: Exception) {
            }
        }
    }

    val showStrip = isAdLoaded && visible
    val heightFraction by animateFloatAsState(
        targetValue = if (showStrip) 1f else 0f,
        label = "adBannerHeight"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val displayHeight = (placeable.height * heightFraction).roundToInt()
                layout(placeable.width, displayHeight) {
                    placeable.placeRelative(0, 0)
                }
            }
            .graphicsLayer { alpha = heightFraction }
            .background(MaterialTheme.colorScheme.background)
            .then(if (showStrip) Modifier.testTag("ad_banner_strip") else Modifier)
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
                    managedBanner.attachListener?.let { listener ->
                        adView.removeOnAttachStateChangeListener(listener)
                    }
                    val listener = object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {
                            if (!managedBanner.isDisposed.get()) {
                                isViewAttached = true
                            }
                        }

                        override fun onViewDetachedFromWindow(v: View) {
                            isViewAttached = false
                        }
                    }
                    managedBanner.attachListener = listener
                    adView.addOnAttachStateChangeListener(listener)
                    isViewAttached = adView.isAttachedToWindow
                    adView.visibility = if (visible) View.VISIBLE else View.INVISIBLE
                    adView.importantForAccessibility = if (showStrip) {
                        View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                    } else {
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    }
                    adView
                },
                update = { view ->
                    view.visibility = if (visible) View.VISIBLE else View.INVISIBLE
                    view.importantForAccessibility = if (showStrip) {
                        View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                    } else {
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    }
                },
                onRelease = { view ->
                    managedBanner.attachListener?.let { listener ->
                        try {
                            view.removeOnAttachStateChangeListener(listener)
                        } catch (_: Exception) {
                        }
                    }
                    managedBanner.attachListener = null
                    isViewAttached = false
                    (view.parent as? ViewGroup)?.removeView(view)
                }
            )
        }
    }
}
