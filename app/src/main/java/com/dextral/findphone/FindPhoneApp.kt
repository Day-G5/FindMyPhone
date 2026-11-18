package com.dextral.findphone

import android.app.Application
import android.content.Context
import com.dextral.findphone.ads.AdsManager
import com.dextral.findphone.billing.BillingManager
import com.dextral.findphone.data.Prefs
import com.dextral.findphone.data.SampleStore

/** Manual DI container: everything is created lazily, once. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val prefs: Prefs by lazy { Prefs(appContext) }
    val samples: SampleStore by lazy { SampleStore(appContext) }
    val billing: BillingManager by lazy { BillingManager(appContext) }
    val ads: AdsManager by lazy { AdsManager(appContext) { billing.adsRemoved.value } }
}

class FindPhoneApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
