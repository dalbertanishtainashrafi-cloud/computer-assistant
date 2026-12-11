package com.example.computer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.io.IOException
import java.util.Locale

// پل ارتباطی بین سرویس و صفحه‌ی برنامه
object AssistantBus {
    interface Listener {
        fun onRunning(running: Boolean)
        fun onStatus(text: String)
        fun onHeard(text: String)
        fun onFlash()
        fun onLog(user: Boolean, text: String)
    }

    var listener: Listener? = null

    @set:JvmName("assignRunning")
    var running = false

    @set:JvmName("assignStatus")
    var status = "میکروفون خاموشه. دکمه رو بزن."

    val history = ArrayList<Pair<Boolean, String>>()

    fun setRunning(v: Boolean) {
        running = v
        listener?.onRunning(v)
    }

    fun setStatus(s: String) {
        status = s
        listener?.onStatus(s)
    }

    fun heard(s: String) {
        listener?.onHeard(s)
    }

    fun flash() {
        listener?.onFlash()
    }

    fun addLog(user: Boolean, text: String) {
        history.add(Pair(user, text))
        while (history.size > 60) history.removeAt(0)
        listener?.onLog(user, text)
    }
}

// پنل سیری‌مانند که از پایین صفحه بالا میاد
class SiriPanel(private val ctx: Context) {

    private val panelHeight = 230
    private val match = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = ctx.resources.displayMetrics.density
    private var root: FrameLayout? = null
    private var titleView: TextView? = null
    private var subView: TextView? = null
    private var snow: SnowView? = null
    private var showing = false

    private fun dp(v: Int): Int = (v * density).toInt()

    private fun build(): FrameLayout {
        val r = FrameLayout(ctx)
        r.layoutDirection = View.LAYOUT_DIRECTION_RTL
        val bg = GradientDrawable()
        bg.setColor(0xF2070C14.toInt())
        val rad = dp(28).toFloat()
        bg.cornerRadii = floatArrayOf(rad, rad, rad, rad, 0f, 0f, 0f, 0f)
        r.background = bg

        val s = SnowView(ctx)
        s.drawBackground = false
        s.flakeCount = 45
        s.glowBase = dp(480).toFloat()
        s.glowY = dp(panelHeight).toFloat()
        r.addView(s, FrameLayout.LayoutParams(match, match))

        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER
        col.setPadding(dp(24), dp(16), dp(24), dp(24))

        val t = TextView(ctx)
        t.textSize = 26f
        t.setTextColor(0xFFFFFFFF.toInt())
        t.gravity = Gravity.CENTER
        col.addView(t, LinearLayout.LayoutParams(match, wrap))

        val sb = TextView(ctx)
        sb.textSize = 15f
        sb.setTextColor(0xFF9BC4DC.toInt())
        sb.gravity = Gravity.CENTER
        sb.maxLines = 2
        val lp = LinearLayout.LayoutParams(match, wrap)
        lp.topMargin = dp(10)
        col.addView(sb, lp)

        r.addView(col, FrameLayout.LayoutParams(match, match))
        r.setOnClickListener { hide() }
        root = r
        titleView = t
        subView = sb
        snow = s
        return r
    }

    private fun params(): WindowManager.LayoutParams {
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            dp(panelHeight),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.BOTTOM
        return lp
    }

    fun show(text: String) {
        if (!Settings.canDrawOverlays(ctx)) return
        try {
            val r = root ?: build()
            titleView?.text = text
            subView?.text = ""
            snow?.setActive(true)
            snow?.flash()
            showing = true
            r.animate().cancel()
            if (r.isAttachedToWindow) {
                r.animate().translationY(0f).setDuration(200).start()
            } else {
                r.translationY = dp(panelHeight).toFloat()
                wm.addView(r, params())
                r.animate().translationY(0f).setDuration(220).start()
            }
        } catch (e: Exception) {
            showing = false
        }
    }

    fun setTitle(t: String) {
        titleView?.text = t
    }

    fun setSub(t: String) {
        subView?.text = t
    }

