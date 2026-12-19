package com.dextral.findphone.service

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.dextral.findphone.data.AlarmSound
import com.dextral.findphone.data.Settings
import kotlin.math.PI
import kotlin.math.sin

/**
 * Plays the alarm: loud sound on STREAM_ALARM (USAGE_ALARM, so it rings in silent/vibrate mode; Do Not Disturb set to
 * "total silence" or "alarms off" still wins - we deliberately do not ask for DND access), blinking torch and vibration.
 * Must be used from the main thread.
 */
class AlarmController(context: Context) {
    private val ctx = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var track: AudioTrack? = null
    private var player: MediaPlayer? = null
    private var savedVolume = -1
    private var torchId: String? = null
    private var torchOn = false
    private var running = false
    private var onFinished: (() -> Unit)? = null

    private val blink = object : Runnable {
        override fun run() {
            if (!running) return
            torchOn = !torchOn
            setTorch(torchOn)
            main.postDelayed(this, 250)
        }
    }
    private val autoStop = Runnable { stop(); onFinished?.invoke() }

    val isRinging: Boolean get() = running

    /** Starts everything. [seconds] overrides the auto-stop time; [onFinished] runs when the time elapses by itself. */
    fun start(s: Settings, seconds: Int = s.alarmSeconds, onFinished: (() -> Unit)? = null) {
        if (running) return
        running = true
        this.onFinished = onFinished
        if (s.maxVolume) {
            savedVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            try { audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) } catch (_: SecurityException) { savedVolume = -1 }
        }
        startSound(s)
        if (s.flash) { torchId = findTorch(); main.post(blink) }
        if (s.vibrate) startVibration()
        main.postDelayed(autoStop, seconds * 1000L)
    }

    fun stop() {
        if (!running) return
        running = false
        main.removeCallbacks(blink); main.removeCallbacks(autoStop)
        try { track?.stop() } catch (_: Exception) {}
        track?.release(); track = null
        try { player?.stop() } catch (_: Exception) {}
        player?.release(); player = null
        setTorch(false)
        try { vibrator()?.cancel() } catch (_: Exception) {}
        if (savedVolume >= 0) {
            try { audio.setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0) } catch (_: Exception) {}
            savedVolume = -1
        }
    }

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private fun startSound(s: Settings) {
        if (s.alarmSound == AlarmSound.SYSTEM && playUri(s.alarmUri)) return
        playSynth(if (s.alarmSound == AlarmSound.SYSTEM) AlarmSound.SIREN else s.alarmSound)
    }

    private fun playUri(uriString: String): Boolean = try {
        val uri = if (uriString.isNotEmpty()) Uri.parse(uriString) else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(attrs)
            mp.setDataSource(ctx, uri)
            mp.isLooping = true
            mp.prepare() // local ringtone: fast
            mp.start()
            player = mp
            true
        } catch (e: Exception) { mp.release(); false }
    } catch (e: Exception) { false }

    private fun playSynth(kind: AlarmSound) {
        val rate = 22050
        val pcm = ShortArray(rate) // 1 second loop
        for (i in pcm.indices) {
            val t = i.toDouble() / rate
            val v = when (kind) {
                AlarmSound.BEEPS -> if ((t * 4).toInt() % 2 == 0) sin(2 * PI * 2900 * t) else 0.0
                AlarmSound.TWO_TONE -> sin(2 * PI * (if (t < 0.5) 880.0 else 660.0) * t)
                else -> { // siren: 600 Hz <-> 1500 Hz triangle sweep, phase-continuous
                    val f0 = 600.0; val f1 = 1500.0
                    // Phase = integral of the triangular frequency f(t); 1050 whole cycles per second, so it loops cleanly.
                    val phase = if (t < 0.5) f0 * t + (f1 - f0) * t * t
                    else f0 * 0.5 + (f1 - f0) * 0.25 + f0 * (t - 0.5) + (f1 - f0) * (2 * (t - 0.5) - (t * t - 0.25))
                    sin(2 * PI * phase)
                }
            }
            pcm[i] = (v * 0.95 * Short.MAX_VALUE).toInt().toShort()
        }
        val t = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(pcm.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        t.write(pcm, 0, pcm.size)
        t.setLoopPoints(0, pcm.size, -1)
        t.play()
        track = t
    }

    private fun findTorch(): String? = try {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    } catch (e: Exception) { null }

    private fun setTorch(on: Boolean) {
        val id = torchId ?: return
        try { (ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager).setTorchMode(id, on) } catch (_: Exception) {}
    }

    private fun vibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        else @Suppress("DEPRECATION") ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator

    @Suppress("DEPRECATION")
    private fun startVibration() {
        val v = vibrator() ?: return
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 700, 300), 0)
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                v.vibrate(effect, android.os.VibrationAttributes.Builder().setUsage(android.os.VibrationAttributes.USAGE_ALARM).build())
            } else v.vibrate(effect, attrs)
        } catch (_: Exception) {}
    }
}
