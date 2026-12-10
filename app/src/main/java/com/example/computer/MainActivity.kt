package com.example.computer

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.io.IOException
import java.util.Locale
import java.util.Random
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class MainActivity : Activity() {

    private enum class State { OFF, SLEEPING, BUSY, AWAKE }

    // کلمه بیدارباش (اینجا می‌شه عوضش کرد)
    private val wakeWords = listOf("کامپیوتر", "کمپیوتر")
    private val textOff = "میکروفون خاموشه. دکمه رو بزن."
    private val textWait = "منتظر شنیدن «کامپیوتر» هستم…"

    private val handler = Handler(Looper.getMainLooper())
    private var state = State.OFF
    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var speechService: SpeechService? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var tone: ToneGenerator? = null

    private lateinit var snow: SnowView
    private lateinit var micButton: TextView
    private lateinit var statusView: TextView
    private lateinit var heardView: TextView

    private val awakeTimeout = Runnable {
        if (state == State.AWAKE) {
            state = State.SLEEPING
            setStatus(textWait)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResult(hypothesis: String?) {
            if (hypothesis == null) return
            handleText(JSONObject(hypothesis).optString("partial"), false)
        }

        override fun onResult(hypothesis: String?) {
            if (hypothesis == null) return
            handleText(JSONObject(hypothesis).optString("text"), true)
        }

        override fun onFinalResult(hypothesis: String?) {}

        override fun onError(exception: Exception?) {
            setStatus("خطا: " + (exception?.message ?: ""))
        }

        override fun onTimeout() {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = 0xFF05080F.toInt()
        window.navigationBarColor = 0xFF05080F.toInt()

        snow = SnowView(this)

        micButton = TextView(this).apply {
            text = "🎤"
            textSize = 56f
            gravity = Gravity.CENTER
            setOnClickListener { toggleMic() }
        }
        statusView = TextView(this).apply {
            textSize = 20f
            setTextColor(0xFFE6F6FF.toInt())
            gravity = Gravity.CENTER
            setPadding(dp(24), 0, dp(24), 0)
            translationY = dp(125).toFloat()
        }
        heardView = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFF7FA6BF.toInt())
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(dp(24), 0, dp(24), 0)
            translationY = dp(190).toFloat()
        }

        val match = FrameLayout.LayoutParams.MATCH_PARENT
        val wrap = FrameLayout.LayoutParams.WRAP_CONTENT
        val root = FrameLayout(this)
        root.addView(snow, FrameLayout.LayoutParams(match, match))
        root.addView(micButton, FrameLayout.LayoutParams(dp(150), dp(150), Gravity.CENTER))
        root.addView(statusView, FrameLayout.LayoutParams(match, wrap, Gravity.CENTER))
        root.addView(heardView, FrameLayout.LayoutParams(match, wrap, Gravity.CENTER))
        setContentView(root)

        updateMicUi(false)
        initTts()
        loadModel()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun setStatus(s: String) {
        statusView.text = s
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }

    private fun updateMicUi(on: Boolean) {
        val bg = GradientDrawable()
        bg.shape = GradientDrawable.OVAL
        bg.setColor(if (on) 0xFF1E88C8.toInt() else 0xFF0E1622.toInt())
        bg.setStroke(dp(3), if (on) 0xFF9BE3FF.toInt() else 0xFF2B3A4D.toInt())
        micButton.background = bg
        micButton.alpha = if (on) 1f else 0.6f
        snow.setActive(on)
    }

    private fun loadModel() {
        setStatus("در حال آماده‌سازی مدل صدا… (بار اول چند ثانیه طول می‌کشه)")
        StorageService.unpack(this, "model", "model",
            { m: Model ->
                runOnUiThread {
                    model = m
                    setStatus(textOff)
                }
            },
            { e: IOException ->
                runOnUiThread { setStatus("خطا در بارگذاری مدل: " + e.message) }
            })
    }

    private fun initTts() {
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val r = tts?.setLanguage(Locale.forLanguageTag("fa")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                ttsReady = r >= TextToSpeech.LANG_AVAILABLE
            }
        }
    }

    private fun toggleMic() {
        if (model == null) {
            toast("مدل صدا هنوز آماده نیست")
            return
        }
        if (state == State.OFF) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
                return
            }
            startMic()
        } else {
            stopMic()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startMic()
        }
    }

    private fun startMic() {
        val m = model ?: return
        try {
            val rec = Recognizer(m, 16000.0f)
            recognizer = rec
            val svc = SpeechService(rec, 16000.0f)
            speechService = svc
            svc.startListening(listener)
            state = State.SLEEPING
            updateMicUi(true)
            setStatus(textWait)
            heardView.text = ""
        } catch (e: Exception) {
            toast("نشد میکروفون رو روشن کنم: " + e.message)
        }
    }

    private fun stopMic() {
        handler.removeCallbacksAndMessages(null)
        state = State.OFF
        try {
            speechService?.stop()
            speechService?.shutdown()
        } catch (e: Exception) {
        }
        speechService = null
        try {
            recognizer?.close()
        } catch (e: Exception) {
        }
        recognizer = null
        updateMicUi(false)
        setStatus(textOff)
    }

    // حذف فاصله‌ها و یکسان‌سازی حروف فارسی/عربی
    private fun norm(s: String): String {
        return s.replace("\u200c", "").replace(" ", "")
            .replace("ي", "ی").replace("ك", "ک")
            .replace("آ", "ا").replace("ة", "ه")
    }

    private fun wakeEnd(t: String): Int {
        for (w in wakeWords) {
            val i = t.indexOf(w)
            if (i >= 0) return i + w.length
        }
        return -1
    }

    private fun handleText(raw: String, isFinal: Boolean) {
        if (raw.isBlank() || state == State.OFF) return
        heardView.text = "شنیده‌شده: " + raw
        if (!isFinal || state == State.BUSY) return

        val t = norm(raw)
        if (state == State.SLEEPING) {
            val e = wakeEnd(t)
            if (e < 0) return
            val after = t.substring(e)
            if (after.isNotEmpty() && runCommand(after)) {
                commandDone()
            } else {
                wake()
            }
        } else if (state == State.AWAKE) {
            if (runCommand(t)) {
                commandDone()
            } else {
                setStatus("نفهمیدم، دوباره بگو…")
            }
        }
    }

    private fun commandDone() {
        handler.removeCallbacks(awakeTimeout)
        state = State.SLEEPING
        snow.flash()
        setStatus("انجام شد ✓")
        handler.postDelayed({
            if (state == State.SLEEPING) setStatus(textWait)
        }, 2000)
    }

    private fun wake() {
        state = State.BUSY
        snow.flash()
        setStatus("بله قربان…")
        speak("بله قربان") {
            if (state == State.BUSY) {
                speechService?.reset()
                speechService?.setPause(false)
                state = State.AWAKE
                setStatus("دستورتو بگو…")
                handler.postDelayed(awakeTimeout, 8000)
            }
        }
    }

    private fun speak(text: String, onDone: () -> Unit) {
        speechService?.setPause(true)
        val engine = tts
        if (ttsReady && engine != null) {
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    handler.post { onDone() }
                }
                override fun onError(utteranceId: String?) {
                    handler.post { onDone() }
                }
            })
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u" + System.nanoTime())
        } else {
            // اگه صدای فارسی نصب نبود، یه بوق کوتاه
            if (tone == null) tone = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
            tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 200)
            handler.postDelayed({ onDone() }, 700)
        }
    }

    // جدول دستورها
    private fun runCommand(t: String): Boolean {
        return when {
            t.contains("واتساپ") || t.contains("واتسپ") -> {
                openApp("com.whatsapp", "واتساپ")
                true
            }
            t.contains("دوربین") -> {
                try {
                    startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
                } catch (e: Exception) {
                    toast("دوربین باز نشد")
                }
                true
            }
            t.contains("چراغقوه") || t.contains("فلش") -> {
                setTorch(!t.contains("خاموش"))
                true
            }
            else -> false
        }
    }

    private fun openApp(pkg: String, name: String) {
        val i = packageManager.getLaunchIntentForPackage(pkg)
        if (i != null) startActivity(i) else toast(name + " نصب نیست")
    }

    private fun setTorch(on: Boolean) {
        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (id != null) cm.setTorchMode(id, on) else toast("چراغ قوه پیدا نشد")
        } catch (e: Exception) {
            toast("خطا در چراغ قوه")
        }
    }

    override fun onStop() {
        super.onStop()
        if (state != State.OFF) stopMic()
    }

    override fun onDestroy() {
        if (state != State.OFF) stopMic()
        tts?.shutdown()
        model?.close()
        super.onDestroy()
    }
}

