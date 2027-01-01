// SPDX-License-Identifier: GPL-3.0-or-later
package app.spectra.tweaker.captions

import java.io.Closeable

/** Kotlin JNI wrapper around dkaraush/tinyasr. */
object TinyAsrEngine {
    init {
        System.loadLibrary("tinyasr_jni")
    }

    @JvmStatic external fun nativeVersion(): Int
    @JvmStatic private external fun nativeLoad(asrPath: String, vadPath: String): Long
    @JvmStatic private external fun nativeFree(handle: Long)
    @JvmStatic private external fun nativeSessionNew(modelHandle: Long, lang: String, beam: Int, lowCpu: Boolean): Long
    @JvmStatic private external fun nativeSessionPush(sessionHandle: Long, pcm: FloatArray, len: Int): String?
    @JvmStatic private external fun nativeSessionFinish(sessionHandle: Long): String?
    @JvmStatic private external fun nativeSessionFree(sessionHandle: Long)

    fun version(): Int = runCatching { nativeVersion() }.getOrDefault(10)

    fun loadModel(asrPath: String, vadPath: String): TinyAsrModel {
        val h = nativeLoad(asrPath, vadPath)
        check(h != 0L) { "Failed to load tinyasr model" }
        return TinyAsrModel(h)
    }

    class TinyAsrModel internal constructor(@Volatile private var handle: Long) : Closeable {
        fun newSession(lang: String, beam: Int = 0, lowCpu: Boolean = false): TinyAsrSession {
            check(handle != 0L) { "Model already closed" }
            val s = nativeSessionNew(handle, lang, beam, lowCpu)
            check(s != 0L) { "Failed to start tinyasr session for '$lang'" }
            return TinyAsrSession(s)
        }

        override fun close() {
            val h = handle
            handle = 0L
            if (h != 0L) nativeFree(h)
        }
    }

    class TinyAsrSession internal constructor(@Volatile private var handle: Long) : Closeable {
        fun push(pcm: FloatArray, len: Int = pcm.size): String? {
            val h = handle
            if (h == 0L || len <= 0) return null
            return nativeSessionPush(h, pcm, len)
        }

        fun finish(): String? {
            val h = handle
            if (h == 0L) return null
            return nativeSessionFinish(h)
        }

        override fun close() {
            val h = handle
            handle = 0L
            if (h != 0L) nativeSessionFree(h)
        }
    }
}
