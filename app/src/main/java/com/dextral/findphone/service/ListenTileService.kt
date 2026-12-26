package com.dextral.findphone.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.dextral.findphone.MainActivity
import com.dextral.findphone.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Quick Settings tile: stop or resume listening from the shade. Starting goes through [MainActivity], because Android
 * 11+ only lets a microphone service start while the app is on screen.
 */
class ListenTileService : TileService() {
    private var watching: Job? = null

    override fun onStartListening() {
        watching = CoroutineScope(Dispatchers.Main.immediate).launch { ListenState.run.collect(::show) }
    }

    override fun onStopListening() {
        watching?.cancel()
        watching = null
    }

    override fun onClick() {
        when (ListenState.run.value) {
            RunState.Listening -> ListenService.stop(this)
            is RunState.Paused -> ListenService.resume(this)
            RunState.Idle -> if (isLocked) unlockAndRun { openAndStart() } else openAndStart()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated") // the replacement only exists from Android 14
    private fun openAndStart() {
        val open = Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_RESUME, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            startActivityAndCollapse(PendingIntent.getActivity(this, 8, open, flags))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(open)
        }
    }

    private fun show(run: RunState) {
        val tile = qsTile ?: return
        tile.state = if (run is RunState.Listening) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_label)
        val state = getString(
            when (run) {
                RunState.Listening -> R.string.tile_listening
                is RunState.Paused -> R.string.tile_paused
                RunState.Idle -> R.string.tile_off
            }
        )
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = state
        if (Build.VERSION.SDK_INT >= 30) tile.stateDescription = state
        tile.updateTile()
    }
}