class SnowView(context: Context) : View(context) {

    private class Flake(
        var x: Float, var y: Float, val r: Float, val speed: Float,
        val sway: Float, val freq: Float, val phase: Float, val alpha: Float
    )

    private val flakes = ArrayList<Flake>()
    private val rnd = Random()
    private val density = resources.displayMetrics.density
    private val flakePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var level = 0f
    private var target = 0f
    private var burst = 0f
    private var time = 0f
    private var last = 0L

    fun setActive(on: Boolean) {
        target = if (on) 1f else 0f
    }

    fun flash() {
        burst = 1f
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        flakes.clear()
        repeat(70) {
            flakes.add(
                Flake(
                    rnd.nextFloat() * w,
                    rnd.nextFloat() * h,
                    (1f + rnd.nextFloat() * 2.2f) * density,
                    (14f + rnd.nextFloat() * 30f) * density,
                    (8f + rnd.nextFloat() * 18f) * density,
                    0.4f + rnd.nextFloat() * 0.9f,
                    rnd.nextFloat() * 6.28f,
                    0.35f + rnd.nextFloat() * 0.65f
                )
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        val now = System.nanoTime()
        val dt = if (last == 0L) 0.016f else min(0.05f, (now - last) / 1_000_000_000f)
        last = now
        time += dt
        level += (target - level) * min(1f, dt * 3f)
        burst = max(0f, burst - dt * 1.4f)

        canvas.drawColor(0xFF05080F.toInt())

        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val pulse = 0.5f + 0.5f * sin(time * 2.4f)
        val radius = min(w, h) * (0.45f + 0.10f * level + 0.05f * level * pulse + 0.10f * burst)
        val a = (50 + 110 * level + 70 * burst + 25 * level * pulse).toInt().coerceIn(0, 255)
        glowPaint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(Color.argb(a, 90, 200, 255), Color.argb(0, 90, 200, 255)),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, glowPaint)

        val speedMul = 0.35f + 0.9f * level + 1.2f * burst
        for (f in flakes) {
            f.y += f.speed * speedMul * dt
            f.x += sin(time * f.freq + f.phase) * f.sway * dt * (0.5f + level)
            if (f.y > h + f.r) {
                f.y = -f.r
                f.x = rnd.nextFloat() * w
            }
            if (f.x < -f.r) f.x = w + f.r else if (f.x > w + f.r) f.x = -f.r
            val fa = (255 * f.alpha * (0.4f + 0.6f * level)).toInt().coerceIn(0, 255)
            flakePaint.color = Color.argb(fa, 255, 255, 255)
            canvas.drawCircle(f.x, f.y, f.r, flakePaint)
        }
        postInvalidateOnAnimation()
    }
}
