package com.example.computer

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.ContactsContract
import android.provider.Settings
import java.util.Calendar
import java.util.Locale

class Commands(private val ctx: Context) {

    // reply = چیزی که اول گفته می‌شه، action = کاری که بعد از گفتنش اجرا می‌شه
    class Result(val reply: String, val action: (() -> Unit)? = null)

    private class AppInfo(val label: String, val norm: String, val pkg: String)

    private class Contact(val name: String, val norm: String, val number: String)

    companion object {
        // یکسان‌سازی حروف فارسی و عربی و حذف علامت‌ها
        fun light(s: String): String {
            val sb = StringBuilder()
            for (ch in s.lowercase(Locale.ROOT)) {
                when (ch) {
                    '\u200c', '\u200f', '\u200e' -> sb.append(' ')
                    'ي', 'ى' -> sb.append('ی')
                    'ك' -> sb.append('ک')
                    'ة' -> sb.append('ه')
                    'آ', 'أ', 'إ' -> sb.append('ا')
                    'ؤ' -> sb.append('و')
                    in '۰'..'۹' -> sb.append('0' + (ch - '۰'))
                    in '٠'..'٩' -> sb.append('0' + (ch - '٠'))
                    else -> if (ch.isLetterOrDigit()) sb.append(ch) else sb.append(' ')
                }
            }
            return sb.toString().replace(Regex("\\s+"), " ").trim()
        }

        fun compact(s: String): String = light(s).replace(" ", "")
    }

    // اسم فارسی برنامه‌ها ← بخشی از اسم انگلیسی‌شون
    private val aliases = linkedMapOf(
        "واتساپ" to "whatsapp",
        "واتساب" to "whatsapp",
        "واتسپ" to "whatsapp",
        "تلگرام" to "telegram",
        "تلگرم" to "telegram",
        "اینستاگرام" to "instagram",
        "اینستا" to "instagram",
        "یوتیوب" to "youtube",
        "یوتوب" to "youtube",
        "کروم" to "chrome",
        "جیمیل" to "gmail",
        "نقشه" to "maps",
        "گالری" to "gallery",
        "دوربین" to "camera",
        "ماشینحساب" to "calculator",
        "ساعت" to "clock",
        "تقویم" to "calendar",
        "مخاطبین" to "contacts",
        "مخاطبان" to "contacts",
        "پیامها" to "messages",
        "تلفن" to "phone",
        "اسپاتیفای" to "spotify",
        "پلیاستور" to "playstore",
        "فایلها" to "myfiles"
    )

    private val callStop = setOf(
        "زنگ", "بزن", "بزنید", "بزنین", "بکن", "تماس", "بگیر", "بگیرید", "با", "به",
        "رو", "را", "لطفا", "شماره", "موبایل", "گوشی", "میخوام", "می", "خوام", "خواهم",
        "من", "یه", "کن", "برای", "ازش", "تلفن"
    )

