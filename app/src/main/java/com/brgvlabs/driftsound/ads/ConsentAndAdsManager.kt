package com.brgvlabs.driftsound.ads

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.brgvlabs.driftsound.BuildConfig
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates Google UMP privacy consent and lazy Mobile Ads SDK initialization.
 * Never requests ads before consent permits it and safely no-ops when ADMOB_APP_ID is blank.
 */
class ConsentAndAdsManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val consentInformation: ConsentInformation? by lazy {
        try {
            UserMessagingPlatform.getConsentInformation(appContext)
        } catch (e: Exception) {
            Log.w(TAG, "UMP ConsentInformation unavailable", e)
            null
        }
    }
    private val isMobileAdsInitializeCalled = AtomicBoolean(false)
    private val isMobileAdsInitialized = AtomicBoolean(false)
    private val isConsentUpdateInFlight = AtomicBoolean(false)
    private val hasCompletedConsentCheck = AtomicBoolean(false)
    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _canRequestAds = MutableStateFlow(false)
    val canRequestAds: StateFlow<Boolean> = _canRequestAds.asStateFlow()

    private val _isPrivacyOptionsRequired = MutableStateFlow(false)
    val isPrivacyOptionsRequired: StateFlow<Boolean> = _isPrivacyOptionsRequired.asStateFlow()

    fun gatherConsentAndInitAds(activity: Activity) {
        if (BuildConfig.ADMOB_APP_ID.isBlank() || activity.isFinishing || activity.isDestroyed) {
            if (BuildConfig.ADMOB_APP_ID.isBlank()) {
                _canRequestAds.value = false
                _isPrivacyOptionsRequired.value = false
            }
            return
        }

        val info = consentInformation ?: return

        // Always sync cached consent state so returning activities reflect current status immediately.
        try {
            updatePrivacyOptionsRequirement()
            if (info.canRequestAds()) {
                initializeMobileAdsIfNeeded()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not read cached consent state", e)
        }

        if (hasCompletedConsentCheck.get() || !isConsentUpdateInFlight.compareAndSet(false, true)) {
            return
        }

        val params = ConsentRequestParameters.Builder().build()

        try {
            info.requestConsentInfoUpdate(
                activity,
                params,
                {
                    runOnMain {
                        updatePrivacyOptionsRequirement()
                        if (activity.isFinishing || activity.isDestroyed) {
                            isConsentUpdateInFlight.set(false)
                            return@runOnMain
                        }
                        try {
                            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                                runOnMain {
                                    isConsentUpdateInFlight.set(false)
                                    hasCompletedConsentCheck.set(formError == null)
                                    if (formError != null) {
                                        Log.w(TAG, "Consent form notice: ${formError.message}")
                                    }
                                    updatePrivacyOptionsRequirement()
                                    if (info.canRequestAds()) {
                                        initializeMobileAdsIfNeeded()
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            isConsentUpdateInFlight.set(false)
                            Log.w(TAG, "Could not show consent form", e)
                        }
                    }
                },
                { requestError ->
                    runOnMain {
                        isConsentUpdateInFlight.set(false)
                        Log.w(TAG, "Consent info update failed: ${requestError.message}")
                        updatePrivacyOptionsRequirement()
                        if (info.canRequestAds()) {
                            initializeMobileAdsIfNeeded()
                        }
                    }
                }
            )
        } catch (e: Exception) {
            isConsentUpdateInFlight.set(false)
            Log.w(TAG, "Consent info update threw unexpectedly", e)
        }
    }

    fun showPrivacyOptionsForm(activity: Activity, onComplete: (String?) -> Unit = {}) {
        if (BuildConfig.ADMOB_APP_ID.isBlank() || activity.isFinishing || activity.isDestroyed) {
            onComplete(null)
            return
        }
        val info = consentInformation ?: run {
            onComplete("Consent unavailable")
            return
        }
        try {
            UserMessagingPlatform.showPrivacyOptionsForm(activity) { formError ->
                runOnMain {
                    updatePrivacyOptionsRequirement()
                    if (info.canRequestAds()) {
                        initializeMobileAdsIfNeeded()
                    } else {
                        _canRequestAds.value = false
                    }
                    onComplete(formError?.message)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not open privacy options form", e)
            onComplete(e.message)
        }
    }

    private fun updatePrivacyOptionsRequirement() {
        val info = consentInformation ?: run {
            _isPrivacyOptionsRequired.value = false
            return
        }
        _isPrivacyOptionsRequired.value = try {
            info.privacyOptionsRequirementStatus ==
                ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        } catch (_: Exception) {
            false
        }
    }

    private fun initializeMobileAdsIfNeeded() {
        if (BuildConfig.ADMOB_APP_ID.isBlank()) return
        val info = consentInformation ?: return
        if (isMobileAdsInitializeCalled.getAndSet(true)) {
            if (isMobileAdsInitialized.get()) {
                runOnMain {
                    _canRequestAds.value = runCatching { info.canRequestAds() }.getOrDefault(false)
                }
            }
            return
        }
        initScope.launch {
            try {
                MobileAds.initialize(appContext) {
                    isMobileAdsInitialized.set(true)
                    runOnMain {
                        _canRequestAds.value = runCatching { info.canRequestAds() }.getOrDefault(false)
                    }
                }
            } catch (err: Exception) {
                Log.e(TAG, "MobileAds initialization failed", err)
                isMobileAdsInitialized.set(false)
                isMobileAdsInitializeCalled.set(false)
            }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    companion object {
        private const val TAG = "ConsentAndAdsManager"

        @Volatile
        private var instance: ConsentAndAdsManager? = null

        fun getInstance(context: Context): ConsentAndAdsManager {
            return instance ?: synchronized(this) {
                instance ?: ConsentAndAdsManager(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }
}
