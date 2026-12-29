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
        val failureSignal = mutableStateOf(0)
        try {
            lateinit var holder: ManagedBannerAd
            val view = AdView(context).apply {
                val adaptiveSize = runCatching {
                    val metrics = context.resources.displayMetrics
                    val widthDp = ((metrics.widthPixels / metrics.density).toInt() - 24).coerceAtLeast(320)
                    // Prefer standard compact anchored height (~50-64dp) over taller large adaptive banners
                    @Suppress("DEPRECATION")
                    AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, widthDp)
                }.getOrDefault(AdSize.BANNER)
                setAdSize(adaptiveSize)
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
                            failureSignal.value++
                        }
                    }
                }
            }
            holder = ManagedBannerAd(adView = view, isDisposed = disposedFlag)
            holder to failureSignal
        } catch (e: Exception) {
            Log.w("AdBannerBar", "Could not initialize banner ad view", e)
            null
        }
    } ?: return

    val managed = managedBanner.first
    val failureCountState = managedBanner.second
    val adView = managed.adView
    var isViewAttached by remember(managed) { mutableStateOf(false) }
    var isLifecycleResumed by remember(managed) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    DisposableEffect(lifecycleOwner, managed) {
        val observer = LifecycleEventObserver { _, event ->
            if (managed.isDisposed.get()) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_RESUME -> isLifecycleResumed = true
                Lifecycle.Event.ON_PAUSE -> {
                    isLifecycleResumed = false
                    if (!managed.isPaused) {
                        managed.isPaused = true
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
            managed.isDisposed.set(true)
            lifecycleOwner.lifecycle.removeObserver(observer)
            managed.attachListener?.let { listener ->
                try {
                    adView.removeOnAttachStateChangeListener(listener)
                } catch (_: Exception) {
                }
            }
            managed.attachListener = null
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

    val failureCount = failureCountState.value
    LaunchedEffect(managed, visible, isViewAttached, isLifecycleResumed, isAdLoaded, failureCount) {
        if (managed.isDisposed.get()) return@LaunchedEffect
        if (visible && isLifecycleResumed) {
            if (managed.isPaused) {
                managed.isPaused = false
                try {
                    adView.resume()
                } catch (_: Exception) {
                }
            }
            if (isViewAttached && !isAdLoaded) {
                val now = SystemClock.elapsedRealtime()
                val lastFailure = managed.lastFailureElapsedMs
                val waitMs = if (managed.hasAttemptedLoad && lastFailure > 0L) {
                    (BANNER_RETRY_COOLDOWN_MS - (now - lastFailure)).coerceAtLeast(0L)
                } else if (managed.hasAttemptedLoad) {
                    return@LaunchedEffect
                } else {
                    0L
                }
                if (waitMs > 0L) {
                    kotlinx.coroutines.delay(waitMs)
                    if (managed.isDisposed.get() || !visible || !isLifecycleResumed || !isViewAttached || isAdLoaded) {
                        return@LaunchedEffect
                    }
                }
                managed.hasAttemptedLoad = true
                managed.lastFailureElapsedMs = 0L
                try {
                    adView.loadAd(AdRequest.Builder().build())
                } catch (e: Exception) {
                    Log.w("AdBannerBar", "Banner loadAd failed", e)
                    managed.lastFailureElapsedMs = SystemClock.elapsedRealtime()
                    failureCountState.value++
                }
            }
        } else if (!managed.isPaused) {
            managed.isPaused = true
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
    val bannerHeightDp = remember(adView) {
        (adView.adSize?.height?.takeIf { it > 0 } ?: 50).dp
    }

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
                .height(bannerHeightDp),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = {
                    (adView.parent as? ViewGroup)?.removeView(adView)
                    managed.attachListener?.let { listener ->
                        adView.removeOnAttachStateChangeListener(listener)
                    }
                    val listener = object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {
                            if (!managed.isDisposed.get()) {
                                isViewAttached = true
                            }
                        }

                        override fun onViewDetachedFromWindow(v: View) {
                            isViewAttached = false
                        }
                    }
                    managed.attachListener = listener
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
                    managed.attachListener?.let { listener ->
                        try {
                            view.removeOnAttachStateChangeListener(listener)
                        } catch (_: Exception) {
                        }
                    }
                    managed.attachListener = null
                    isViewAttached = false
                    (view.parent as? ViewGroup)?.removeView(view)
                }
            )
        }
    }
}
