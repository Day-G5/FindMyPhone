package com.dextral.findphone.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.dextral.findphone.AppContainer
import com.dextral.findphone.ads.BannerAd
import com.dextral.findphone.service.ListenService
import com.dextral.findphone.service.ListenState
import com.dextral.findphone.service.RunState

enum class Screen { HOME, TEST, SAMPLES, SETTINGS, SETTINGS_HUB, BATTERY }

fun hasMic(c: android.content.Context) =
    ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

@Composable
fun AppRoot(c: AppContainer, activity: ComponentActivity, resumeRequested: Boolean) {
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    val ctx = LocalContext.current
    val settings by c.prefs.settings.collectAsState()
    val run by ListenState.run.collectAsState()
    val adsReady by c.ads.ready.collectAsState()
    val adsRemoved by c.billing.adsRemoved.collectAsState()
    var settingsAtEntry by remember { mutableStateOf(settings) }

    // Starting the microphone service must follow a user action in the foreground: this is called from a button tap.
    fun startListening() {
        if (!settings.anyMode) return
        ListenService.start(ctx)
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.RECORD_AUDIO] == true || hasMic(ctx)) startListening()
    }
    val requestAndStart: () -> Unit = {
        val perms = buildList {
            if (!hasMic(ctx)) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (perms.isEmpty() || hasMic(ctx) && Build.VERSION.SDK_INT < 33) startListening()
        else permLauncher.launch(perms.toTypedArray())
    }

    // The "tap to resume listening" notification after a reboot lands here: the user opened the app, so starting is allowed.
    LaunchedEffect(resumeRequested) {
        if (resumeRequested && hasMic(ctx) && run is RunState.Idle) startListening()
    }

    fun leaveSettings() {
        val changed = c.prefs.settings.value != settingsAtEntry
        if (changed) c.ads.onSettingsChanged(activity) { screen = Screen.SETTINGS_HUB } else screen = Screen.SETTINGS_HUB
    }

    fun navigate(target: Screen) {
        if (target == Screen.SETTINGS) settingsAtEntry = settings
        screen = target
    }

    BackHandler(enabled = screen != Screen.HOME) {
        when (screen) {
            Screen.SETTINGS -> leaveSettings()
            Screen.SAMPLES -> screen = Screen.HOME // opened from the "My own sound" card
            Screen.SETTINGS_HUB -> screen = Screen.HOME
            else -> screen = Screen.SETTINGS_HUB // Test / Battery are opened from the hub
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.weight(1f)) {
            when (screen) {
                Screen.HOME -> HomeScreen(
                    c, run, onToggle = { if (run is RunState.Idle) requestAndStart() else ListenService.stop(ctx) },
                    onNav = ::navigate,
                )
                Screen.TEST -> TestScreen(c) { screen = Screen.SETTINGS_HUB }
                Screen.SAMPLES -> SamplesScreen(c) { screen = Screen.HOME }
                Screen.SETTINGS -> SettingsScreen(c, activity) { leaveSettings() }
                Screen.SETTINGS_HUB -> SettingsHubScreen(onNav = ::navigate, onBack = { screen = Screen.HOME })
                Screen.BATTERY -> BatteryScreen { screen = Screen.SETTINGS_HUB }
            }
        }
        if (adsReady && !adsRemoved) Column(Modifier.navigationBarsPadding()) { BannerAd() }
        else Column(Modifier.navigationBarsPadding()) {}
    }
}
