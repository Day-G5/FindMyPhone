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
import android.media.AudioManager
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
import com.dextral.findphone.audio.Mode
import com.dextral.findphone.audio.SilenceMonitor
import com.dextral.findphone.data.Settings
import com.dextral.findphone.data.deviceBootCount
import com.dextral.findphone.data.formatMinuteOfDay
import com.dextral.findphone.data.isQuietNow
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
    private val micRetry = MicRetryPolicy()
    private var sessionStartedAt = 0L
    private val restartSession = Runnable { retrySession() }
    private val confirmRecovery = Runnable { micRecovered() }
    private val silenceAlert = Runnable { alertIfStillSilent() }
    private var silenced = false
    private lateinit var audio: AudioManager
    @Volatile private var inCall = false
    @Volatile private var gatesCheckedAt = 0L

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
        audio = getSystemService(AUDIO_SERVICE) as AudioManager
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
                // No intent means the system brought back a killed service. Then, as after a restart, nobody is
                // looking at the app, so a failure has to be reported by notification.
                val unattended = intent == null || intent.getBooleanExtra(EXTRA_UNATTENDED, false)
                if (!enterForeground()) { failStart(foregroundFailure(), unattended); return START_NOT_STICKY }
                if (!begun) beginListening(unattended)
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
        val deaf = paused == null && ListenState.micUnavailable.value
        val quiet = paused == null && !deaf && ListenState.quiet.value
        val b = NotificationCompat.Builder(this, CH_LISTEN)
            .setSmallIcon(R.drawable.ic_stat_listen)
            .setContentTitle(
                getString(
                    when {
                        paused != null -> R.string.notif_paused_title
                        deaf -> R.string.notif_deaf_title
                        quiet -> R.string.notif_quiet_title
                        else -> R.string.notif_listening_title
                    }
                )
            )
            .setContentText(
                when {
                    paused != null -> getString(
                        R.string.notif_paused_text,
                        android.text.format.DateFormat.getTimeFormat(this).format(paused.untilMs),
                    )
                    deaf -> getString(R.string.notif_deaf_text)
                    quiet -> getString(R.string.notif_quiet_text, formatMinuteOfDay(this, settings.quietEnd))
                    else -> getString(
                        R.string.listening_for,
                        settings.modeSummary(this).ifEmpty { getString(R.string.mode_none) },
                    )
                }
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PI_FLAGS))
        if (paused != null) b.addAction(0, getString(R.string.action_resume), servicePI(ACTION_RESUME, 1))
        else b.addAction(0, getString(R.string.action_pause), servicePI(ACTION_PAUSE, 2))
        b.addAction(0, getString(R.string.action_stop), servicePI(ACTION_STOP, 3))
        return b.build()
    }

    private fun servicePI(action: String, code: Int) =
        PendingIntent.getService(this, code, Intent(this, ListenService::class.java).setAction(action), PI_FLAGS)

    private fun createChannels() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_LISTEN, getString(R.string.channel_listening), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_ALARM, getString(R.string.channel_alarm), NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
        })
        nm.createNotificationChannel(NotificationChannel(CH_PROBLEM, getString(R.string.channel_problems), NotificationManager.IMPORTANCE_DEFAULT))
    }

    // ---- listening ---------------------------------------------------------------------------------------------

    private fun beginListening(unattended: Boolean) {
        begun = true
        micRetry.reset()
        container.prefs.listeningWanted = true
        container.prefs.bootCount = deviceBootCount(this)
        cancelResumeNotification(this)
        settings = container.prefs.settings.value
        lastKey = settings.detectionKey()
        holdWakeLock(settings.keepCpuAwake)
        ListenState.run.value = RunState.Listening
        if (!startSession()) {
            // With the user at the screen, say why right away. Unattended, stay up and keep trying: a stopped
            // microphone service cannot be started again from the background.
            if (!unattended || !hasMic(this)) { failStart(sessionFailure(), unattended); return }
            onMicFailure()
        }
        refreshNotification()
        // Collect every value, including the current one: dropping the first emission could lose a change made
        // while startSession() was still running, leaving a stale "skip while screen on/charging" flag behind.
        scope.launch {
            container.prefs.settings.collect { s ->
                val restart = s.detectionKey() != lastKey
                settings = s
                lastKey = s.detectionKey()
                gatesCheckedAt = 0L // apply a change to the quiet hours at once
                holdWakeLock(s.keepCpuAwake && ListenState.run.value !is RunState.Paused)
                if (restart && ListenState.run.value is RunState.Listening) {
                    session?.stop(); session = null
                    main.removeCallbacks(restartSession)
                    if (!startSession()) onMicFailure()
                }
                refreshNotification()
            }
        }
    }

    private fun holdWakeLock(hold: Boolean) {
        if (hold && wakeLock == null) {
            wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "findphone:listen").apply { setReferenceCounted(false); acquire() }
        } else if (!hold) {
            wakeLock?.release(); wakeLock = null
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
            onSilence = { silent -> main.post { if (session === holder[0]) onSilence(silent) } },
        )
        holder[0] = s
        session = s
        // A new session judges silence afresh.
        silenced = false
        main.removeCallbacks(silenceAlert)
        gatesCheckedAt = 0L
        if (s.start()) {
            publishMicState()
            if (!micRetry.unavailable) cancelMicAlert()
            sessionStartedAt = SystemClock.elapsedRealtime()
            // Opening the microphone is not proof it works; call it recovered once it has kept running.
            main.removeCallbacks(confirmRecovery)
            main.postDelayed(confirmRecovery, HEALTHY_SESSION_MS)
            return true
        }
        session = null
        return false
    }

    /**
     * A microphone read error must not silently end listening (some phones drop the record stream when the alarm
     * starts, or another app takes the microphone). Rebuild the session and keep trying; see [MicRetryPolicy].
     */
    private fun onSessionError() {
        session?.stop()
        session = null
        if (ListenState.run.value !is RunState.Listening) return
        if (SystemClock.elapsedRealtime() - sessionStartedAt >= HEALTHY_SESSION_MS) micRetry.reset()
        onMicFailure()
    }

    private fun onMicFailure() {
        main.removeCallbacks(confirmRecovery)
        val now = SystemClock.elapsedRealtime()
        micRetry.onFailure(now)
        if (micRetry.unavailable) {
            publishMicState()
            refreshNotification()
            // During a call it is expected; say so only if it goes on afterwards.
            if (audio.mode == AudioManager.MODE_NORMAL && micRetry.takeAlert(now)) showMicAlert()
        }
        scheduleSessionRestart()
    }

    private fun scheduleSessionRestart() {
        main.removeCallbacks(restartSession)
        main.postDelayed(restartSession, micRetry.delayMs)
    }

    private fun retrySession() {
        if (ListenState.run.value !is RunState.Listening || session != null) return
        if (ListenState.ringing.value) { scheduleSessionRestart(); return }
        if (!startSession()) onMicFailure()
    }

    private fun micRecovered() {
        if (session == null) return
        val wasRetrying = micRetry.unavailable
        micRetry.reset()
        if (!wasRetrying || silenced) return
        publishMicState()
        cancelMicAlert()
        refreshNotification()
    }

    /** The microphone opens but only delivers silence, or has started delivering sound again. */
    private fun onSilence(silent: Boolean) {
        silenced = silent
        publishMicState()
        main.removeCallbacks(silenceAlert)
        if (silent) main.postDelayed(silenceAlert, MicRetryPolicy.ALERT_AFTER_MS - SilenceMonitor.LIMIT_MS)
        else cancelMicAlert()
        if (ListenState.run.value is RunState.Listening) refreshNotification()
    }

    private fun alertIfStillSilent() {
        if (!silenced) return
        if (audio.mode != AudioManager.MODE_NORMAL) main.postDelayed(silenceAlert, SilenceMonitor.LIMIT_MS)
        else showMicAlert()
    }

    private fun publishMicState() {
        ListenState.micUnavailable.value = micRetry.unavailable || silenced
    }

    private fun cancelMicAlert() {
        getSystemService(NotificationManager::class.java).cancel(MIC_NOTIF_ID)
    }

    private fun clearMicOutage() {
        main.removeCallbacks(restartSession)
        main.removeCallbacks(confirmRecovery)
        main.removeCallbacks(silenceAlert)
        micRetry.reset()
        silenced = false
        publishMicState()
        cancelMicAlert()
    }

    private fun showMicAlert() {
        val n = NotificationCompat.Builder(this, CH_PROBLEM)
            .setSmallIcon(R.drawable.ic_stat_listen)
            .setContentTitle(getString(R.string.notif_problem_title))
            .setContentText(getString(R.string.notif_problem_text))
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PI_FLAGS))
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(MIC_NOTIF_ID, n)
    }

    private fun shouldProcess(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - gatesCheckedAt >= GATE_CHECK_MS) { gatesCheckedAt = now; checkCallAndQuietHours() }
        if (ListenState.ringing.value || now < cooldownUntil || now < ListenState.ownSoundUntil) return false
        if (inCall || ListenState.quiet.value) return false
        if (settings.skipWhenCharging && charging) return false
        if (settings.skipWhenScreenOn && screenOn) return false
        return true
    }

    /** Runs on the detection thread, at most once a second: both checks are too costly for every audio block. */
    private fun checkCallAndQuietHours() {
        // Anything but "normal" is a phone or internet call, or an incoming ring.
        inCall = audio.mode != AudioManager.MODE_NORMAL
        val quiet = settings.isQuietNow()
        if (quiet != ListenState.quiet.value) {
            ListenState.quiet.value = quiet
            main.post { if (ListenState.run.value is RunState.Listening) refreshNotification() }
        }
    }

    private fun pauseListening() {
        session?.stop(); session = null // releases the microphone while paused
        clearMicOutage()
        ListenState.quiet.value = false
        holdWakeLock(false) // nothing to listen to: let the CPU sleep, the resume alarm wakes it
        val until = System.currentTimeMillis() + 60 * 60_000L
        ListenState.run.value = RunState.Paused(until)
        val am = getSystemService(ALARM_SERVICE) as AlarmManager
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, resumeBroadcast())
        refreshNotification()
    }

    private fun resumeListening() {
        if (ListenState.run.value !is RunState.Paused) return
        (getSystemService(ALARM_SERVICE) as AlarmManager).cancel(resumeBroadcast())
        holdWakeLock(settings.keepCpuAwake)
        ListenState.run.value = RunState.Listening
        // The timer resumes with nobody watching, possibly during a call: retry rather than stop.
        if (!startSession()) onMicFailure()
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
            .setContentTitle(getString(R.string.found_it))
            .setContentText(
                getString(
                    R.string.notif_ringing_heard,
                    getString(
                        when (r.triggered) {
                            Mode.CLAP -> R.string.mode_clap
                            Mode.CUSTOM -> R.string.mode_custom
                            else -> R.string.mode_whistle
                        }
                    ),
                )
            )
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setFullScreenIntent(screen, true)
            .setContentIntent(screen)
            .addAction(0, getString(R.string.action_stop), servicePI(ACTION_STOP_ALARM, 5))
            .build()
        getSystemService(NotificationManager::class.java).notify(ALARM_NOTIF_ID, n)
    }

    private fun stopAlarm() {
        // Always re-arm detection, even if tearing the alarm down fails on an unusual device.
        try { alarm.stop() } catch (_: Exception) {}
        try { getSystemService(NotificationManager::class.java).cancel(ALARM_NOTIF_ID) } catch (_: Exception) {}
        cooldownUntil = SystemClock.elapsedRealtime() + OWN_SOUND_TAIL_MS // do not hear our own tail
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
    private fun failStart(message: Int, unattended: Boolean) {
        ListenState.error.value = message
        if (unattended) {
            postResumeNotification(this, getString(R.string.notif_stopped_title), getString(R.string.notif_stopped_text))
        }
        shutdown(clearWanted = false) // keep the user's intent: the next attempt or a resume may well succeed
    }

    private fun foregroundFailure(): Int = if (hasMic(this)) R.string.error_blocked else R.string.error_no_permission

    private fun sessionFailure(): Int = if (hasMic(this)) R.string.error_mic_busy else R.string.error_no_permission

    private fun shutdown(clearWanted: Boolean = true) {
        if (clearWanted) container.prefs.listeningWanted = false
        stopAlarm()
        clearMicOutage() // after stopAlarm(), which may have scheduled a restart
        session?.stop(); session = null
        holdWakeLock(false)
        ListenState.quiet.value = false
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
        holdWakeLock(false)
        clearMicOutage()
        if (ListenState.run.value !is RunState.Idle) ListenState.run.value = RunState.Idle
        ListenState.ringing.value = false
        ListenState.quiet.value = false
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
        private const val MIC_NOTIF_ID = 3
        private const val CH_PROBLEM = "problem"
        private const val EXTRA_UNATTENDED = "unattended"
        private const val HEALTHY_SESSION_MS = 5000L
        private const val GATE_CHECK_MS = 1000L
        private val PI_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        /**
         * Start listening. Call ONLY from a user action while the app is visible (Android 11+ microphone rule), or
         * with [unattended] from boot on Android 10 and below. Returns false if the system refused the start.
         */
        fun start(context: Context, unattended: Boolean = false): Boolean = try {
            val intent = Intent(context, ListenService::class.java).putExtra(EXTRA_UNATTENDED, unattended)
            ContextCompat.startForegroundService(context, intent)
            true
        } catch (_: Exception) {
            // Android 12+ throws when the app is not in a state that allows a foreground start; the home screen
            // shows the reason instead of the app dying here.
            ListenState.error.value = R.string.error_blocked
            false
        }

        fun stop(context: Context) = send(context, ACTION_STOP)
        fun pause(context: Context) = send(context, ACTION_PAUSE)
        fun resume(context: Context) = send(context, ACTION_RESUME)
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
