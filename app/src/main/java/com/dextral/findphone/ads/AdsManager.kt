package com.dextral.findphone.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.dextral.findphone.BuildConfig
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.ump.ConsentDebugSettings
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Frequency cap for interstitials: after at least [minActions] settings changes since the last ad
 * (or since install), and at most once per [minIntervalMs]. The alarm screen never shows one.
 */
class InterstitialPolicy(
    private val minActions: Int = 2,
    private val minIntervalMs: Long = 5 * 60_000L,
) {
    fun canShow(actionsSinceLastAd: Int, lastShownMs: Long, nowMs: Long): Boolean =
        actionsSinceLastAd >= minActions && (lastShownMs == 0L || nowMs - lastShownMs >= minIntervalMs)
}

/**
 * Consent (UMP), AdMob initialisation and the interstitial. Does nothing while ads are removed.
 *
 * Testing consent in the EU: put your device's hashed id (logcat prints "addTestDeviceHashedId(...)" when the
 * consent SDK runs) into [debugTestDeviceId] in a DEBUG build only. Debug builds use Google's test ad units.
 */
class AdsManager(
    context: Context,
    private val adsRemoved: () -> Boolean,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("ads", Context.MODE_PRIVATE)
    private val policy = InterstitialPolicy()
    private val initStarted = AtomicBoolean(false)
    private val consentInfo: ConsentInformation = UserMessagingPlatform.getConsentInformation(appContext)

    private val _ready = MutableStateFlow(false)

    /** True once consent allows ad requests and MobileAds is initialised. Banners wait for this. */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _privacyOptionsRequired = MutableStateFlow(false)

    /** True when the user must be able to reopen the consent form (shown as a Settings row). */
    val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired.asStateFlow()

    private var interstitial: InterstitialAd? = null
    private var loading = false

    /** Debug-only: hashed id of a test device for forcing the consent form. Leave null in release. */
    private val debugTestDeviceId: String? = null

    /** Call from MainActivity.onCreate. Gathers consent, then initialises ads. Idempotent. */
    fun start(activity: Activity) {
        val params = ConsentRequestParameters.Builder().apply {
            val testId = debugTestDeviceId
            if (BuildConfig.DEBUG && testId != null) {
                setConsentDebugSettings(ConsentDebugSettings.Builder(appContext).addTestDeviceHashedId(testId).build())
            }
        }.build()
        consentInfo.requestConsentInfoUpdate(
            activity, params,
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { error ->
                    if (error != null) Log.w(TAG, "consent form: ${error.message}")
                    onConsentResolved()
                }
            },
            { error ->
                Log.w(TAG, "consent update: ${error.message}")
                onConsentResolved()
            },
        )
        // Consent gathered in an earlier session allows immediate init.
        onConsentResolved()
    }

    private fun onConsentResolved() {
        _privacyOptionsRequired.value =
            consentInfo.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        if (consentInfo.canRequestAds()) initialize()
    }

    /** Reopens the consent / privacy-choices form (Settings). */
    fun showPrivacyOptions(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { error ->
            if (error != null) Log.w(TAG, "privacy options: ${error.message}")
            onConsentResolved()
        }
    }

    private fun initialize() {
        if (!initStarted.compareAndSet(false, true)) return
        Thread {
            MobileAds.initialize(appContext) {
                _ready.value = true
                if (!adsRemoved()) loadInterstitial()
            }
        }.start()
    }

    private fun loadInterstitial() {
        if (!_ready.value || loading || interstitial != null || adsRemoved()) return
        loading = true
        InterstitialAd.load(
            appContext, BuildConfig.AD_INTERSTITIAL_ID, AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    loading = false
                    interstitial = ad
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    loading = false
                    interstitial = null
                }
            },
        )
    }

    /**
     * Call (main thread) when the user leaves the settings screen after changing something. Never call it from the
     * alarm screen or while listening is being tuned. Counts the action and, if the frequency cap allows, shows an
     * interstitial; [onDone] runs after the ad is dismissed, or right away if none is shown.
     */
    fun onSettingsChanged(activity: Activity, onDone: () -> Unit) {
        val actions = prefs.getInt(KEY_ACTIONS, 0) + 1
        prefs.edit().putInt(KEY_ACTIONS, actions).apply()
        val ad = interstitial
        if (adsRemoved() || ad == null) {
            loadInterstitial()
            onDone()
            return
        }
        val now = System.currentTimeMillis()
        if (!policy.canShow(actions, prefs.getLong(KEY_LAST_SHOWN, 0L), now)) {
            onDone()
            return
        }
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                loadInterstitial()
                onDone()
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                loadInterstitial()
                onDone()
            }
        }
        prefs.edit().putLong(KEY_LAST_SHOWN, now).putInt(KEY_ACTIONS, 0).apply()
        interstitial = null
        ad.show(activity)
    }

    private companion object {
        const val TAG = "AdsManager"
        const val KEY_ACTIONS = "actions_since_ad"
        const val KEY_LAST_SHOWN = "last_interstitial_ms"
    }
}
