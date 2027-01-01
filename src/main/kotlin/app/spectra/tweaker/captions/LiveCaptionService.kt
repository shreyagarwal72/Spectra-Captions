// SPDX-License-Identifier: GPL-3.0-or-later
package app.spectra.tweaker.captions

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.content.res.ResourcesCompat
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import kotlin.concurrent.thread

/** Captions the phone's own playback fully on-device. Audio is never saved or sent anywhere. */
class LiveCaptionService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    @Volatile private var record: AudioRecord? = null
    @Volatile private var active = false
    private var overlay: View? = null
    private var captionView: TextView? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (active) return START_NOT_STICKY
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_DATA)
        }
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            val manager = getSystemService(MediaProjectionManager::class.java)
            val granted = checkNotNull(manager.getMediaProjection(Activity.RESULT_OK, data))
            projection = granted
            granted.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() = stopSelf()
            }, main)
            showOverlay()
            val audio = createRecord(granted)
            record = audio
            active = true
            running.value = true
            broadcastState(this, true)
            recognize(audio)
        } catch (e: Exception) {
            fail(e)
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun createRecord(granted: MediaProjection): AudioRecord {
        val capture = AudioPlaybackCaptureConfiguration.Builder(granted)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        return AudioRecord.Builder()
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minimum, SAMPLE_RATE * 2))
            .setAudioPlaybackCaptureConfig(capture)
            .build()
    }

    private fun recognize(audio: AudioRecord) {
        val lang = CaptionModelStore.selectedLang(this)
        val asrPath = CaptionModelStore.modelFile(this, lang).absolutePath
        val vadPath = CaptionModelStore.vadFile(this).absolutePath
        thread(name = "live-caption") {
            try {
                TinyAsrEngine.loadModel(asrPath, vadPath).use { model ->
                    // beam = 0 uses tinyasr's default beam width (4) for higher-accuracy full-context commits.
                    model.newSession(lang = lang, beam = 0, lowCpu = false).use { session ->
                        if (!active) return@use
                        audio.startRecording()
                        show("Listening…")
                        val buffer = ShortArray(SAMPLE_RATE / 10)
                        val floatBuf = FloatArray(buffer.size)
                        val committed = StringBuilder()
                        var lastSpeechMs = System.currentTimeMillis()
                        var showingMusicTag = false
                        while (active) {
                            val count = audio.read(buffer, 0, buffer.size)
                            if (count < 0) error("Audio capture stopped ($count)")
                            if (count == 0) continue
                            var energySum = 0L
                            for (i in 0 until count) {
                                val s = buffer[i]
                                floatBuf[i] = s / 32768f
                                val sl = s.toLong()
                                energySum += sl * sl
                            }
                            val rms = kotlin.math.sqrt(energySum.toDouble() / count)
                            val json = session.push(floatBuf, count)
                            val partial = applyEvents(json, committed)
                            val committedText = committed.toString().trim()
                            if (committedText.isNotBlank() || partial.isNotBlank()) {
                                lastSpeechMs = System.currentTimeMillis()
                                showingMusicTag = false
                                showCaption(committedText, partial.trim())
                            } else if (rms > 350.0 && System.currentTimeMillis() - lastSpeechMs > 2500L && !showingMusicTag) {
                                showingMusicTag = true
                                show("\u266A [Music / Audio]")
                            }
                        }
                        runCatching {
                            val tail = session.finish()
                            applyEvents(tail, committed)
                        }
                    }
                }
            } catch (e: Throwable) {
                if (active) main.post { fail(e) }
            } finally {
                runCatching { audio.release() }
            }
        }
    }

    private fun applyEvents(json: String?, committed: StringBuilder): String {
        if (json.isNullOrBlank()) return ""
        val events = runCatching { JSONArray(json) }.getOrNull() ?: return ""
        val partial = StringBuilder()
        for (i in 0 until events.length()) {
            val ev = events.optJSONObject(i) ?: continue
            when (ev.optString("type")) {
                "commit" -> {
                    val words = ev.optJSONArray("words") ?: continue
                    appendWords(committed, words)
                    if (committed.length > MAX_CHARS * 2) {
                        committed.delete(0, committed.length - MAX_CHARS)
                    }
                }
                "replace" -> {
                    val words = ev.optJSONArray("words") ?: continue
                    committed.setLength(0)
                    appendWords(committed, words)
                }
                "partial" -> {
                    partial.setLength(0)
                    for (key in listOf("open", "tail")) {
                        val words = ev.optJSONArray(key) ?: continue
                        appendWords(partial, words)
                    }
                }
            }
        }
        return partial.toString()
    }

    private fun appendWords(target: StringBuilder, words: JSONArray) {
        val noSpaceBefore = setOf('.', ',', '!', '?', ';', ':', ')', ']', '”', '’', '।')
        for (w in 0 until words.length()) {
            val raw = words.optJSONObject(w)?.optString("text").orEmpty()
            val txt = raw.trim()
            if (txt.isEmpty()) continue
            val attach = txt[0] in noSpaceBefore || raw.startsWith("…")
            if (target.isNotEmpty() && !attach && !target.endsWith(" ")) {
                target.append(' ')
            }
            target.append(txt)
        }
    }

    private fun isSystemDark(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun overlayTextColor(): Int =
        if (isSystemDark()) Color.rgb(242, 243, 245) else Color.rgb(27, 29, 34)

    private fun show(text: String) {
        main.post {
            captionView?.setTextColor(overlayTextColor())
            captionView?.text = text.takeLast(MAX_CHARS)
        }
    }

    private fun showCaption(committed: String, partial: String) {
        main.post {
            val view = captionView ?: return@post
            val baseColor = overlayTextColor()
            val mutedColor = Color.argb(
                (Color.alpha(baseColor) * 0.58f).toInt(),
                Color.red(baseColor),
                Color.green(baseColor),
                Color.blue(baseColor),
            )
            val fullCommitted = if (committed.length > MAX_CHARS) committed.takeLast(MAX_CHARS) else committed
            val builder = SpannableStringBuilder()
            if (fullCommitted.isNotEmpty()) {
                builder.append(fullCommitted)
                builder.setSpan(ForegroundColorSpan(baseColor), 0, builder.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (partial.isNotEmpty()) {
                if (builder.isNotEmpty()) builder.append(' ')
                val start = builder.length
                builder.append(partial)
                builder.setSpan(ForegroundColorSpan(mutedColor), start, builder.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            view.text = builder
            pulseOverlayGlow(partial.isNotEmpty())
        }
    }

    private fun pulseOverlayGlow(speaking: Boolean) {
        val box = overlay ?: return
        val dark = isSystemDark()
        val glowColor = if (speaking) {
            if (dark) Color.argb(120, 168, 199, 250) else Color.argb(95, 11, 87, 208)
        } else {
            if (dark) Color.argb(90, 0, 0, 0) else Color.argb(45, 0, 0, 0)
        }
        val targetElev = dp(if (speaking) 12 else 7).toFloat()
        box.outlineSpotShadowColor = glowColor
        box.outlineAmbientShadowColor = glowColor
        box.animate().translationZ(targetElev - box.elevation).setDuration(260L).start()
    }

    private fun fail(error: Throwable) {
        Toast.makeText(this, "Live Caption failed: ${error.message}", Toast.LENGTH_LONG).show()
        stopSelf()
    }

    private var expandedLines = false
    private var closeView: View? = null
    private var closeIconView: ImageView? = null
    private var handleView: View? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var prefListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun pxToDp(value: Int) = (value / resources.displayMetrics.density).toInt()

    /** Applies size, pure tonal surface (no borders) and position from [CaptionPrefs]. */
    private fun applyOverlayPrefs() {
        val box = overlay as? LinearLayout ?: return
        val params = overlayParams ?: return
        val p = CaptionPrefs.prefs(this)
        val metrics = resources.displayMetrics
        val baseLines = CaptionPrefs.maxLines(p)
        val dark = isSystemDark()
        val locked = CaptionPrefs.locked(p)
        val fg = overlayTextColor()

        captionView?.apply {
            textSize = CaptionPrefs.textSp(p)
            maxLines = if (expandedLines) maxOf(baseLines + 3, 5) else baseLines
            setTextColor(fg)
        }
        handleView?.visibility = if (locked) View.GONE else View.VISIBLE
        (handleView?.background as? GradientDrawable)?.setColor(
            if (dark) Color.argb(56, 255, 255, 255) else Color.argb(46, 0, 0, 0),
        )
        box.setPadding(dp(16), if (locked) dp(14) else dp(8), dp(14), dp(14))

        closeView?.visibility = if (CaptionPrefs.showClose(p)) View.VISIBLE else View.GONE
        val closeBgColor = if (dark) Color.argb(26, 255, 255, 255) else Color.argb(18, 0, 0, 0)
        val closeRippleColor = if (dark) Color.argb(48, 255, 255, 255) else Color.argb(32, 0, 0, 0)
        closeView?.background = RippleDrawable(
            ColorStateList.valueOf(closeRippleColor),
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(closeBgColor)
            },
            null,
        )
        closeIconView?.setColorFilter(
            Color.argb((255 * 0.88f).toInt(), Color.red(fg), Color.green(fg), Color.blue(fg)),
        )

        val surfaceRgb = if (dark) Triple(27, 29, 34) else Triple(239, 241, 245)
        (box.background as? GradientDrawable)?.apply {
            setColor(
                Color.argb(
                    (CaptionPrefs.opacity(p) * 255).toInt(),
                    surfaceRgb.first,
                    surfaceRgb.second,
                    surfaceRgb.third,
                ),
            )
            setStroke(0, Color.TRANSPARENT)
        }
        params.width = metrics.widthPixels * CaptionPrefs.widthPct(p) / 100
        when (CaptionPrefs.anchor(p)) {
            CaptionAnchor.TOP -> {
                params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                params.x = 0
                params.y = dp(CaptionPrefs.offsetY(p))
            }
            CaptionAnchor.CENTER -> {
                params.gravity = Gravity.CENTER
                params.x = 0
                params.y = dp(CaptionPrefs.offsetY(p))
            }
            CaptionAnchor.BOTTOM -> {
                params.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                params.x = 0
                params.y = dp(CaptionPrefs.offsetY(p))
            }
            CaptionAnchor.CUSTOM -> {
                params.gravity = Gravity.TOP or Gravity.START
                params.x = dp(CaptionPrefs.offsetX(p)).coerceIn(0, (metrics.widthPixels - params.width).coerceAtLeast(0))
                params.y = dp(CaptionPrefs.offsetY(p)).coerceIn(0, metrics.heightPixels - dp(48))
            }
        }
        runCatching { getSystemService(WindowManager::class.java).updateViewLayout(box, params) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showOverlay() {
        val density = resources.displayMetrics.density
        val font = runCatching {
            ResourcesCompat.getFont(this, R.font.google_sans_flex_variable)
        }.getOrNull() ?: Typeface.DEFAULT

        val handle = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.argb(56, 255, 255, 255))
                cornerRadius = 2 * density
            }
        }
        val handleRow = FrameLayout(this).apply {
            setPadding(0, 0, 0, dp(8))
            addView(
                handle,
                FrameLayout.LayoutParams(dp(32), dp(4), Gravity.CENTER_HORIZONTAL),
            )
        }

        val text = TextView(this).apply {
            setTextColor(overlayTextColor())
            textSize = 15f
            maxLines = 3
            typeface = font
            setLineSpacing(0f, 1.25f)
            this.text = "Loading speech model\u2026"
        }

        val closeIcon = ImageView(this).apply {
            setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(7), dp(7), dp(7), dp(7))
        }
        val close = FrameLayout(this).apply {
            contentDescription = "Stop Live Caption"
            addView(closeIcon, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
            setOnClickListener { stopSelf() }
        }

        val contentRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(12)
            })
            addView(close, LinearLayout.LayoutParams(dp(32), dp(32)))
        }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            elevation = 7 * density
            layoutTransition = android.animation.LayoutTransition().apply {
                enableTransitionType(android.animation.LayoutTransition.CHANGING)
            }
            setPadding(dp(16), dp(8), dp(14), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.argb(240, 27, 29, 34))
                cornerRadius = 24 * density
            }
            alpha = 0f
            translationY = dp(16).toFloat()
            addView(handleRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(contentRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val params = WindowManager.LayoutParams(
            resources.displayMetrics.widthPixels - dp(32),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(CaptionPrefs.DEFAULT_OFFSET_Y)
        }
        val windows = getSystemService(WindowManager::class.java)

        // Drag to remap: the first move converts any preset into an absolute CUSTOM position,
        // and releasing saves it (snapping to the horizontal centre when close).
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var dragging = false
        box.setOnTouchListener { view, event ->
            val p = CaptionPrefs.prefs(this)
            if (CaptionPrefs.locked(p)) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val loc = IntArray(2)
                    view.getLocationOnScreen(loc)
                    startX = loc[0]
                    startY = loc[1]
                    touchX = event.rawX
                    touchY = event.rawY
                    dragging = false
                    view.animate().scaleX(0.98f).scaleY(0.98f).setDuration(110L).start()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchX
                    val dy = event.rawY - touchY
                    if (!dragging && (kotlin.math.abs(dx) > dp(6) || kotlin.math.abs(dy) > dp(6))) dragging = true
                    if (dragging) {
                        val metrics = resources.displayMetrics
                        params.gravity = Gravity.TOP or Gravity.START
                        params.x = (startX + dx.toInt()).coerceIn(0, (metrics.widthPixels - params.width).coerceAtLeast(0))
                        params.y = (startY + dy.toInt()).coerceIn(0, metrics.heightPixels - view.height)
                        windows.updateViewLayout(view, params)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(240L)
                        .setInterpolator(android.view.animation.OvershootInterpolator(1.3f))
                        .start()
                    if (dragging) {
                        val metrics = resources.displayMetrics
                        val centeredX = (metrics.widthPixels - params.width) / 2
                        if (CaptionPrefs.snap(p) && kotlin.math.abs(params.x - centeredX) < dp(CaptionPrefs.SNAP_DP)) {
                            params.x = centeredX
                            windows.updateViewLayout(view, params)
                        }
                        p.edit()
                            .putString(CaptionPrefs.KEY_ANCHOR, CaptionAnchor.CUSTOM.name)
                            .putInt(CaptionPrefs.KEY_OFFSET_X, pxToDp(params.x))
                            .putInt(CaptionPrefs.KEY_OFFSET_Y, pxToDp(params.y))
                            .apply()
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        expandedLines = !expandedLines
                        applyOverlayPrefs()
                    }
                    dragging = false
                }
            }
            true
        }
        windows.addView(box, params)
        box.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(280L)
            .setInterpolator(android.view.animation.DecelerateInterpolator())
            .start()
        overlay = box
        overlayParams = params
        captionView = text
        closeView = close
        closeIconView = closeIcon
        handleView = handleRow
        applyOverlayPrefs()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> main.post { applyOverlayPrefs() } }
        prefListener = listener
        CaptionPrefs.prefs(this).registerOnSharedPreferenceChangeListener(listener)
    }

    private fun notification() = NotificationCompat.Builder(this, CaptionAddonApp.CHANNEL_ID)
        .setContentTitle("Live Caption is on")
        .setContentText("Captions are made on this phone")
        .setSmallIcon(android.R.drawable.ic_btn_speak_now)
        .setOngoing(true)
        .addAction(
            0,
            "Stop",
            PendingIntent.getService(
                this,
                0,
                Intent(this, LiveCaptionService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    override fun onDestroy() {
        active = false
        running.value = false
        broadcastState(this, false)
        runCatching { record?.stop() }
        record = null
        projection?.stop()
        projection = null
        overlay?.let { runCatching { getSystemService(WindowManager::class.java).removeView(it) } }
        prefListener?.let { CaptionPrefs.prefs(this).unregisterOnSharedPreferenceChangeListener(it) }
        prefListener = null
        overlay = null
        overlayParams = null
        captionView = null
        closeView = null
        closeIconView = null
        handleView = null
        super.onDestroy()
    }

    companion object {
        private const val ACTION_STOP = "app.spectra.tweaker.captions.action.STOP_CAPTION"
        private const val EXTRA_DATA = "projection_data"
        private const val NOTIFICATION_ID = 7421
        private const val SAMPLE_RATE = 16_000
        private const val MAX_CHARS = 140

        private val running = MutableStateFlow(false)
        val isRunning = running.asStateFlow()

        fun broadcastState(context: Context, isRunning: Boolean) {
            val intent = Intent(CaptionControlReceiver.ACTION_STATE_CHANGED)
                .setPackage(CaptionControlReceiver.MAIN_APP_PACKAGE)
                .putExtra(CaptionControlReceiver.EXTRA_RUNNING, isRunning)
            context.sendBroadcast(intent, CaptionControlReceiver.PERMISSION_CAPTION_CONTROL)
        }

        fun start(context: Context, data: Intent) {
            context.startForegroundService(
                Intent(context, LiveCaptionService::class.java).putExtra(EXTRA_DATA, data),
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LiveCaptionService::class.java))
        }

        fun toggle(context: Context) {
            if (running.value) {
                stop(context)
            } else {
                context.startActivity(
                    Intent(context, LiveCaptionConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
}
