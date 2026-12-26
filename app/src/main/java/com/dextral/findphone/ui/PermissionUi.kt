package com.dextral.findphone.ui

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dextral.findphone.R
import com.dextral.findphone.permissions.PermState

/** A permission as the UI shows it: what state it is in and the two actions that can change it. */
data class PermUi(
    val state: PermState,
    val onAllow: () -> Unit,
    val onSettings: () -> Unit,
    /** False when the platform has no runtime dialog at all (notifications before Android 13), so asking again is pointless. */
    val canAsk: Boolean = true,
)

/**
 * Home screen card for a missing permission. [urgent] marks the ones that stop the app working (the microphone) so
 * they stand out from the ones that only cost the user control (notifications).
 */
@Composable
fun PermissionCard(title: String, body: String, allowLabel: String, perm: PermUi, urgent: Boolean) {
    val blocked = perm.state == PermState.BLOCKED
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        colors = if (urgent) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
        else CardDefaults.cardColors(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(onClick = if (blocked) perm.onSettings else perm.onAllow) {
                    Text(if (blocked) stringResource(R.string.open_settings) else allowLabel)
                }
                // "Ask again" stays available because Android 11+ revokes permissions of long-unused apps, which can
                // leave a stale "blocked" verdict while the system would still show the dialog.
                if (blocked && perm.canAsk) TextButton(onClick = perm.onAllow) { Text(stringResource(R.string.ask_again)) }
            }
        }
    }
}

/** Settings row: the same information in one compact block, for the Access tab. */
@Composable
fun PermissionRow(title: String, note: String, perm: PermUi, allowLabel: String) {
    val blocked = perm.state == PermState.BLOCKED
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(
                when (perm.state) {
                    PermState.GRANTED -> R.string.perm_allowed
                    PermState.CAN_ASK -> R.string.perm_not_allowed
                    PermState.BLOCKED -> R.string.perm_blocked
                }
            ),
            style = MaterialTheme.typography.bodyLarge,
            color = if (perm.state == PermState.GRANTED) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        Text(note, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp))
        if (perm.state != PermState.GRANTED) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                Button(onClick = if (blocked) perm.onSettings else perm.onAllow) {
                    Text(if (blocked) stringResource(R.string.open_settings) else allowLabel)
                }
                if (blocked && perm.canAsk) TextButton(onClick = perm.onAllow) { Text(stringResource(R.string.ask_again)) }
            }
        }
    }
}

/**
 * Full-screen-intent state (Android 14+), re-read on resume because the user grants it in the system settings. Below
 * Android 14 there is no such restriction, so it always reports true.
 */
@Composable
fun fullScreenAllowed(ctx: Context): Boolean {
    if (Build.VERSION.SDK_INT < 34) return true
    val manager = ctx.getSystemService(NotificationManager::class.java)
    var allowed by remember { mutableStateOf(manager.canUseFullScreenIntent()) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allowed = manager.canUseFullScreenIntent()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return allowed
}
