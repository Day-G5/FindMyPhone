package com.dextral.findphone.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** SharedPreferences-backed settings, exposed as a StateFlow. */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("findphone", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    fun update(f: (Settings) -> Settings) {
        val n = f(_settings.value)
        if (n == _settings.value) return
        _settings.value = n
        sp.edit().apply {
            putBoolean("whistle", n.whistle); putBoolean("clap", n.clap); putBoolean("custom", n.custom)
            putInt("whistleSens", n.whistleSens); putInt("clapSens", n.clapSens); putInt("customSens", n.customSens)
            putInt("clapCount", n.clapCount)
            putString("alarmSound", n.alarmSound.name); putString("alarmUri", n.alarmUri)
            putInt("alarmSeconds", n.alarmSeconds)
            putBoolean("maxVolume", n.maxVolume); putBoolean("flash", n.flash); putBoolean("vibrate", n.vibrate)
            putBoolean("skipCharging", n.skipWhenCharging); putBoolean("skipScreenOn", n.skipWhenScreenOn)
            putBoolean("keepCpu", n.keepCpuAwake); putBoolean("bootResume", n.resumeAfterBoot)
        }.apply()
    }

    /** True while the user wants listening on (set by Start, cleared by Stop); used for the boot resume. */
    var listeningWanted: Boolean
        get() = sp.getBoolean("wanted", false)
        set(v) { sp.edit().putBoolean("wanted", v).apply() }

    /**
     * Set when a reboot happened while listening was wanted but the service could not be started from the
     * background. The next time the app is opened it resumes listening even if the reminder notification was
     * denied or dismissed. Cleared when listening actually starts or when the user stops it.
     */
    var resumePending: Boolean
        get() = sp.getBoolean("resumePending", false)
        set(v) { sp.edit().putBoolean("resumePending", v).apply() }

    /**
     * True once the app has shown the system microphone dialog. `shouldShowRequestPermissionRationale` is false both
     * before the first request and after a permanent denial, so this is the only way to tell "not asked yet" from
     * "Android will never show it again".
     */
    var micAsked: Boolean
        get() = sp.getBoolean("micAsked", false)
        set(v) { sp.edit().putBoolean("micAsked", v).apply() }

    /** Same as [micAsked], for the Android 13+ notification permission. */
    var notifAsked: Boolean
        get() = sp.getBoolean("notifAsked", false)
        set(v) { sp.edit().putBoolean("notifAsked", v).apply() }

    private fun read(): Settings {
        val d = Settings()
        return Settings(
            whistle = sp.getBoolean("whistle", d.whistle), clap = sp.getBoolean("clap", d.clap),
            custom = sp.getBoolean("custom", d.custom),
            whistleSens = sp.getInt("whistleSens", d.whistleSens), clapSens = sp.getInt("clapSens", d.clapSens),
            customSens = sp.getInt("customSens", d.customSens), clapCount = sp.getInt("clapCount", d.clapCount),
            alarmSound = runCatching { AlarmSound.valueOf(sp.getString("alarmSound", "")!!) }.getOrDefault(d.alarmSound),
            alarmUri = sp.getString("alarmUri", "") ?: "",
            alarmSeconds = sp.getInt("alarmSeconds", d.alarmSeconds),
            maxVolume = sp.getBoolean("maxVolume", d.maxVolume), flash = sp.getBoolean("flash", d.flash),
            vibrate = sp.getBoolean("vibrate", d.vibrate),
            skipWhenCharging = sp.getBoolean("skipCharging", d.skipWhenCharging),
            skipWhenScreenOn = sp.getBoolean("skipScreenOn", d.skipWhenScreenOn),
            keepCpuAwake = sp.getBoolean("keepCpu", d.keepCpuAwake),
            resumeAfterBoot = sp.getBoolean("bootResume", d.resumeAfterBoot),
        )
    }
}