    fun hide() {
        val r = root ?: return
        if (!showing) return
        showing = false
        r.animate().translationY(dp(panelHeight).toFloat()).setDuration(200).withEndAction {
            if (!showing) {
                try {
                    wm.removeView(r)
                } catch (e: Exception) {
                }
            }
        }.start()
    }

    fun destroy() {
        showing = false
        val r = root ?: return
        r.animate().cancel()
        try {
            wm.removeView(r)
        } catch (e: Exception) {
        }
    }
}

class AssistantService : Service() {

    companion object {
        const val ACTION_START = "com.example.computer.START"
        const val ACTION_STOP = "com.example.computer.STOP"
        private const val CHANNEL = "assistant"
        private const val NOTIF_ID = 1

        // چند میلی‌ثانیه بعد از آخرین حرفت صبر کنه تا دستور رو بفهمه (اگه خواستی تندتر یا کندتر بشه، این عدد رو عوض کن)
        private const val PATIENCE_MS = 1400L

        // اگه بعد از «بله قربان» این‌قدر چیزی نگی، دوباره می‌خوابه
        private const val IDLE_MS = 12000L

        // حداقل اطمینان برای قبول «کامپیوتر»
        private const val MIN_CONF = 0.5
    }

    private enum class State { OFF, SLEEPING, BUSY, AWAKE }

    private val wakeWords = listOf("کامپیوتر", "کمپیوتر")
    private val wakeGrammar = "[\"کامپیوتر\", \"کمپیوتر\", \"[unk]\"]"
    private val textWait = "منتظر شنیدن «کامپیوتر» هستم…"
    private val textOff = "میکروفون خاموشه. دکمه رو بزن."

    private val handler = Handler(Looper.getMainLooper())
    private var state = State.OFF
    private var gen = 0
    private var model: Model? = null
    private var wakeRec: Recognizer? = null
    private var cmdRec: Recognizer? = null
    private var speechService: SpeechService? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var tone: ToneGenerator? = null
    private var loadingModel = false
    private var wantListening = false
    private var cmdBuffer = ""
    private var partialText = ""
    private var fails = 0
    private lateinit var commands: Commands
    private lateinit var panel: SiriPanel