    // فاصله‌ی ویرایشی: چند حرف فرق دارن؟
    private fun dist(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + (if (a[i - 1] == b[j - 1]) 0 else 1))
                prev = tmp
            }
        }
        return dp[b.length]
    }

    // آیا کلمه توی متن هست؟ (با تحمل یک حرف اشتباه برای کلمه‌های بلند)
    private fun near(n: String, key: String): Boolean {
        if (n.contains(key)) return true
        if (key.length < 5) return false
        for (l in (key.length - 1)..(key.length + 1)) {
            if (l > n.length) continue
            for (i in 0..(n.length - l)) {
                if (dist(n.substring(i, i + l), key) <= 1) return true
            }
        }
        return false
    }

    private fun has(n: String, vararg words: String): Boolean = words.any { near(n, it) }

    private fun hasOpenVerb(n: String): Boolean =
        n.contains("باز") || n.contains("اجرا") || n.contains("برو") ||
            n.contains("بیار") || n.contains("open") || n.contains("start")

    // متن دستور رو می‌فهمه و یه Result برمی‌گردونه (یا null اگه نفهمید)
    fun plan(raw: String): Result? {
        val t = light(raw).replace("کامپیوتر", " ").replace("کمپیوتر", " ")
            .replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty()) return null
        val n = t.replace(" ", "")

        // ---- صفحه‌های تنظیمات ----
        if (has(n, "وایفای", "wifi"))
            return settings(Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS)
        if (has(n, "بلوتوث", "بلوتوس", "bluetooth"))
            return settings(Settings.ACTION_BLUETOOTH_SETTINGS, null)
        if (has(n, "هاتاسپات", "هاتسپات", "هاتاسپوت", "hotspot", "نقطهاتصال", "اشتراکاینترنت", "اینترنتاشتراکی", "تترینگ"))
            return settings("android.settings.TETHER_SETTINGS", Settings.ACTION_WIRELESS_SETTINGS)
        if (has(n, "اینترنت", "دیتا", "دادهموبایل", "دادههمراه", "موبایلدیتا"))
            return settings("android.settings.panel.action.INTERNET_CONNECTIVITY", Settings.ACTION_WIRELESS_SETTINGS)
        if (has(n, "روشنایی", "نورصفحه"))
            return settings(Settings.ACTION_DISPLAY_SETTINGS, null)
        if (has(n, "حالتپرواز", "هواپیما"))
            return settings(Settings.ACTION_AIRPLANE_MODE_SETTINGS, null)
        if (has(n, "لوکیشن", "موقعیتمکانی", "جیپیاس", "gps"))
            return settings(Settings.ACTION_LOCATION_SOURCE_SETTINGS, null)

        // ---- تماس ----
        if (has(n, "زنگبزن", "زنگبکن", "تماسبگیر", "تماسبزن", "تلفنبزن"))
            return call(t)

        // ---- اطلاعات ----
        if (has(n, "ساعتچند", "زمانچند", "وقتچند")) return time()
        if (has(n, "شارژ", "باتری")) return battery()

        // ---- صدا ----
        if (n.contains("صدا")) {
            val r = volume(n)
            if (r != null) return r
        }

        // ---- چراغ قوه ----
        if (has(n, "چراغقوه", "چراغ", "فلش", "flashlight", "torch"))
            return torch(!n.contains("خاموش"))

        // ---- باز کردن برنامه ----
        if (hasOpenVerb(n) || aliases.containsKey(n)) {
            val r = openApp(n)
            if (r != null) return r
        }

        // ---- پیام (مرحله‌ی بعد) ----
        if (n.contains("پیام") || n.contains("بفرست") || n.contains("ارسال"))
            return Result("ارسال پیام توی برنامه‌ها هنوز اضافه نشده، مرحله‌ی بعدیه")

        return null
    }

    private fun launch(i: Intent): Boolean {
        return try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun settings(action: String, fallback: String?): Result {
        return Result("انجام شد") {
            if (!launch(Intent(action)) && fallback != null) launch(Intent(fallback))
        }
    }

    // ---------- برنامه‌ها ----------
    private fun loadApps(): List<AppInfo> {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val out = ArrayList<AppInfo>()
        for (ri in pm.queryIntentActivities(i, 0)) {
            val label = ri.loadLabel(pm).toString()
            val pkg = ri.activityInfo.packageName
            if (pkg != ctx.packageName) out.add(AppInfo(label, compact(label), pkg))
        }
        return out
    }

    private fun openApp(n: String): Result? {
        val apps = loadApps()
        var best: AppInfo? = null
        for (a in apps) {
            if (a.norm.length >= 3 && n.contains(a.norm)) {
                if (best == null || a.norm.length > best.norm.length) best = a
            }
        }
        if (best == null) {
            for ((alias, key) in aliases) {
                if (near(n, alias)) {
                    val m = apps.filter { it.norm.contains(key) }.minByOrNull { it.norm.length }
                    if (m != null) {
                        best = m
                        break
                    }
                }
            }
        }
        val app = best ?: return null
        val intent = ctx.packageManager.getLaunchIntentForPackage(app.pkg) ?: return null
        return Result("انجام شد") { launch(intent) }
    }

    // ---------- تماس ----------
    private fun loadContacts(): List<Contact> {
        val out = ArrayList<Contact>()
        val cursor = ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            null, null, null
        ) ?: return out
        cursor.use {
            while (it.moveToNext()) {
                val name = it.getString(0)
                val number = it.getString(1)
                if (name != null && number != null) out.add(Contact(name, compact(name), number))
            }
        }
        return out
    }

    private fun findContact(name: String): Contact? {
        val q = compact(name)
        if (q.isEmpty()) return null
        val list = loadContacts()
        val exact = list.firstOrNull { it.norm == q }
        if (exact != null) return exact
        val partial = list.filter { it.norm.length >= 2 && (it.norm.contains(q) || q.contains(it.norm)) }
            .minByOrNull { it.norm.length }
        if (partial != null) return partial
        if (q.length < 4) return null
        return list.filter { dist(it.norm, q) <= 1 }.minByOrNull { it.norm.length }
    }

    private fun call(t: String): Result {
        val name = t.split(" ").filter { it.isNotEmpty() && it !in callStop }.joinToString(" ")
        if (name.isEmpty()) return Result("بگو: زنگ بزن به اسم مخاطب")
        val granted = PackageManager.PERMISSION_GRANTED
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != granted ||
            ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) != granted
        ) return Result("مجوز مخاطبین و تماس داده نشده. یه بار دکمه‌ی میکروفون رو بزن تا مجوزها رو بدی")
        val c = findContact(name) ?: return Result("مخاطبی به اسم $name پیدا نکردم")
        val number = c.number
        return Result("دارم به ${c.name} زنگ می‌زنم") {
            launch(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null)))
        }
    }

    // ---------- اطلاعات ----------
    private fun time(): Result {
        val c = Calendar.getInstance()
        val h = c.get(Calendar.HOUR_OF_DAY)
        val m = c.get(Calendar.MINUTE)
        return Result(if (m == 0) "ساعت $h است" else "ساعت $h و $m دقیقه است")
    }

    private fun battery(): Result {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val p = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return Result(if (bm.isCharging) "شارژ باتری $p درصده و در حال شارژه" else "شارژ باتری $p درصده")
    }

    // ---------- صدا ----------
    private fun volume(n: String): Result? {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val s = AudioManager.STREAM_MUSIC
        val f = AudioManager.FLAG_SHOW_UI
        return when {
            has(n, "بیصدا", "سکوت") -> Result("انجام شد") {
                am.adjustStreamVolume(s, AudioManager.ADJUST_MUTE, f)
            }
            has(n, "حداکثر", "ماکسیمم", "ماکزیمم") -> Result("انجام شد") {
                am.setStreamVolume(s, am.getStreamMaxVolume(s), f)
            }
            has(n, "زیاد", "بلند", "بیشتر", "افزایش") -> Result("انجام شد") {
                repeat(2) { am.adjustStreamVolume(s, AudioManager.ADJUST_RAISE, f) }
            }
            has(n, "کم", "پایین", "کاهش", "اهسته") -> Result("انجام شد") {
                repeat(2) { am.adjustStreamVolume(s, AudioManager.ADJUST_LOWER, f) }
            }
            else -> null
        }
    }

    // ---------- چراغ قوه ----------
    private fun torch(on: Boolean): Result {
        return Result("انجام شد") {
            try {
                val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val id = cm.cameraIdList.firstOrNull {
                    cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                }
                if (id != null) cm.setTorchMode(id, on)
            } catch (e: Exception) {
            }
        }
    }
}
