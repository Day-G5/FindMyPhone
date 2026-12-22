package com.dextral.findphone.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.dextral.findphone.AlarmActivity
import com.dextral.findphone.FindPhoneApp
import com.dextral.findphone.MainActivity
import com.dextral.findphone.R
import com.dextral.findphone.audio.FrameResult
import com.dextral.findphone.data.Settings
import com.dextral.findphone.data.deviceBootCount
import com.dextral.findphone.permissions.hasMic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service (type microphone) that keeps the [DetectionSession] running and rings the alarm.
 *
 * Android 11+ only lets a microphone foreground service start while the app is visible (or from a user-tapped
 * notification), so it must only be started from a user action; see [start]. Android 14+ also forbids starting one
 * from BOOT_COMPLETED, see [BootReceiver].
 */
class ListenService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var alarm: AlarmController
    private var session: DetectionSession? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var begun = false

    @Volatile private var screenOn = true
    @Volatile private var charging = false
    @Volatile private var cooldownUntil = 0L
    private var settings: Settings = Settings()
    private var lastKey: List<Any> = emptyList()
    private var sessionRetries = 0
    private var sessionStartedAt = 0L
    private var sessionRestartPosted = false

    private val container get() = (application as FindPhoneApp).container

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_ON -> screenOn = true
                Intent.ACTION_SCREEN_OFF -> screenOn = false
                Intent.ACTION_POWER_CONNECTED -> charging = true
                Intent.ACTION_POWER_DISCONNECTED -> charging = false
                ACTION_RESUME_ALARM -> resumeListening()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        alarm = AlarmController(this)
        createChannels()
        screenOn = (getSystemService(POWER_SERVICE) as PowerManager).isInteractive
        charging = (getSystemService(BATTERY_SERVICE) as BatteryManager).isCharging
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(ACTION_RESUME_ALARM)
        }
        ContextCompat.registerReceiver(this, stateReceiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_STOP_ALARM) ListenState.error.value = null // a new attempt clears the last failure
        when (intent?.action) {
            ACTION_STOP -> { shutdown(); return START_NOT_STICKY }
            ACTION_PAUSE -> { enterForeground(); pauseListening(); return START_STICKY }
            ACTION_RESUME -> { enterForeground(); resumeListening(); return START_STICKY }
            ACTION_STOP_ALARM -> { stopAlarm(); return START_STICKY }
            else -> {
                if (!enterForeground()) { failStart(foregroundFailure()); return START_NOT_STICKY }
                if (!begun) beginListening()
            }
        }
        return START_STICKY
    }

    // ---- foreground / notification -------------------------------------------------------------------------------

    private fun enterForeground(): Boolean = try {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        ServiceCompat.startForeground(this, NOTIF_ID, listeningNotification(), type)
        true
    } catch (e: Exception) { false } // not allowed to start from the background / mic permission missing

    private fun listeningNotification(): Notification {
        val paused = ListenState.run.value as? RunState.Paused
        val b = NotificationCompat.Builder(this, CH_LISTEN)
            .setSmallIcon(R.drawable.ic_stat_listen)
            .setContentTitle(if (paused != null) "Paused" else "Listening for your phone")
            .setContentText(
                if (paused != null) "Listening resumes at ${android.text.format.DateFormat.getTimeFormat(this).format(paused.untilMs)}"
                else "Listening for: ${settings.modeSummary().ifEmpty { "nothing selected" }}"
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PI_FLAGS))
        if (paused != null) b.addAction(0, "Resume now", servicePI(ACTION_RESUME, 1))
        else b.addAction(0, "Pause 1 hour", servicePI(ACTION_PAUSE, 2))
        b.addAction(0, "Stop", servicePI(ACTION_STOP, 3))
        return b.build()
    }

    private fun servicePI(action: String, code: Int) =
        PendingIntent.getService(this, code, Intent(this, ListenService::class.java).setAction(action), PI_FLAGS)

    private fun createChannels() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_LISTEN, "Listening", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_ALARM, "Phone found alarm", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
        })
    }

    // ---- listening ---------------------------------------------------------------------------------------------

    private fun beginListening() {
        begun = true
        sessionRetries = 0
        container.prefs.listeningWanted = true
        container.prefs.bootCount = deviceBootCount(this)
        settings = container.prefs.settings.value
        lastKey = settings.detectionKey()
        if (settings.keepCpuAwake) {
            wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "findphone:listen").apply { setReferenceCounted(false); acquire() }
        }
        if (!startSession()) { failStart(sessionFailure()); return }
        ListenState.run.value = RunState.Listening
        ListenState.error.value = null
        refreshNotification()
        // Collect every value, including the current one: dropping the first emission could lose a change made
        // while startSession() was still running, leaving a stale "skip while screen on/charging" flag behind.
        scope.launch {
            container.prefs.settings.collect { s ->
                val restart = s.detectionKey() != lastKey || s.keepCpuAwake != (wakeLock != null)
                settings = s
                lastKey = s.detectionKey()
                if (s.keepCpuAwake && wakeLock == null) {
                    wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
                        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "findphone:listen").apply { setReferenceCounted(false); acquire() }
                } else if (!s.keepCpuAwake) { wakeLock?.release(); wakeLock = null }
                if (restart && ListenState.run.value is RunState.Listening) {
                    session?.stop()
                    sessionRetries = 0
                    if (!startSession()) shutdown()
                }
                refreshNotification()
            }
        }
    }

    private fun startSession(): Boolean {
        val cfg = settings.toEngineConfig(container.samples.loadAll())
        val holder = arrayOfNulls<DetectionSession>(1)
        val s = DetectionSession(
            cfg,
            shouldProcess = { shouldProcess() },
            onTrigger = { r -> main.post { if (session === holder[0]) onDetected(r) } },
            onError = { main.post { if (session === holder[0]) onSessionError() } },
        )
        holder[0] = s
        session = s
        if (s.start()) {
            sessionStartedAt = SystemClock.elapsedRealtime()
            return true
        }
        session = null
        return false
    }

    /**
     * A microphone read error must not silently end listening (some phones drop the record stream when the alarm
     * starts). Rebuild the session; while the alarm rings, wait and try again once it is over.
     */
    private fun onSessionError() {
        session?.stop()
        session = null
        if (ListenState.run.value !is RunState.Listening) return
        if (SystemClock.elapsedRealtime() - sessionStartedAt > HEALTHY_SESSION_MS) sessionRetries = 0
        scheduleSessionRestart()
    }

    private fun scheduleSessionRestart() {
        if (sessionRestartPosted) return
        sessionRestartPosted = true
        main.postDelayed({
            sessionRestartPosted = false
            if (ListenState.run.value !is RunState.Listening) return@postDelayed
            if (ListenState.ringing.value) { scheduleSessionRestart(); return@postDelayed }
            if (!startSession()) {
                if (++sessionRetries >= MAX_SESSION_RETRIES) failStart(sessionFailure()) else scheduleSessionRestart()
            }
        }, SESSION_RETRY_MS)
    }

    private fun shouldProcess(): Boolean {
        if (ListenState.ringing.value || SystemClock.elapsedRealtime() < cooldownUntil) return false
        if (settings.skipWhenCharging && charging) return false
        if (settings.skipWhenScreenOn && screenOn) return false
        return true
    }

    private fun pauseListening() {
        session?.stop(); session = null // releases the microphone while paused
        val until = System.currentTimeMillis() + 60 * 60_000L
        ListenState.run.value = RunState.Paused(until)
        val am = getSystemService(ALARM_SERVICE) as AlarmManager
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, resumeBroadcast())
        refreshNotification()
    }

    private fun resumeListening() {
        if (ListenState.run.value !is RunState.Paused) return
        (getSystemService(ALARM_SERVICE) as AlarmManager).cancel(resumeBroadcast())
        sessionRetries = 0
        if (!startSession()) { failStart(sessionFailure()); return }
        ListenState.run.value = RunState.Listening
        ListenState.error.value = null
        refreshNotification()
    }

    private fun resumeBroadcast() = PendingIntent.getBroadcast(
        this, 9, Intent(ACTION_RESUME_ALARM).setPackage(packageName), PI_FLAGS,
    )

    private fun refreshNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, listeningNotification())
    }

    // ---- alarm -------------------------------------------------------------------------------------------------

    private fun onDetected(r: FrameResult) {
        if (alarm.isRinging || ListenState.run.value !is RunState.Listening) return
        ListenState.ringing.value = true
        try {
            alarm.start(settings) { stopAlarm() }
        } catch (e: Exception) {
            stopAlarm() // never leave "ringing" stuck: detection would stay disabled
            return
        }
        showAlarmNotification(r)
        // Android 9 and below let a service open the screen directly; newer versions use the full-screen notification.
        if (Build.VERSION.SDK_INT < 29) {
            try { startActivity(Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
        }
    }

    private fun showAlarmNotification(r: FrameResult) {
        val screen = PendingIntent.getActivity(
            this, 4, Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PI_FLAGS,
        )
        val n = NotificationCompat.Builder(this, CH_ALARM)
            .setSmallIcon(R.drawable.ic_stat_listen)
            .setContentTitle("Found it!")
            .setContentText("Your phone is ringing (${r.triggered?.name?.lowercase()} heard)")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setFullScreenIntent(screen, true)
            .setContentIntent(screen)
            .addAction(0, "Stop", servicePI(ACTION_STOP_ALARM, 5))
            .build()
        getSystemService(NotificationManager::class.java).notify(ALARM_NOTIF_ID, n)
    }

    private fun stopAlarm() {
        // Always re-arm detection, even if tearing the alarm down fails on an unusual device.
        try { alarm.stop() } catch (_: Exception) {}
        try { getSystemService(NotificationManager::class.java).cancel(ALARM_NOTIF_ID) } catch (_: Exception) {}
        cooldownUntil = SystemClock.elapsedRealtime() + COOLDOWN_MS // do not hear our own tail
        ListenState.ringing.value = false
        if (ListenState.run.value is RunState.Listening) {
            if (session == null) scheduleSessionRestart() // the mic stream died during the alarm
            refreshNotification()
        }
    }

    /**
     * Listening did not start. Report why instead of leaving the UI looking idle: a missing permission or a microphone
     * held by another app is otherwise indistinguishable from "the user never pressed Start".
     */
    private fun failStart(message: String) {
        ListenState.error.value = message
        shutdown(clearWanted = false) // keep the user's intent: the next attempt or a resume may well succeed
    }

    private fun foregroundFailure(): String = if (hasMic(this)) MSG_BLOCKED else MSG_NO_PERMISSION

    private fun sessionFailure(): String = if (hasMic(this)) MSG_MIC_BUSY else MSG_NO_PERMISSION

    private fun shutdown(clearWanted: Boolean = true) {
        if (clearWanted) container.prefs.listeningWanted = false
        stopAlarm()
        session?.stop(); session = null
        wakeLock?.release(); wakeLock = null
        (getSystemService(ALARM_SERVICE) as AlarmManager).cancel(resumeBroadcast())
        ListenState.run.value = RunState.Idle
        begun = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        main.removeCallbacksAndMessages(null) // drop a pending session restart; this instance is going away
        try { unregisterReceiver(stateReceiver) } catch (_: Exception) {}
        alarm.stop()
        session?.stop()
        wakeLock?.release()
        if (ListenState.run.value !is RunState.Idle) ListenState.run.value = RunState.Idle
        ListenState.ringing.value = false
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.dextral.findphone.STOP"
        const val ACTION_PAUSE = "com.dextral.findphone.PAUSE"
        const val ACTION_RESUME = "com.dextral.findphone.RESUME"
        const val ACTION_STOP_ALARM = "com.dextral.findphone.STOP_ALARM"
        private const val ACTION_RESUME_ALARM = "com.dextral.findphone.RESUME_TIMER"
        private const val CH_LISTEN = "listen"
        private const val CH_ALARM = "alarm"
        private const val NOTIF_ID = 1
        private const val ALARM_NOTIF_ID = 2
        private const val COOLDOWN_MS = 2500L
        private const val SESSION_RETRY_MS = 1000L
        private const val MAX_SESSION_RETRIES = 3
        private const val HEALTHY_SESSION_MS = 5000L
        private const val MSG_NO_PERMISSION = "Microphone permission is missing. Allow it, then try again."
        private const val MSG_BLOCKED = "Android blocked the microphone service. Keep the app open and try again."
        private const val MSG_MIC_BUSY =
            "The microphone could not be opened. Another app may be using it (a call, a recorder or the assistant). " +
                "Close it and try again."
        private val PI_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        /** Start listening. Call ONLY from a user action while the app is visible (Android 11+ microphone rule). */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, ListenService::class.java))
            } catch (_: Exception) {
                // Android 12+ throws when the app is not in a state that allows a foreground start; the home screen
                // shows the reason instead of the app dying here.
                ListenState.error.value = MSG_BLOCKED
            }
        }

        fun stop(context: Context) = send(context, ACTION_STOP)
        fun stopAlarm(context: Context) = send(context, ACTION_STOP_ALARM)

        private fun send(context: Context, action: String) {
            // The service is already running when these are used; if not, there is nothing to do.
            if (ListenState.run.value is RunState.Idle && action != ACTION_STOP) return
            try {
                context.startService(Intent(context, ListenService::class.java).setAction(action))
            } catch (_: Exception) {
                // Nothing to do: the service is gone and the next start rebuilds it.
            }
        }
    }
}
