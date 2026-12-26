package com.dextral.findphone

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.dextral.findphone.ui.AppRoot
import com.dextral.findphone.ui.FindPhoneTheme

class MainActivity : ComponentActivity() {
    /** Counts taps on "resume listening" notifications and the Quick Settings tile. */
    private var startRequests by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val c = (application as FindPhoneApp).container
        c.billing.start()
        c.ads.start(this) // idempotent: gathers UMP consent, then initialises ads
        if (savedInstanceState == null) takeStartRequest(intent)

        setContent {
            FindPhoneTheme {
                Surface(Modifier.fillMaxSize()) { AppRoot(c, this, startRequest = startRequests) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeStartRequest(intent)
    }

    private fun takeStartRequest(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_RESUME, false) != true) return
        intent.removeExtra(EXTRA_RESUME)
        // Reopening from Recents replays the old intent, extra included: that is not a new request, and must not turn
        // listening back on after the user stopped it.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        startRequests++
    }

    companion object {
        /** Asks the app to start listening as soon as it is on screen. */
        const val EXTRA_RESUME = "resume_listening"
    }
}
