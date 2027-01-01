// SPDX-License-Identifier: GPL-3.0-or-later
package app.spectra.tweaker.captions

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.FilterInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * On-device tinyasr model manager.
 * Downloads silero-vad (~2 MiB) plus the selected language bundle (~30-38 MiB) from HuggingFace.
 */
object CaptionModelStore {
    private const val MODELS_JSON_URL =
        "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models.json"
    private const val PREF_LANG = "tinyasr_lang"
    private const val DEFAULT_LANG = "en"
    private const val VAD_CODE = "silero-vad"

    data class ModelEntry(
        val languages: List<String>,
        val url: String,
        val version: Int,
    )

    private fun root(context: Context) = File(context.noBackupFilesDir, "tinyasr_models")
    private fun cacheFile(context: Context) = File(root(context), "models.json")
    private fun fileNameFor(url: String) = url.substringAfterLast('/').removeSuffix(".gz").ifBlank { "model.bin" }

    fun selectedLang(context: Context): String =
        context.getSharedPreferences("captions_model", Context.MODE_PRIVATE)
            .getString(PREF_LANG, DEFAULT_LANG) ?: DEFAULT_LANG

    fun setSelectedLang(context: Context, lang: String) {
        context.getSharedPreferences("captions_model", Context.MODE_PRIVATE)
            .edit().putString(PREF_LANG, lang).apply()
    }

    fun vadFile(context: Context): File = File(root(context), "silero_vad.onnx")

    fun modelFile(context: Context, lang: String = selectedLang(context)): File {
        val resolved = resolveCached(context)
        val entry = resolved[norm(lang)] ?: resolved[norm(DEFAULT_LANG)]
        val name = entry?.let { fileNameFor(it.url) } ?: "en.tzf"
        return File(root(context), name)
    }

    fun isReady(context: Context, lang: String = selectedLang(context)): Boolean {
        val vad = vadFile(context)
        val model = modelFile(context, lang)
        return vad.isFile && vad.length() > 100_000 && model.isFile && model.length() > 1_000_000
    }

    fun delete(context: Context) {
        root(context).deleteRecursively()
    }

    private fun norm(code: String) = code.trim().lowercase().replace('_', '-')

    /** Follows INTEGRATION.md: highest version <= libVersion per code; first entry wins ties. */
    private fun resolve(json: String, libVersion: Int): Map<String, ModelEntry> {
        val arr = JSONArray(json)
        val best = LinkedHashMap<String, ModelEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val version = obj.optInt("version", 0)
            if (version > libVersion) continue
            val url = obj.getString("model")
            val langsArr = obj.getJSONArray("languages")
            val langs = (0 until langsArr.length()).map { langsArr.getString(it) }
            val entry = ModelEntry(langs, url, version)
            for (code in langs) {
                val key = norm(code)
                val existing = best[key]
                if (existing == null || version > existing.version) {
                    best[key] = entry
                }
            }
        }
        return best
    }

    private fun resolveCached(context: Context): Map<String, ModelEntry> = runCatching {
        val file = cacheFile(context)
        if (!file.isFile) return emptyMap()
        resolve(file.readText(), TinyAsrEngine.version())
    }.getOrDefault(emptyMap())

    suspend fun download(
        context: Context,
        onProgress: (Float) -> Unit,
    ) = download(context, selectedLang(context), onProgress)

    suspend fun download(
        context: Context,
        lang: String,
        onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val dir = root(context)
        dir.mkdirs()

        // 1. Fetch models.json manifest
        val manifestJson = fetchString(MODELS_JSON_URL)
        cacheFile(context).writeText(manifestJson)

        val resolved = resolve(manifestJson, TinyAsrEngine.version())
        val vadEntry = checkNotNull(resolved[norm(VAD_CODE)]) { "silero-vad not found in models.json" }
        val asrEntry = checkNotNull(resolved[norm(lang)] ?: resolved[norm(DEFAULT_LANG)]) {
            "No tinyasr model found for '$lang'"
        }

        // 2. Download silero-vad (10% of progress bar)
        val vadTarget = vadFile(context)
        if (!vadTarget.isFile || vadTarget.length() < 100_000) {
            downloadGunzip(vadEntry.url, vadTarget) { p -> onProgress(p * 0.1f) }
        } else {
            onProgress(0.1f)
        }

        // 3. Download speech model (90% of progress bar)
        val asrTarget = File(dir, fileNameFor(asrEntry.url))
        downloadGunzip(asrEntry.url, asrTarget) { p -> onProgress(0.1f + p * 0.9f) }
    }

    private fun fetchString(urlStr: String): String {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        return try {
            check(conn.responseCode == HttpURLConnection.HTTP_OK) { "Server returned ${conn.responseCode}" }
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun downloadGunzip(
        urlStr: String,
        target: File,
        onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val temp = File(target.parentFile, "${target.name}.part")
        temp.delete()
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 60_000
        conn.instanceFollowRedirects = true
        try {
            check(conn.responseCode == HttpURLConnection.HTTP_OK) { "Server returned ${conn.responseCode}" }
            val total = conn.contentLengthLong
            var read = 0L
            val counting = object : FilterInputStream(conn.inputStream) {
                override fun read(b: ByteArray, off: Int, len: Int): Int =
                    super.read(b, off, len).also { n ->
                        if (n > 0 && total > 0) {
                            read += n
                            onProgress((read.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
            }
            GZIPInputStream(counting).use { gz ->
                temp.outputStream().use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        ensureActive()
                        val n = gz.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
            target.delete()
            check(temp.renameTo(target)) { "Cannot install ${target.name}" }
        } finally {
            conn.disconnect()
            temp.delete()
        }
    }
}
