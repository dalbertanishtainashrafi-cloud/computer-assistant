package com.example.computer

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity(), AssistantBus.Listener {

    private val match = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    private val drawerWidth = 280

    private lateinit var snow: SnowView
    private lateinit var micButton: TextView
    private lateinit var statusView: TextView
    private lateinit var heardView: TextView
    private lateinit var logBox: LinearLayout
    private lateinit var logScroll: ScrollView
    private lateinit var input: EditText
    private lateinit var drawer: LinearLayout
    private lateinit var scrim: View
    private lateinit var commands: Commands
    private var drawerOpen = false
    private var overlayAsked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF05080F.toInt()
        window.navigationBarColor = 0xFF05080F.toInt()
        commands = Commands(this)
        buildUi()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    }

    // ---------- ساختن صفحه ----------
    private fun buildUi() {
        val root = FrameLayout(this)
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL

        snow = SnowView(this)
        snow.glowY = dp(56 + 100).toFloat()
        root.addView(snow, FrameLayout.LayoutParams(match, match))

        val column = LinearLayout(this)
        column.orientation = LinearLayout.VERTICAL
        root.addView(column, FrameLayout.LayoutParams(match, match))

        // نوار بالا
        val topBar = FrameLayout(this)
        column.addView(topBar, LinearLayout.LayoutParams(match, dp(56)))
        val title = TextView(this)
        title.text = "کامپیوتر"
        title.textSize = 20f
        title.setTextColor(0xFFE6F6FF.toInt())
        title.gravity = Gravity.CENTER
        topBar.addView(title, FrameLayout.LayoutParams(match, match))
        val menuBtn = TextView(this)
        menuBtn.text = "☰"
        menuBtn.textSize = 26f
        menuBtn.setTextColor(0xFFE6F6FF.toInt())
        menuBtn.gravity = Gravity.CENTER
        menuBtn.setOnClickListener { toggleDrawer() }
        topBar.addView(menuBtn, FrameLayout.LayoutParams(dp(56), match, Gravity.RIGHT))

        // دکمه‌ی میکروفون
        val micArea = FrameLayout(this)
        column.addView(micArea, LinearLayout.LayoutParams(match, dp(200)))
        micButton = TextView(this)
        micButton.text = "🎤"
        micButton.textSize = 46f
        micButton.gravity = Gravity.CENTER
        micButton.setOnClickListener { toggleMic() }
        micArea.addView(micButton, FrameLayout.LayoutParams(dp(130), dp(130), Gravity.CENTER))

        // وضعیت و آخرین چیزی که شنیده
        statusView = TextView(this)
        statusView.textSize = 18f
        statusView.setTextColor(0xFFE6F6FF.toInt())
        statusView.gravity = Gravity.CENTER
        statusView.setPadding(dp(20), 0, dp(20), 0)
        column.addView(statusView, LinearLayout.LayoutParams(match, wrap))

        heardView = TextView(this)
        heardView.textSize = 13f
        heardView.setTextColor(0xFF7FA6BF.toInt())
        heardView.gravity = Gravity.CENTER
        heardView.maxLines = 2
        heardView.setPadding(dp(20), dp(4), dp(20), 0)
        column.addView(heardView, LinearLayout.LayoutParams(match, wrap))

        // گفتگو
        logBox = LinearLayout(this)
        logBox.orientation = LinearLayout.VERTICAL
        logBox.setPadding(dp(14), dp(8), dp(14), dp(8))
        logScroll = ScrollView(this)
        logScroll.addView(logBox, FrameLayout.LayoutParams(match, wrap))
        column.addView(logScroll, LinearLayout.LayoutParams(match, 0, 1f))

        // نوار تایپ دستور
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(10), dp(8), dp(10), dp(10))

        input = EditText(this)
        input.hint = "دستور بنویس…"
        input.setHintTextColor(0xFF5E7A90.toInt())
        input.setTextColor(0xFFFFFFFF.toInt())
        input.textSize = 16f
        input.setSingleLine(true)
        input.imeOptions = EditorInfo.IME_ACTION_SEND
        input.setPadding(dp(16), dp(10), dp(16), dp(10))
        val inputBg = GradientDrawable()
        inputBg.cornerRadius = dp(24).toFloat()
        inputBg.setColor(0xFF111B28.toInt())
        inputBg.setStroke(dp(1), 0xFF2B3A4D.toInt())
        input.background = inputBg
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendTyped()
                true
            } else {
                false
            }
        }
        bar.addView(input, LinearLayout.LayoutParams(0, wrap, 1f))

        val send = TextView(this)
        send.text = "➤"
        send.textSize = 22f
        send.gravity = Gravity.CENTER
        send.rotation = 180f
        send.setTextColor(0xFF9BE3FF.toInt())
        val sendBg = GradientDrawable()
        sendBg.shape = GradientDrawable.OVAL
        sendBg.setColor(0xFF111B28.toInt())
        sendBg.setStroke(dp(1), 0xFF2B3A4D.toInt())
        send.background = sendBg
        send.setOnClickListener { sendTyped() }
        val sendLp = LinearLayout.LayoutParams(dp(48), dp(48))
        sendLp.marginStart = dp(8)
        bar.addView(send, sendLp)
        column.addView(bar, LinearLayout.LayoutParams(match, wrap))

        // منوی کنار صفحه
        scrim = View(this)
        scrim.setBackgroundColor(0x99000000.toInt())
        scrim.visibility = View.GONE
        scrim.setOnClickListener { closeDrawer() }
        root.addView(scrim, FrameLayout.LayoutParams(match, match))

        drawer = LinearLayout(this)
        drawer.orientation = LinearLayout.VERTICAL
        drawer.setBackgroundColor(0xFF0B121C.toInt())
        drawer.setPadding(dp(8), dp(48), dp(8), dp(16))
        drawer.layoutDirection = View.LAYOUT_DIRECTION_RTL
        addDrawerItem("📋  لیست دستورها") { showCommands() }
        addDrawerItem("🪟  مجوز نمایش روی برنامه‌های دیگر") { openOverlaySettings() }
        addDrawerItem("🔋  باتری: بدون محدودیت") { openBatterySettings() }
        addDrawerItem("⏹  خاموش کردن دستیار") { stopAssistant() }
        addDrawerItem("🧹  پاک کردن گفتگو") { clearLog() }
        root.addView(drawer, FrameLayout.LayoutParams(dp(drawerWidth), match, Gravity.RIGHT))
        drawer.translationX = dp(drawerWidth).toFloat()

        setContentView(root)
    }

    private fun addDrawerItem(label: String, action: () -> Unit) {
        val tv = TextView(this)
        tv.text = label
        tv.textSize = 16f
        tv.setTextColor(0xFFE6F6FF.toInt())
        tv.setPadding(dp(16), dp(14), dp(16), dp(14))
        tv.setOnClickListener {
            closeDrawer()
            action()
        }
        drawer.addView(tv, LinearLayout.LayoutParams(match, wrap))
    }

    private fun toggleDrawer() {
        if (drawerOpen) closeDrawer() else openDrawer()
    }

    private fun openDrawer() {
        drawerOpen = true
        scrim.visibility = View.VISIBLE
        drawer.animate().translationX(0f).setDuration(200).start()
    }

    private fun closeDrawer() {
        drawerOpen = false
        scrim.visibility = View.GONE
        drawer.animate().translationX(dp(drawerWidth).toFloat()).setDuration(200).start()
    }

    override fun onBackPressed() {
        if (drawerOpen) closeDrawer() else super.onBackPressed()
    }

    // ---------- چرخه‌ی عمر ----------
    override fun onResume() {
        super.onResume()
        AssistantBus.listener = this
        updateMicUi(AssistantBus.running)
        statusView.text = AssistantBus.status
        heardView.text = ""
        rebuildLog()
    }

    override fun onPause() {
        super.onPause()
        AssistantBus.listener = null
    }

    // ---------- گوش دادن به سرویس ----------
    override fun onRunning(running: Boolean) {
        updateMicUi(running)
    }

    override fun onStatus(text: String) {
        statusView.text = text
    }

    override fun onHeard(text: String) {
        heardView.text = text
    }

    override fun onFlash() {
        snow.flash()
    }

    override fun onLog(user: Boolean, text: String) {
        addBubble(user, text)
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

    // ---------- گفتگو ----------
    private fun addBubble(user: Boolean, msg: String) {
        val tv = TextView(this)
        tv.text = msg
        tv.textSize = 15f
        tv.setTextColor(if (user) 0xFFFFFFFF.toInt() else 0xFFD6EEFF.toInt())
        tv.setPadding(dp(14), dp(9), dp(14), dp(9))
        tv.maxWidth = (resources.displayMetrics.widthPixels * 0.8f).toInt()
        val bg = GradientDrawable()
        bg.cornerRadius = dp(16).toFloat()
        bg.setColor(if (user) 0xFF1E6FA8.toInt() else 0xFF142233.toInt())
        tv.background = bg
        val lp = LinearLayout.LayoutParams(wrap, wrap)
        lp.topMargin = dp(6)
        lp.gravity = if (user) Gravity.RIGHT else Gravity.LEFT
        logBox.addView(tv, lp)
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun rebuildLog() {
        logBox.removeAllViews()
        for (item in AssistantBus.history) addBubble(item.first, item.second)
    }

    private fun clearLog() {
        AssistantBus.history.clear()
        logBox.removeAllViews()
    }

    private fun sendTyped() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.setText("")
        AssistantBus.addLog(true, text)
        val c = Commands.compact(text)
        if (c.contains("خاموششو") || c.contains("خاموشبشو")) {
            stopAssistant()
            AssistantBus.addLog(false, "خاموش شدم")
            return
        }
        val res = commands.plan(text)
        if (res == null) {
            AssistantBus.addLog(false, "نفهمیدم. توی منو لیست دستورها رو ببین.")
            return
        }
        AssistantBus.addLog(false, res.reply)
        try {
            res.action?.invoke()
        } catch (e: Exception) {
        }
    }

    // ---------- میکروفون و سرویس ----------
    private fun toggleMic() {
        if (AssistantBus.running) {
            stopAssistant()
            return
        }
        val perms = ArrayList<String>()
        perms.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) perms.add("android.permission.POST_NOTIFICATIONS")
        perms.add(Manifest.permission.READ_CONTACTS)
        perms.add(Manifest.permission.CALL_PHONE)
        val need = ArrayList<String>()
        for (p in perms) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) need.add(p)
        }
        if (need.isNotEmpty()) {
            requestPermissions(need.toTypedArray(), 7)
            return
        }
        startListening()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 7) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                startListening()
            } else {
                toast("بدون مجوز میکروفون نمی‌تونم کار کنم")
            }
        }
    }

    private fun startListening() {
        askOverlayIfNeeded()
        startForegroundService(Intent(this, AssistantService::class.java).setAction(AssistantService.ACTION_START))
    }

    private fun stopAssistant() {
        startService(Intent(this, AssistantService::class.java).setAction(AssistantService.ACTION_STOP))
    }

    // ---------- مجوزها و تنظیمات ----------
    private fun askOverlayIfNeeded() {
        if (Settings.canDrawOverlays(this) || overlayAsked) return
        overlayAsked = true
        AlertDialog.Builder(this)
            .setTitle("یه مجوز مهم")
            .setMessage("برای اینکه وقتی برنامه توی پس‌زمینه‌ست بتونه واتساپ و بقیه رو باز کنه و پنل پایین صفحه رو نشون بده، باید مجوز «نمایش روی برنامه‌های دیگر» رو روشن کنی. توی صفحه‌ی بعد Computer رو پیدا و روشن کن.")
            .setPositiveButton("باز کن") { _, _ -> openOverlaySettings() }
            .setNegativeButton("بعداً", null)
            .show()
    }

    private fun openOverlaySettings() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)))
        } catch (e: Exception) {
            toast("نشد صفحه‌ی تنظیمات رو باز کنم")
        }
    }

    private fun openBatterySettings() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + packageName)))
            toast("توی این صفحه: باتری ← بدون محدودیت")
        } catch (e: Exception) {
            toast("نشد صفحه‌ی تنظیمات رو باز کنم")
        }
    }

    private fun showCommands() {
        val msg = "جریان کار: «کامپیوتر» ← «بله قربان» ← بعد دستورت\n\n" +
            "• واتساپ رو باز کن (هر برنامه‌ای)\n" +
            "• زنگ بزن به علی\n" +
            "• وای‌فای / بلوتوث / اینترنت / هات‌اسپات / روشنایی / حالت پرواز / لوکیشن\n" +
            "• ساعت چنده / شارژ باتری\n" +
            "• چراغ قوه رو روشن (یا خاموش) کن\n" +
            "• صدا رو زیاد (یا کم) کن\n" +
            "• خاموش شو\n\n" +
            "همین دستورها رو می‌تونی توی نوار پایین هم تایپ کنی."
        AlertDialog.Builder(this)
            .setTitle("دستورها")
            .setMessage(msg)
            .setPositiveButton("باشه", null)
            .show()
    }
}
