package com.brgvlabs.driftsound.ads

import android.app.Activity
import android.content.Context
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
class ConsentAndAdsManager(context: Context) {

    private val appContext = context.applicationContext
    private val consentInformation: ConsentInformation =
        UserMessagingPlatform.getConsentInformation(appContext)
    private val isMobileAdsInitializeCalled = AtomicBoolean(false)
    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _canRequestAds = MutableStateFlow(false)
    val canRequestAds: StateFlow<Boolean> = _canRequestAds.asStateFlow()

    private val _isPrivacyOptionsRequired = MutableStateFlow(false)
    val isPrivacyOptionsRequired: StateFlow<Boolean> = _isPrivacyOptionsRequired.asStateFlow()

    fun gatherConsentAndInitAds(activity: Activity) {
        if (BuildConfig.ADMOB_APP_ID.isBlank()) {
            _canRequestAds.value = false
            _isPrivacyOptionsRequired.value = false
            return
        }

        val params = ConsentRequestParameters.Builder().build()

        consentInformation.requestConsentInfoUpdate(
            activity,
            params,
            {
                updatePrivacyOptionsRequirement()
                if (activity.isFinishing || activity.isDestroyed) return@requestConsentInfoUpdate
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                    if (formError != null) {
                        Log.w(TAG, "Consent form notice: ${formError.message}")
                    }
                    updatePrivacyOptionsRequirement()
                    if (consentInformation.canRequestAds()) {
                        initializeMobileAdsIfNeeded()
                    }
                }
            },
            { requestError ->
                Log.w(TAG, "Consent info update failed: ${requestError.message}")
                updatePrivacyOptionsRequirement()
                if (consentInformation.canRequestAds()) {
                    initializeMobileAdsIfNeeded()
                }
            }
        )

        // Allow cached consent from a prior session to initialize immediately while update runs.
        updatePrivacyOptionsRequirement()
        if (consentInformation.canRequestAds()) {
            initializeMobileAdsIfNeeded()
        }
    }

    fun showPrivacyOptionsForm(activity: Activity, onComplete: (String?) -> Unit = {}) {
        if (activity.isFinishing || activity.isDestroyed) {
            onComplete(null)
            return
        }
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { formError ->
            updatePrivacyOptionsRequirement()
            if (consentInformation.canRequestAds()) {
                initializeMobileAdsIfNeeded()
            } else {
                _canRequestAds.value = false
            }
            onComplete(formError?.message)
        }
    }

    private fun updatePrivacyOptionsRequirement() {
        _isPrivacyOptionsRequired.value =
            consentInformation.privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    private fun initializeMobileAdsIfNeeded() {
        if (BuildConfig.ADMOB_APP_ID.isBlank()) return
        if (isMobileAdsInitializeCalled.getAndSet(true)) {
            _canRequestAds.value = consentInformation.canRequestAds()
            return
        }
        initScope.launch {
            runCatching {
                MobileAds.initialize(appContext) {
                    _canRequestAds.value = consentInformation.canRequestAds()
                }
            }.onFailure { err ->
                Log.e(TAG, "MobileAds initialization failed", err)
                isMobileAdsInitializeCalled.set(false)
            }
        }
    }

    private companion object {
        const val TAG = "ConsentAndAdsManager"
    }
}
