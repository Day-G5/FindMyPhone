package com.dextral.findphone

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.dextral.findphone.ui.AppRoot
import com.dextral.findphone.ui.FindPhoneTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val c = (application as FindPhoneApp).container
        c.billing.start()
        c.ads.start(this) // idempotent: gathers UMP consent, then initialises ads
        val resume = intent?.getBooleanExtra(EXTRA_RESUME, false) == true
        if (resume) intent?.removeExtra(EXTRA_RESUME)

        setContent {
            FindPhoneTheme {
                Surface(Modifier.fillMaxSize()) { AppRoot(c, this, resumeRequested = resume) }
            }
        }
    }

    companion object {
        /** Set by the "tap to resume listening" notification after a reboot. */
        const val EXTRA_RESUME = "resume_listening"
    }
}
