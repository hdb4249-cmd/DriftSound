package com.brgvlabs.driftsound.ads

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.brgvlabs.driftsound.BuildConfig
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.min

/**
 * Manages preloading and showing Rewarded Video ads for the 24-hour Studio Pass.
 * All SDK calls are confined to the Android Main thread with exponential backoff on load failure.
 */
class RewardedAdManager(
    context: Context,
    private val adUnitId: String = BuildConfig.ADMOB_REWARDED_ID
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var rewardedAd: RewardedAd? = null
    private var canRequestAdsFlag: Boolean = false
    private var isReleased: Boolean = false
    private var retryAttempt: Int = 0
    private var pendingRetryRunnable: Runnable? = null

    private val _isAdReady = MutableStateFlow(false)
    val isAdReady: StateFlow<Boolean> = _isAdReady.asStateFlow()

    private val _isLoadingAd = MutableStateFlow(false)
    val isLoadingAd: StateFlow<Boolean> = _isLoadingAd.asStateFlow()

    private val _isShowingAd = MutableStateFlow(false)
    val isShowingAd: StateFlow<Boolean> = _isShowingAd.asStateFlow()

    fun updateCanRequestAds(canRequest: Boolean) {
        runOnMain {
            if (isReleased) return@runOnMain
            canRequestAdsFlag = canRequest
            if (canRequest) {
                preloadAdIfNeeded()
            } else {
                cancelPendingRetry()
                rewardedAd = null
                _isAdReady.value = false
                _isLoadingAd.value = false
            }
        }
    }

    fun preloadAdIfNeeded() {
        runOnMain {
            if (isReleased || !canRequestAdsFlag || adUnitId.isBlank()) return@runOnMain
            if (rewardedAd != null || _isLoadingAd.value || _isShowingAd.value) return@runOnMain

            cancelPendingRetry()
            _isLoadingAd.value = true

            try {
                val request = AdRequest.Builder().build()
                RewardedAd.load(
                    appContext,
                    adUnitId,
                    request,
                    object : RewardedAdLoadCallback() {
                        override fun onAdLoaded(ad: RewardedAd) {
                            runOnMain {
                                if (isReleased) return@runOnMain
                                rewardedAd = ad
                                retryAttempt = 0
                                _isLoadingAd.value = false
                                _isAdReady.value = true
                            }
                        }

                        override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                            runOnMain {
                                Log.w(TAG, "Rewarded ad failed to load: ${loadAdError.message}")
                                if (isReleased) return@runOnMain
                                rewardedAd = null
                                _isLoadingAd.value = false
                                _isAdReady.value = false
                                scheduleRetry()
                            }
                        }
                    }
                )
            } catch (e: Exception) {
                Log.w(TAG, "Rewarded ad load threw unexpectedly", e)
                rewardedAd = null
                _isLoadingAd.value = false
                _isAdReady.value = false
                scheduleRetry()
            }
        }
    }

    fun showRewardedAd(
        activity: Activity,
        onRewardEarned: () -> Unit,
        onUnavailable: () -> Unit,
        onDismissed: () -> Unit = {}
    ) {
        runOnMain {
            if (isReleased || !canRequestAdsFlag || adUnitId.isBlank() || activity.isFinishing || activity.isDestroyed) {
                onUnavailable()
                return@runOnMain
            }

            val adToShow = rewardedAd
            if (adToShow == null) {
                preloadAdIfNeeded()
                onUnavailable()
                return@runOnMain
            }

            var rewardGranted = false
            rewardedAd = null
            _isAdReady.value = false
            _isShowingAd.value = true

            // User explicitly tapped to watch a rewarded video; unmute ad playback while OS transient
            // audio focus cleanly pauses DriftSound's ambient audio until dismissal.
            runCatching { MobileAds.setAppMuted(false) }

            adToShow.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() {
                    runOnMain {
                        _isShowingAd.value = false
                        if (!isReleased) {
                            preloadAdIfNeeded()
                            onDismissed()
                        }
                    }
                }

                override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                    runOnMain {
                        Log.w(TAG, "Rewarded ad failed to show: ${adError.message}")
                        _isShowingAd.value = false
                        if (!isReleased) {
                            preloadAdIfNeeded()
                            onUnavailable()
                        }
                    }
                }
            }

            try {
                adToShow.show(activity) {
                    runOnMain {
                        if (!isReleased && !rewardGranted) {
                            rewardGranted = true
                            onRewardEarned()
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Rewarded ad show threw unexpectedly", e)
                _isShowingAd.value = false
                preloadAdIfNeeded()
                onUnavailable()
            }
        }
    }

    fun release() {
        runOnMain {
            isReleased = true
            cancelPendingRetry()
            rewardedAd = null
            _isAdReady.value = false
            _isLoadingAd.value = false
            _isShowingAd.value = false
        }
    }

    private fun scheduleRetry() {
        cancelPendingRetry()
        if (isReleased || !canRequestAdsFlag || adUnitId.isBlank()) return
        val delayMs = min(INITIAL_RETRY_MS shl retryAttempt.coerceAtMost(5), MAX_RETRY_MS)
        retryAttempt++
        val runnable = Runnable {
            pendingRetryRunnable = null
            preloadAdIfNeeded()
        }
        pendingRetryRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelPendingRetry() {
        pendingRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRetryRunnable = null
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private companion object {
        const val TAG = "RewardedAdManager"
        const val INITIAL_RETRY_MS = 10_000L
        const val MAX_RETRY_MS = 5 * 60_000L
    }
}
