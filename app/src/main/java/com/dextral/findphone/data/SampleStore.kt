package com.dextral.findphone.data

import android.content.Context
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The user's own custom-sound samples: raw 16 kHz mono PCM16 files in app-private storage (files/samples), excluded
 * from backup and never uploaded. This is the only audio the app ever keeps.
 */
class SampleStore(context: Context) {
    private val dir = File(context.applicationContext.filesDir, "samples").apply { mkdirs() }
    private fun file(i: Int) = File(dir, "sample_$i.pcm")

    fun has(i: Int) = file(i).length() > 0
    fun count() = (0 until SLOTS).count { has(it) }

    fun save(i: Int, pcm: FloatArray) {
        val bb = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (v in pcm) bb.putShort((v.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        file(i).writeBytes(bb.array())
    }

    fun load(i: Int): FloatArray? {
        val f = file(i)
        if (!f.exists() || f.length() < 2) return null
        val sb = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return FloatArray(sb.remaining()) { sb.get() / 32768f }
    }

    fun loadAll(): List<FloatArray> = (0 until SLOTS).mapNotNull { load(it) }

    fun delete(i: Int) { file(i).delete() }
    fun deleteAll() { for (i in 0 until SLOTS) delete(i) }

    companion object { const val SLOTS = 3 }
}
