package com.dextral.findphone

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dextral.findphone.service.ListenService
import com.dextral.findphone.service.ListenState

/** Full-screen "Found it!" over the lock screen. Deliberately has no ads and no other controls. */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else { // Android 8.0 only has the window flags; the methods above would crash there
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            val ringing by ListenState.ringing.collectAsState()
            // Alarm ended by itself (auto-stop) or from the notification: close this screen.
            LaunchedEffect(ringing) { if (!ringing) finish() }
            val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
                initialValue = 0.85f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(500), RepeatMode.Reverse), label = "p",
            )
            Column(
                Modifier.fillMaxSize().background(Color(0xFFD84315)).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.found_it), color = Color.White, fontSize = (56 * pulse).sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(stringResource(R.string.alarm_ringing), color = Color.White, fontSize = 20.sp, modifier = Modifier.padding(top = 8.dp, bottom = 48.dp))
                Button(
                    onClick = { ListenService.stopAlarm(this@AlarmActivity); finish() },
                    modifier = Modifier.fillMaxWidth().height(160.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFFD84315)),
                ) { Text(stringResource(R.string.alarm_stop), fontSize = 44.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}
