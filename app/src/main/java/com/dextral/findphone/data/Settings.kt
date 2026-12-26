package com.dextral.findphone.data

import android.content.Context
import androidx.annotation.StringRes
import com.dextral.findphone.R
import com.dextral.findphone.audio.EngineConfig

enum class AlarmSound(@StringRes val label: Int) {
    SIREN(R.string.sound_siren), BEEPS(R.string.sound_beeps), TWO_TONE(R.string.sound_two_tone),
    SYSTEM(R.string.sound_system),
}

data class Settings(
    val whistle: Boolean = true,
    val clap: Boolean = false,
    val custom: Boolean = false,
    val whistleSens: Int = 50,
    val clapSens: Int = 50,
    val customSens: Int = 50,
    val clapCount: Int = 2,
    val alarmSound: AlarmSound = AlarmSound.SIREN,
    val alarmUri: String = "",
    val alarmSeconds: Int = 30,
    val maxVolume: Boolean = true,
    val flash: Boolean = true,
    val vibrate: Boolean = true,
    val skipWhenCharging: Boolean = false,
    val skipWhenScreenOn: Boolean = false,
    val keepCpuAwake: Boolean = true,
    val resumeAfterBoot: Boolean = true,
    val quietHours: Boolean = false,
    /** Minutes of the day. */
    val quietStart: Int = 22 * 60,
    val quietEnd: Int = 7 * 60,
) {
    /** Fields that change what the detection engine does; the service restarts its session when this changes. */
    fun detectionKey(): List<Any> = listOf(whistle, clap, custom, whistleSens, clapSens, customSens, clapCount)

    fun toEngineConfig(templates: List<FloatArray>) = EngineConfig(
        whistle = whistle, clap = clap, custom = custom && templates.size >= 3,
        whistleSens = whistleSens, clapSens = clapSens, customSens = customSens, clapCount = clapCount,
        customTemplates = templates,
    )

    val anyMode: Boolean get() = whistle || clap || custom

    /** The names of the modes that are on, for "Listening for: ...". */
    fun modeNames(): List<Int> = listOfNotNull(
        R.string.mode_whistle.takeIf { whistle },
        R.string.mode_clap.takeIf { clap },
        R.string.mode_custom.takeIf { custom },
    )

    fun modeSummary(context: Context): String = modeNames().joinToString(", ") { context.getString(it) }
}