    private val evalRunnable = Runnable { evaluate() }
    private val idleRunnable = Runnable {
        if (state == State.AWAKE) {
            fails = 0
            goSleep()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        commands = Commands(this)
        panel = SiriPanel(this)
        createChannel()
        initTts()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                goForeground()
                if (state == State.OFF && !wantListening) {
                    wantListening = true
                    AssistantBus.setStatus("در حال آماده‌سازی مدل صدا…")
                    ensureModel()
                }
            }
            ACTION_STOP -> shutDown()
        }
        return START_NOT_STICKY
    }

    // ---------- اعلان ثابت ----------
    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Computer", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun goForeground() {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, AssistantService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Computer")
            .setContentText("همیشه گوش می‌دم. بگو «کامپیوتر»")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "خاموش", stop)
            .build()
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    // ---------- مدل صدا ----------
    private fun ensureModel() {
        if (model != null) {
            beginListening()
            return
        }
        if (loadingModel) return
        loadingModel = true
        StorageService.unpack(this, "model", "model",
            { m: Model ->
                handler.post {
                    loadingModel = false
                    model = m
                    if (wantListening) beginListening()
                }
            },
            { e: IOException ->
                handler.post {
                    loadingModel = false
                    AssistantBus.setStatus("خطا در بارگذاری مدل: " + e.message)
                    shutDown()
                }
            })
    }

    private fun beginListening() {
        val m = model ?: return
        try {
            if (wakeRec == null) {
                val w = Recognizer(m, 16000.0f, wakeGrammar)
                w.setWords(true)
                wakeRec = w
            }
            if (cmdRec == null) cmdRec = Recognizer(m, 16000.0f)
        } catch (e: Exception) {
            AssistantBus.setStatus("خطا در آماده‌سازی تشخیص صدا: " + e.message)
            shutDown()
            return
        }
        AssistantBus.setRunning(true)
        startWake()
    }

    // ---------- صدا (TTS) ----------
    private fun initTts() {
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val r = tts?.setLanguage(Locale.forLanguageTag("fa")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                ttsReady = r >= TextToSpeech.LANG_AVAILABLE
            }
        }
    }

    private fun speak(text: String, after: () -> Unit) {
        var finished = false
        val finish: () -> Unit = {
            if (!finished) {
                finished = true
                after()
            }
        }
        handler.postDelayed({ finish() }, 9000)
        val engine = tts
        if (ttsReady && engine != null) {
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    handler.post { finish() }
                }

                override fun onError(utteranceId: String?) {
                    handler.post { finish() }
                }
            })
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u" + System.nanoTime())
        } else {
            // اگه صدای فارسی نصب نبود، یه بوق کوتاه
            if (tone == null) tone = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
            tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 200)
            handler.postDelayed({ finish() }, 700)
        }
    }

    // ---------- کنترل میکروفون ----------
    private fun stopCurrent() {
        gen++
        handler.removeCallbacks(evalRunnable)
        handler.removeCallbacks(idleRunnable)
        try {
            speechService?.stop()
        } catch (e: Exception) {
        }
        try {
            speechService?.shutdown()
        } catch (e: Exception) {
        }
        speechService = null
    }

    private fun makeListener(g: Int, forWake: Boolean): RecognitionListener {
        return object : RecognitionListener {
            override fun onPartialResult(hypothesis: String?) {
                if (g != gen || hypothesis == null || forWake) return
                handlePartial(JSONObject(hypothesis).optString("partial"))
            }

            override fun onResult(hypothesis: String?) {
                if (g != gen || hypothesis == null) return
                val obj = JSONObject(hypothesis)
                if (forWake) handleWakeResult(obj) else handleCmdResult(obj.optString("text"))
            }

            override fun onFinalResult(hypothesis: String?) {}

            override fun onError(exception: Exception?) {
                if (g != gen) return
                AssistantBus.setStatus("خطا: " + (exception?.message ?: ""))
            }

            override fun onTimeout() {}
        }
    }

    // گوش دادن فقط به «کامپیوتر»
    private fun startWake() {
        stopCurrent()
        state = State.SLEEPING
        val rec = wakeRec ?: return
        try {
            rec.reset()
            val svc = SpeechService(rec, 16000.0f)
            speechService = svc
            gen++
            svc.startListening(makeListener(gen, true))
            AssistantBus.setStatus(textWait)
        } catch (e: Exception) {
            AssistantBus.setStatus("میکروفون در دسترس نیست، دوباره تلاش می‌کنم…")
            handler.postDelayed({
                if (state == State.SLEEPING && speechService == null) startWake()
            }, 3000)
        }
    }

    // گوش دادن به دستور (همه‌ی کلمه‌ها)
    private fun startCommand() {
        stopCurrent()
        val rec = cmdRec ?: return
        try {
            rec.reset()
            val svc = SpeechService(rec, 16000.0f)
            speechService = svc
            gen++
            svc.startListening(makeListener(gen, false))
            state = State.AWAKE
            cmdBuffer = ""
            partialText = ""
            AssistantBus.setStatus("دستورتو بگو…")
            panel.setTitle("دستورتو بگو…")
            panel.setSub("")
            armIdle()
        } catch (e: Exception) {
            AssistantBus.setStatus("نشد میکروفون رو روشن کنم: " + e.message)
            goSleep()
        }
    }

    private fun goSleep() {
        panel.hide()
        startWake()
    }

    private fun armIdle() {
        handler.removeCallbacks(idleRunnable)
        handler.postDelayed(idleRunnable, IDLE_MS)
    }

    private fun armEval() {
        handler.removeCallbacks(idleRunnable)
        handler.removeCallbacks(evalRunnable)
        handler.postDelayed(evalRunnable, PATIENCE_MS)
    }

    // ---------- پردازش نتیجه‌ها ----------
    private fun handleWakeResult(obj: JSONObject) {
        if (state != State.SLEEPING) return
        val text = obj.optString("text")
        if (text.replace("[unk]", "").isBlank()) return
        val lt = Commands.light(text)
        val found = wakeWords.any { lt.contains(it) }
        var conf = 1.0
        val arr = obj.optJSONArray("result")
        if (arr != null) {
            var sum = 0.0
            var cnt = 0
            for (i in 0 until arr.length()) {
                val w = arr.getJSONObject(i)
                if (wakeWords.any { w.optString("word").contains(it) }) {
                    sum += w.optDouble("conf", 1.0)
                    cnt++
                }
            }
            if (cnt > 0) conf = sum / cnt
        }
        AssistantBus.heard("شنیده‌شده: " + text + " (" + String.format(Locale.US, "%.2f", conf) + ")")
        if (found && conf >= MIN_CONF) wake()
    }

    private fun handlePartial(p: String) {
        if (state != State.AWAKE || p.isBlank()) return
        partialText = p
        AssistantBus.heard(p)
        panel.setSub(p)
        armEval()
    }

    private fun handleCmdResult(t: String) {
        if (state != State.AWAKE) return
        partialText = ""
        if (t.isBlank()) return
        cmdBuffer = (cmdBuffer + " " + t).trim()
        AssistantBus.heard(cmdBuffer)
        panel.setSub(cmdBuffer)
        armEval()
    }

    private fun wake() {
        stopCurrent()
        state = State.BUSY
        fails = 0
        AssistantBus.addLog(false, "بله قربان")
        AssistantBus.setStatus("بله قربان…")
        AssistantBus.flash()
        panel.show("بله قربان")
        speak("بله قربان") {
            if (state == State.BUSY) startCommand()
        }
    }

    private fun evaluate() {
        if (state != State.AWAKE) return
        val text = (cmdBuffer + " " + partialText).trim()
        cmdBuffer = ""
        partialText = ""
        if (text.isBlank()) {
            armIdle()
            return
        }
        stopCurrent()
        state = State.BUSY
        AssistantBus.addLog(true, text)

        val c = Commands.compact(text)
        if (c.contains("خاموششو") || c.contains("خاموشبشو")) {
            AssistantBus.addLog(false, "خاموش شدم")
            panel.setTitle("خاموش شدم")
            speak("خاموش شدم") { shutDown() }
            return
        }

        val res = commands.plan(text)
        if (res == null) {
            fails++
            AssistantBus.addLog(false, "نفهمیدم")
            panel.setTitle("نفهمیدم")
            panel.setSub(text)
            if (fails >= 2) {
                fails = 0
                speak("نفهمیدم") { if (state == State.BUSY) goSleep() }
            } else {
                speak("نفهمیدم، دوباره بگو") { if (state == State.BUSY) startCommand() }
            }
            return
        }

        fails = 0
        AssistantBus.addLog(false, res.reply)
        panel.setTitle(res.reply)
        panel.setSub(text)
        speak(res.reply) {
            if (state == State.BUSY) {
                try {
                    res.action?.invoke()
                } catch (e: Exception) {
                }
                handler.postDelayed({ if (state == State.BUSY) goSleep() }, 500)
            }
        }
    }

    // ---------- خاموش کردن ----------
    private fun shutDown() {
        handler.removeCallbacksAndMessages(null)
        stopCurrent()
        state = State.OFF
        wantListening = false
        panel.hide()
        AssistantBus.setRunning(false)
        AssistantBus.setStatus(textOff)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopCurrent()
        panel.destroy()
        try {
            wakeRec?.close()
        } catch (e: Exception) {
        }
        try {
            cmdRec?.close()
        } catch (e: Exception) {
        }
        wakeRec = null
        cmdRec = null
        tts?.shutdown()
        try {
            model?.close()
        } catch (e: Exception) {
        }
        model = null
        AssistantBus.setRunning(false)
        super.onDestroy()
    }
}
