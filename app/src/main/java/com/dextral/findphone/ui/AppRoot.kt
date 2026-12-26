package com.dextral.findphone.ui

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dextral.findphone.AppContainer
import com.dextral.findphone.ads.BannerAd
import com.dextral.findphone.data.deviceBootCount
import com.dextral.findphone.permissions.PermState
import com.dextral.findphone.permissions.hasMic
import com.dextral.findphone.permissions.notificationState
import com.dextral.findphone.permissions.openFullScreenIntentSettings
import com.dextral.findphone.permissions.openAppSettings
import com.dextral.findphone.permissions.openNotificationSettings
import com.dextral.findphone.permissions.permState
import com.dextral.findphone.service.ListenService
import com.dextral.findphone.service.ListenState
import com.dextral.findphone.service.RunState

enum class Screen { HOME, SAMPLES, SETTINGS }

@Composable
fun AppRoot(c: AppContainer, activity: ComponentActivity, resumeRequested: Boolean) {
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    val ctx = LocalContext.current
    val settings by c.prefs.settings.collectAsState()
    val run by ListenState.run.collectAsState()
    val listenError by ListenState.error.collectAsState()
    val adsReady by c.ads.ready.collectAsState()
    val adsRemoved by c.billing.adsRemoved.collectAsState()
    var settingsAtEntry by remember { mutableStateOf(settings) }

    var mic by remember { mutableStateOf(permState(activity, Manifest.permission.RECORD_AUDIO, c.prefs.micAsked)) }
    var notifications by remember { mutableStateOf(notificationState(activity, c.prefs.notifAsked)) }
    // Set when the user asked to start listening but a permission is missing: the start is retried as soon as the
    // permission is granted, including after granting it in the system settings and coming back.
    var pendingStart by remember { mutableStateOf(false) }
    var showRationale by remember { mutableStateOf(false) }
    var showBlocked by remember { mutableStateOf(false) }

    // Starting the microphone service must follow a user action in the foreground: this is called from a button tap.
    fun startListening() {
        if (!c.prefs.settings.value.anyMode) return
        ListenService.start(ctx)
    }

    fun refreshPermissions() {
        mic = permState(activity, Manifest.permission.RECORD_AUDIO, c.prefs.micAsked)
        notifications = notificationState(activity, c.prefs.notifAsked)
    }

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        c.prefs.micAsked = true
        mic = permState(activity, Manifest.permission.RECORD_AUDIO, c.prefs.micAsked)
        if ((granted || hasMic(ctx)) && pendingStart) {
            pendingStart = false
            startListening()
        }
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        c.prefs.notifAsked = true
        notifications = notificationState(activity, c.prefs.notifAsked)
    }

    /**
     * Ask for the microphone, or explain why Android will not ask again and how to fix it by hand. [thenStart] is true
     * when the request came from "Start listening": the start then completes by itself once the grant arrives.
     */
    fun requestMic(thenStart: Boolean) {
        refreshPermissions()
        when (mic) {
            PermState.GRANTED -> if (thenStart) startListening()
            PermState.BLOCKED -> { pendingStart = thenStart; showBlocked = true }
            PermState.CAN_ASK -> { pendingStart = thenStart; showRationale = true }
        }
    }

    // From the home screen, granting the microphone continues with listening. On the samples, test and settings screens
    // the user only wants the permission, so nothing starts behind their back.
    val micUi = PermUi(
        state = mic,
        onAllow = { requestMic(thenStart = true) },
        onSettings = { pendingStart = true; openAppSettings(ctx) },
    )
    val micAskUi = PermUi(
        state = mic,
        onAllow = { requestMic(thenStart = false) },
        onSettings = { openAppSettings(ctx) },
    )
    val notifUi = PermUi(
        state = notifications,
        onAllow = {
            if (notifications == PermState.CAN_ASK && Build.VERSION.SDK_INT >= 33) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else openNotificationSettings(ctx)
        },
        onSettings = { openNotificationSettings(ctx) },
        canAsk = Build.VERSION.SDK_INT >= 33,
    )
    // Not a runtime permission: Android 14+ makes the user grant it in the special app access screen, so there is
    // nothing to ask for, only somewhere to send them.
    val fullScreenUi = PermUi(
        state = if (fullScreenAllowed(ctx)) PermState.GRANTED else PermState.BLOCKED,
        onAllow = { openFullScreenIntentSettings(ctx) },
        onSettings = { openFullScreenIntentSettings(ctx) },
        canAsk = false,
    )

    // Permissions also change outside the app (system settings, auto-reset of unused apps), and this is the only
    // moment Android lets a microphone service start: re-read everything on resume, finish a start the user already
    // asked for, and bring back a session that died while the app was in the background.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event != Lifecycle.Event.ON_RESUME) return@LifecycleEventObserver
            refreshPermissions()
            if (mic != PermState.GRANTED) return@LifecycleEventObserver
            if (pendingStart) {
                pendingStart = false
                startListening()
            } else if (ListenState.run.value is RunState.Idle && c.prefs.listeningWanted) {
                // Stop clears listeningWanted, so this never fights the user. A reboot is not a crash: there the
                // "resume after restart" setting decides.
                val rebooted = c.prefs.bootCount != deviceBootCount(ctx)
                if (!rebooted || c.prefs.settings.value.resumeAfterBoot) startListening()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (showRationale) {
        AlertDialog(
            onDismissRequest = { showRationale = false; pendingStart = false },
            title = { Text("Microphone access") },
            text = {
                Text(
                    if (!c.prefs.micAsked) "Find My Phone listens for your whistle, your claps or the sound you recorded. " +
                        "Audio is analysed on this phone and is never recorded, stored or sent anywhere."
                    else "The microphone is off, so the app cannot hear you. Android needs your permission before it can listen.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showRationale = false
                    micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }) { Text("Continue") }
            },
            dismissButton = { TextButton(onClick = { showRationale = false; pendingStart = false }) { Text("Not now") } },
        )
    }
    if (showBlocked) {
        AlertDialog(
            onDismissRequest = { showBlocked = false },
            title = { Text("Allow the microphone in Settings") },
            text = {
                Text(
                    "Android will not show the permission request again. Open the app settings, then Permissions, " +
                        "then Microphone, and choose Allow. Listening starts as soon as you come back.",
                )
            },
            confirmButton = {
                TextButton(onClick = { showBlocked = false; openAppSettings(ctx) }) { Text("Open settings") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showBlocked = false
                    micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }) { Text("Ask again") }
            },
        )
    }

    // Purchase problems ("not available", "pending"...) would otherwise leave "Remove ads" doing nothing visible.
    LaunchedEffect(c) {
        c.billing.messages.collect { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
    }

    // The "tap to resume listening" notification after a reboot lands here: an explicit request by the user, so it
    // starts whatever the resume-after-restart setting says.
    LaunchedEffect(resumeRequested, mic) {
        if (resumeRequested && mic == PermState.GRANTED && ListenState.run.value is RunState.Idle) startListening()
    }

    fun leaveSettings() {
        val changed = c.prefs.settings.value != settingsAtEntry
        if (changed) c.ads.onSettingsChanged(activity) { screen = Screen.HOME } else screen = Screen.HOME
    }

    fun navigate(target: Screen) {
        if (target == Screen.SETTINGS) settingsAtEntry = settings
        screen = target
    }

    BackHandler(enabled = screen != Screen.HOME) {
        when (screen) {
            Screen.SETTINGS -> leaveSettings()
            else -> screen = Screen.HOME // Samples is opened from the "My own sound" card
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.weight(1f)) {
            when (screen) {
                Screen.HOME -> HomeScreen(
                    c, run, listenError,
                    onToggle = { if (run is RunState.Idle) requestMic(thenStart = true) else ListenService.stop(ctx) },
                    onNav = ::navigate,
                    mic = micUi, notifications = notifUi, fullScreen = fullScreenUi,
                )
                Screen.SAMPLES -> SamplesScreen(c, micAskUi) { screen = Screen.HOME }
                Screen.SETTINGS -> SettingsScreen(c, activity, { leaveSettings() }, mic = micAskUi, notifications = notifUi)
            }
        }
        if (adsReady && !adsRemoved) Column(Modifier.navigationBarsPadding()) { BannerAd() }
        else Column(Modifier.navigationBarsPadding()) {}
    }
}
