package com.dextral.findphone.data

import com.dextral.findphone.audio.EngineConfig

enum class AlarmSound(val label: String) {
    SIREN("Siren"), BEEPS("Loud beeps"), TWO_TONE("Two-tone"), SYSTEM("Phone alarm tone")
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
    val resumeAfterBoot: Boolean = false,
) {
    /** Fields that change what the detection engine does; the service restarts its session when this changes. */
    fun detectionKey(): List<Any> = listOf(whistle, clap, custom, whistleSens, clapSens, customSens, clapCount)

    fun toEngineConfig(templates: List<FloatArray>) = EngineConfig(
        whistle = whistle, clap = clap, custom = custom && templates.size >= 3,
        whistleSens = whistleSens, clapSens = clapSens, customSens = customSens, clapCount = clapCount,
        customTemplates = templates,
    )

    val anyMode: Boolean get() = whistle || clap || custom

    fun modeSummary(): String = listOfNotNull(
        "whistle".takeIf { whistle }, "claps".takeIf { clap }, "your sound".takeIf { custom },
    ).joinToString(", ")
}
