package com.omer.voiceapp

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.speech.RecognizerIntent
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private var pendingNames: List<String>? = null

    private val aliases = mapOf(
        "واتس" to "whatsapp",
        "يوتيوب" to "youtube",
        "كروم" to "chrome",
        "كاميرا" to "camera",
        "الكاميرا" to "camera",
        "اعدادات" to "settings",
        "إعدادات" to "settings",
        "الإعدادات" to "settings",
        "فيسبوك" to "facebook",
        "فيس بوك" to "facebook",
        "انستغرام" to "instagram",
        "انستا" to "instagram",
        "تلغرام" to "telegram",
        "تيليجرام" to "telegram",
        "تيك توك" to "tiktok",
        "خرائط" to "maps",
        "الصور" to "photos",
        "معرض" to "gallery"
    )

    private val speechLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val text = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (text.isNullOrBlank()) {
                show("ما سمعت شي، جرب مرة ثانية")
            } else {
                handleCommand(text)
            }
        }

    private val contactsPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val names = pendingNames
            pendingNames = null
            if (granted && names != null) {
                callContact(names)
            } else {
                show("لازم تسمح بالوصول لجهات الاتصال")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }

        statusText = TextView(this).apply {
            text = "اضغط الزر وقل أمرك\n\nأمثلة:\nافتح واتساب\nاتصل بأحمد\nضبط منبه الساعة 7:30\nشغل الفلاش\nطفي الفلاش"
            textSize = 20f
            gravity = Gravity.CENTER
        }

        val button = Button(this).apply {
            text = "🎤 تحدث"
            textSize = 24f
            setOnClickListener { startListening() }
        }

        layout.addView(statusText)
        layout.addView(button)
        setContentView(layout)
    }

    private fun startListening() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "قل أمرك")
        }
        try {
            speechLauncher.launch(intent)
        } catch (e: Exception) {
            show("خدمة التعرف على الصوت غير متوفرة")
        }
    }

    private fun normalize(s: String): String {
        val sb = StringBuilder()
        for (c in s) {
            sb.append(
                when (c) {
                    in '٠'..'٩' -> '0' + (c - '٠')
                    else -> c
                }
            )
        }
        return sb.toString().lowercase(Locale.ROOT).trim()
    }

    private fun handleCommand(raw: String) {
        val text = normalize(raw)
        statusText.text = "سمعت: $raw"

        when {
            text.contains("فلاش") || text.contains("كشاف") -> {
                val off = listOf("طف", "اطف", "أطف", "سكر", "اغلق", "أغلق", "قفل", "وقف")
                    .any { text.contains(it) }
                setFlash(!off)
            }

            text.contains("منبه") || text.contains("نبهني") -> setAlarm(text)

            text.startsWith("اتصل") || text.startsWith("كلم") -> {
                val afterVerb = text.replace(Regex("^(اتصل|كلم|كلّم)\\s*"), "").trim()
                val names = listOf(
                    afterVerb,
                    afterVerb.removePrefix("ب").trim(),
                    afterVerb.removePrefix("على").trim()
                ).distinct()
                callContact(names)
            }

            text.startsWith("افتح") || text.startsWith("شغل") -> {
                val name = text.replace(Regex("^(افتح|شغل)\\s*(تطبيق)?\\s*"), "").trim()
                openApp(name)
            }

            else -> show("ما فهمت الأمر: $raw")
        }
    }

    private fun setFlash(on: Boolean) {
        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (id == null) {
                show("ما في فلاش بالجهاز")
                return
            }
            cm.setTorchMode(id, on)
            show(if (on) "تم تشغيل الفلاش" else "تم إطفاء الفلاش")
        } catch (e: Exception) {
            show("تعذر التحكم بالفلاش")
        }
    }

    private fun setAlarm(text: String) {
        val m = Regex("(\\d{1,2})(?:[:.](\\d{2}))?").find(text)
        if (m == null) {
            show("قل الوقت، مثلاً: منبه الساعة 7:30")
            return
        }
        var hour = m.groupValues[1].toInt()
        val minute = m.groupValues[2].ifEmpty { "0" }.toInt()
        val pm = text.contains("مساء") || text.contains("العصر")
        if (pm && hour < 12) hour += 12
        if (hour > 23 || minute > 59) {
            show("الوقت غير صحيح")
            return
        }
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, "منبه صوتي")
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        }
        try {
            startActivity(intent)
            show("تم ضبط المنبه على %02d:%02d".format(hour, minute))
        } catch (e: Exception) {
            show("تعذر ضبط المنبه")
        }
    }

    private fun callContact(names: List<String>) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            pendingNames = names
            contactsPermission.launch(Manifest.permission.READ_CONTACTS)
            return
        }
        for (name in names) {
            if (name.isBlank()) continue
            var number: String? = null
            val cursor = contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
                arrayOf("%$name%"),
                null
            )
            cursor?.use {
                if (it.moveToFirst()) number = it.getString(0)
            }
            if (number != null) {
                startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))))
                show("اتصال بـ $name")
                return
            }
        }
        show("ما لقيت الاسم في جهات الاتصال")
    }

    private fun openApp(nameRaw: String) {
        if (nameRaw.isBlank()) {
            show("قل اسم التطبيق، مثلاً: افتح واتساب")
            return
        }
        var name = nameRaw
        for ((ar, en) in aliases) {
            if (name.contains(ar)) {
                name = en
                break
            }
        }
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val match = pm.queryIntentActivities(launcher, 0).firstOrNull {
            it.loadLabel(pm).toString().lowercase(Locale.ROOT).contains(name)
        }
        if (match == null) {
            show("ما لقيت تطبيق اسمه $nameRaw")
            return
        }
        val intent = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
        if (intent != null) {
            startActivity(intent)
            show("فتحت ${match.loadLabel(pm)}")
        }
    }

    private fun show(msg: String) {
        statusText.text = msg
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
