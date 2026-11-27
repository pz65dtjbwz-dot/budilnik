package com.budilnik.app

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.Random

// ============================================================
//  БУДИЛЬНИК ДЛЯ ШКОЛЫ
//  Подъём = время первого урока − время на сборы и дорогу.
//  Выключить будильник можно только решив лёгкие примеры.
// ============================================================

val DAYS = arrayOf("Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота", "Воскресенье")
val SHORT = arrayOf("пн", "вт", "ср", "чт", "пт", "сб", "вс")

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun hm(min: Int): String {
    val m = ((min % 1440) + 1440) % 1440
    return String.format(Locale.US, "%02d:%02d", m / 60, m % 60)
}

fun clock(ms: Long): String = SimpleDateFormat("HH:mm", Locale.US).format(Date(ms))

fun dur(min: Int): String {
    val h = min / 60
    val m = min % 60
    return if (h == 0) "$m мин" else if (m == 0) "$h ч" else "$h ч $m мин"
}

fun dateText(d: LocalDate): String =
    SHORT[d.dayOfWeek.value - 1] + " " + String.format(Locale.US, "%02d.%02d", d.dayOfMonth, d.monthValue)

// ---------------- Хранилище настроек ----------------
object Store {
    private fun sp(c: Context) = c.getSharedPreferences("budilnik", Context.MODE_PRIVATE)

    fun dayOn(c: Context, d: Int): Boolean = sp(c).getBoolean("on$d", d < 5)
    fun setDayOn(c: Context, d: Int, v: Boolean) { sp(c).edit().putBoolean("on$d", v).apply() }

    fun lesson(c: Context, d: Int): Int = sp(c).getInt("lesson$d", 8 * 60)
    fun setLesson(c: Context, d: Int, v: Int) { sp(c).edit().putInt("lesson$d", v).apply() }

    fun prep(c: Context, d: Int): Int = sp(c).getInt("prep$d", 90)
    fun setPrep(c: Context, d: Int, v: Int) { sp(c).edit().putInt("prep$d", v).apply() }

    fun sleepMin(c: Context): Int = sp(c).getInt("sleep", 510)
    fun setSleep(c: Context, v: Int) { sp(c).edit().putInt("sleep", v).apply() }

    fun checkOn(c: Context): Boolean = sp(c).getBoolean("check", true)
    fun setCheck(c: Context, v: Boolean) { sp(c).edit().putBoolean("check", v).apply() }

    fun dark(c: Context): Boolean = sp(c).getBoolean("dark", true)
    fun setDark(c: Context, v: Boolean) { sp(c).edit().putBoolean("dark", v).apply() }

    fun accent(c: Context): Int = sp(c).getInt("accent", 0)
    fun setAccent(c: Context, v: Int) { sp(c).edit().putInt("accent", v).apply() }

    fun level(c: Context): Int = sp(c).getInt("level", 0)
    fun setLevel(c: Context, v: Int) { sp(c).edit().putInt("level", v).apply() }

    fun count(c: Context): Int = sp(c).getInt("count", 3)
    fun setCount(c: Context, v: Int) { sp(c).edit().putInt("count", v).apply() }

    fun soundMode(c: Context): Int = sp(c).getInt("sound", 0)
    fun setSoundMode(c: Context, v: Int) { sp(c).edit().putInt("sound", v).apply() }

    fun soundUri(c: Context): String? = sp(c).getString("uri", null)
    fun setSoundUri(c: Context, v: String?) { sp(c).edit().putString("uri", v).apply() }

    fun skips(c: Context): Set<String> = sp(c).getStringSet("skips", emptySet()) ?: emptySet()
    fun setSkips(c: Context, s: Set<String>) { sp(c).edit().putStringSet("skips", HashSet(s)).apply() }
}

// ---------------- Оформление ----------------
object Theme {
    val ACCENTS = listOf(
        "Синий" to "#3B82F6",
        "Фиолетовый" to "#8B5CF6",
        "Зелёный" to "#16A34A",
        "Оранжевый" to "#EA580C",
        "Розовый" to "#DB2777"
    )

    fun bg(c: Context): String = if (Store.dark(c)) "#0B1220" else "#F1F5F9"
    fun card(c: Context): String = if (Store.dark(c)) "#16213A" else "#FFFFFF"
    fun chip(c: Context): String = if (Store.dark(c)) "#22304F" else "#E8EEF9"
    fun line(c: Context): String = if (Store.dark(c)) "#2A3A5C" else "#E2E8F0"
    fun text(c: Context): String = if (Store.dark(c)) "#F1F5F9" else "#0F172A"
    fun muted(c: Context): String = if (Store.dark(c)) "#94A3B8" else "#64748B"
    fun accent(c: Context): String = ACCENTS[Store.accent(c).coerceIn(0, ACCENTS.size - 1)].second
}

// ---------------- Планировщик ----------------
class Slot(
    val date: LocalDate,
    val wakeAt: Long,
    val wakeMin: Int,
    val lessonMin: Int,
    val skipped: Boolean
)

object Sched {
    const val ACT_RING = "com.budilnik.app.RING"
    const val ACT_BED = "com.budilnik.app.BED"
    const val REQ_WAKE = 1
    const val REQ_BED = 2
    const val REQ_BACKUP = 3
    const val REQ_CHECK = 4
    const val REQ_SHOW = 5
    const val REQ_TEST = 9

    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    /** Все подъёмы на ближайшие 15 дней. */
    fun slots(c: Context): List<Slot> {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val skips = Store.skips(c)
        val out = ArrayList<Slot>()
        for (i in 0..14) {
            val d = today.plusDays(i.toLong())
            val idx = d.dayOfWeek.value - 1
            if (!Store.dayOn(c, idx)) continue
            val lesson = Store.lesson(c, idx)
            val wakeMin = lesson - Store.prep(c, idx)
            val at = d.atStartOfDay(zone).plusMinutes(wakeMin.toLong()).toInstant().toEpochMilli()
            out.add(Slot(d, at, wakeMin, lesson, skips.contains(d.toString())))
        }
        return out
    }

    /** Во сколько надо лечь, чтобы выспаться. */
    fun bedAt(c: Context, s: Slot): Long = s.wakeAt - Store.sleepMin(c) * 60_000L

    /** Напоминание приходит за 15 минут до сна. */
    fun remindAt(c: Context, s: Slot): Long = bedAt(c, s) - 15 * 60_000L

    private fun ringPi(c: Context, req: Int, kind: String): PendingIntent {
        val i = Intent(c, AlarmReceiver::class.java).setAction(ACT_RING).putExtra("kind", kind)
        return PendingIntent.getBroadcast(c, req, i, FLAGS)
    }

    private fun bedPi(c: Context, wakeAt: Long): PendingIntent {
        val i = Intent(c, AlarmReceiver::class.java).setAction(ACT_BED).putExtra("wakeAt", wakeAt)
        return PendingIntent.getBroadcast(c, REQ_BED, i, FLAGS)
    }

    /** Будильник «как в Часах» — самый надёжный тип, пробивает режим сна телефона. */
    fun setClock(c: Context, req: Int, at: Long, kind: String) {
        val am = c.getSystemService(AlarmManager::class.java)
        val show = PendingIntent.getActivity(c, REQ_SHOW, Intent(c, MainActivity::class.java), FLAGS)
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), ringPi(c, req, kind))
        } catch (e: SecurityException) {
            am.set(AlarmManager.RTC_WAKEUP, at, ringPi(c, req, kind))
        }
    }

    fun cancel(c: Context, req: Int) {
        c.getSystemService(AlarmManager::class.java).cancel(ringPi(c, req, "alarm"))
    }

    fun rescheduleAll(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        val now = System.currentTimeMillis()
        val list = slots(c).filter { !it.skipped }

        cancel(c, REQ_WAKE)
        am.cancel(bedPi(c, 0))

        val next = list.firstOrNull { it.wakeAt > now + 1000 }
        if (next != null) setClock(c, REQ_WAKE, next.wakeAt, "alarm")

        val bed = list.firstOrNull { remindAt(c, it) > now + 1000 }
        if (bed != null) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, remindAt(c, bed), bedPi(c, bed.wakeAt))
        }
    }

    fun skipNext(c: Context) {
        val now = System.currentTimeMillis()
        val s = slots(c).firstOrNull { !it.skipped && it.wakeAt > now } ?: return
        val today = LocalDate.now().toString()
        val set = Store.skips(c).filter { it >= today }.toMutableSet()
        set.add(s.date.toString())
        Store.setSkips(c, set)
        rescheduleAll(c)
    }
}

// ---------------- Уведомления ----------------
object Notifier {
    const val CH_ALARM = "alarm"
    const val CH_BED = "bed"
    const val ID_ALARM = 101
    const val ID_BED = 102

    fun channels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        val a = NotificationChannel(CH_ALARM, "Будильник", NotificationManager.IMPORTANCE_HIGH)
        a.setSound(null, null)
        a.enableVibration(false)
        a.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        a.setBypassDnd(true)
        nm.createNotificationChannel(a)
        val b = NotificationChannel(CH_BED, "Время ложиться спать", NotificationManager.IMPORTANCE_HIGH)
        nm.createNotificationChannel(b)
    }

    fun bed(c: Context, wakeAt: Long) {
        channels(c)
        val open = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(c, CH_BED)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("😴 Пора готовиться ко сну")
            .setContentText("Подъём в ${clock(wakeAt)}. Отложи телефон и ложись через 15 минут.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        c.getSystemService(NotificationManager::class.java).notify(ID_BED, n)
    }
}

// ---------------- Приёмники ----------------
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.action) {
            Sched.ACT_RING -> {
                val kind = i.getStringExtra("kind") ?: "alarm"
                c.startForegroundService(Intent(c, AlarmService::class.java).putExtra("kind", kind))
                if (kind == "alarm") Sched.rescheduleAll(c)
            }
            Sched.ACT_BED -> {
                Notifier.bed(c, i.getLongExtra("wakeAt", System.currentTimeMillis()))
                Sched.rescheduleAll(c)
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Sched.rescheduleAll(c)
    }
}

// ---------------- Звук ----------------
class SoundPlayer(private val c: Context) {
    private var mp: MediaPlayer? = null
    private var track: AudioTrack? = null

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    fun start(mode: Int, uriStr: String?) {
        var ok = false
        if (mode == 1) {
            val u = if (!uriStr.isNullOrEmpty()) Uri.parse(uriStr)
            else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ok = try {
                val m = MediaPlayer()
                m.setAudioAttributes(attrs)
                m.setDataSource(c, u)
                m.isLooping = true
                m.prepare()
                m.start()
                mp = m
                true
            } catch (e: Exception) {
                false
            }
        }
        if (!ok) startSiren()
    }

    /** Сирена генерируется кодом: резкие двойные писки 2200/1600 Гц — такой звук будит лучше мелодий. */
    private fun startSiren() {
        val sr = 22050
        val n = (sr * 1.5).toInt()
        val buf = ShortArray(n)
        val slot = 0.125
        for (i in 0 until n) {
            val t = i.toDouble() / sr
            val s = (t / slot).toInt()
            if (s >= 8 || s % 2 == 1) {
                buf[i] = 0
                continue
            }
            val lt = t - s * slot
            val f = if ((s / 2) % 2 == 0) 2200.0 else 1600.0
            val env = minOf(1.0, lt / 0.004, (slot - lt) / 0.004)
            var x = Math.sin(2 * Math.PI * f * t) * 1.6
            if (x > 1.0) x = 1.0
            if (x < -1.0) x = -1.0
            buf[i] = (x * env * 32000).toInt().toShort()
        }
        val t = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sr)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(n * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        t.write(buf, 0, n)
        t.setLoopPoints(0, n, -1)
        t.play()
        track = t
    }

    fun setVolume(v: Float) {
        try { mp?.setVolume(v, v) } catch (e: Exception) { }
        try { track?.setVolume(v) } catch (e: Exception) { }
    }

    fun stop() {
        try { mp?.stop() } catch (e: Exception) { }
        try { mp?.release() } catch (e: Exception) { }
        mp = null
        try { track?.stop() } catch (e: Exception) { }
        try { track?.release() } catch (e: Exception) { }
        track = null
    }
}

// ---------------- Сервис: держит звук, пока не решишь примеры ----------------
class AlarmService : Service() {
    private var sound: SoundPlayer? = null
    private var wl: PowerManager.WakeLock? = null
    private val h = Handler(Looper.getMainLooper())
    private var vol = 0.25f

    private val ramp = object : Runnable {
        override fun run() {
            if (vol < 1f) {
                vol = minOf(1f, vol + 0.05f)
                sound?.setVolume(vol)
                h.postDelayed(this, 1000)
            }
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val kind = i?.getStringExtra("kind") ?: "alarm"
        Notifier.channels(this)

        val open = Intent(this, AlarmActivity::class.java)
            .putExtra("kind", kind)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(
            this, 0, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = when (kind) {
            "check" -> "Ты точно встал?"
            "test" -> "Тест будильника"
            else -> "⏰ ПОДЪЁМ!"
        }
        val n = Notification.Builder(this, Notifier.CH_ALARM)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText("Нажми и реши примеры, чтобы выключить")
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(Notifier.ID_ALARM, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(Notifier.ID_ALARM, n)
        }

        // Запасной будильник: если телефон убьёт приложение или ты не выключил — зазвонит снова через 5 минут
        Sched.setClock(this, Sched.REQ_BACKUP, System.currentTimeMillis() + 5 * 60_000L, kind)

        if (wl == null) {
            val pm = getSystemService(PowerManager::class.java)
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "budilnik:ring")
            wl?.acquire(10 * 60 * 1000L)
        }

        if (sound == null) {
            try {
                val am = getSystemService(AudioManager::class.java)
                am.setStreamVolume(
                    AudioManager.STREAM_ALARM,
                    am.getStreamMaxVolume(AudioManager.STREAM_ALARM),
                    0
                )
            } catch (e: Exception) { }
            val sp = SoundPlayer(this)
            sp.start(Store.soundMode(this), Store.soundUri(this))
            sp.setVolume(vol)
            sound = sp
            h.postDelayed(ramp, 1000)

            try {
                val v = getSystemService(Vibrator::class.java)
                v?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 400), 0))
            } catch (e: Exception) { }
        }

        try { startActivity(open) } catch (e: Exception) { }
        return START_STICKY
    }

    override fun onDestroy() {
        h.removeCallbacks(ramp)
        sound?.stop()
        sound = null
        try { getSystemService(Vibrator::class.java)?.cancel() } catch (e: Exception) { }
        try { if (wl?.isHeld == true) wl?.release() } catch (e: Exception) { }
        wl = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}

// ---------------- Экран будильника с примерами ----------------
class AlarmActivity : Activity() {
    private var kind = "alarm"
    private var need = 3
    private var done = 0
    private var answer = 0
    private val rnd = Random()
    private lateinit var qView: TextView
    private lateinit var progress: TextView
    private lateinit var msg: TextView
    private lateinit var input: EditText

    @Suppress("DEPRECATION")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        )
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        )
        kind = intent.getStringExtra("kind") ?: "alarm"
        need = if (kind == "check") 1 else Store.count(this)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.parseColor("#0F172A"))
            setPadding(dp(24), dp(40), dp(24), dp(24))
        }

        fun label(t: String, size: Float, color: String, bold: Boolean = false): TextView =
            TextView(this).apply {
                text = t
                textSize = size
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor(color))
                if (bold) setTypeface(null, Typeface.BOLD)
                setPadding(0, dp(6), 0, dp(6))
            }

        col.addView(label(if (kind == "check") "Ты точно встал?" else "⏰ ПОДЪЁМ!", 34f, "#FFFFFF", true))
        col.addView(TextClock(this).apply {
            format24Hour = "HH:mm"
            format12Hour = "HH:mm"
            textSize = 64f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FBBF24"))
        })
        msg = label(
            if (kind == "check") "Реши 1 пример, чтобы выключить" else "Реши примеров: $need — и будильник замолчит",
            18f, "#CBD5E1"
        )
        col.addView(msg)
        progress = label("", 16f, "#94A3B8")
        col.addView(progress)
        qView = label("", 52f, "#FFFFFF", true)
        col.addView(qView)

        input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            textSize = 32f
            gravity = Gravity.CENTER
            hint = "ответ"
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E293B"))
                cornerRadius = dp(16).toFloat()
            }
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, _, _ ->
                checkAnswer()
                true
            }
        }
        col.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val ok = Button(this).apply {
            text = "Проверить"
            textSize = 20f
            transformationMethod = null
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(Theme.accent(this@AlarmActivity)))
                cornerRadius = dp(18).toFloat()
            }
            setOnClickListener { checkAnswer() }
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(16)
        col.addView(ok, lp)

        val sv = ScrollView(this)
        sv.isFillViewport = true
        sv.addView(col)
        setContentView(sv)

        newProblem()
        input.requestFocus()
    }

    private fun newProblem() {
        val q: String
        val lvl = Store.level(this) // 0 = очень лёгкие, 1 = лёгкие, 2 = средние
        val taskType = if (lvl == 0) rnd.nextInt(2) else rnd.nextInt(3)
        when (taskType) {
            0 -> {
                val a = if (lvl == 0) 2 + rnd.nextInt(8) else if (lvl == 1) 5 + rnd.nextInt(21) else 10 + rnd.nextInt(31)
                val b = if (lvl == 0) 2 + rnd.nextInt(8) else if (lvl == 1) 3 + rnd.nextInt(13) else 3 + rnd.nextInt(17)
                q = "$a + $b"
                answer = a + b
            }
            1 -> {
                val a = if (lvl == 0) 10 + rnd.nextInt(10) else if (lvl == 1) 15 + rnd.nextInt(26) else 20 + rnd.nextInt(41)
                val b = if (lvl == 0) 2 + rnd.nextInt(8) else if (lvl == 1) 3 + rnd.nextInt(13) else 3 + rnd.nextInt(17)
                q = "$a − $b"
                answer = a - b
            }
            else -> {
                val a = 2 + rnd.nextInt(8)
                val b = if (lvl == 1) 2 + rnd.nextInt(3) else 2 + rnd.nextInt(4)
                q = "$a × $b"
                answer = a * b
            }
        }
        qView.text = "$q = ?"
        progress.text = "Решено: $done из $need"
    }

    private fun checkAnswer() {
        val v = input.text.toString().trim().toIntOrNull()
        input.setText("")
        if (v == answer) {
            done++
            if (done >= need) {
                dismissAlarm()
            } else {
                msg.text = "Верно! Ещё ${need - done}"
                msg.setTextColor(Color.parseColor("#4ADE80"))
                newProblem()
            }
        } else {
            msg.text = "Неверно, попробуй ещё"
            msg.setTextColor(Color.parseColor("#F87171"))
            newProblem()
        }
    }

    private fun dismissAlarm() {
        stopService(Intent(this, AlarmService::class.java))
        Sched.cancel(this, Sched.REQ_BACKUP)
        getSystemService(NotificationManager::class.java).cancel(Notifier.ID_ALARM)
        if (kind == "alarm" && Store.checkOn(this)) {
            // Через 10 минут спросим «ты точно встал?», чтобы не уснул обратно
            Sched.setClock(this, Sched.REQ_CHECK, System.currentTimeMillis() + 10 * 60_000L, "check")
        }
        finish()
    }

    // Кнопка «назад» не выключает будильник
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
    }
}

// ---------------- Главный экран ----------------
class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var sv: ScrollView
    private val ui = Handler(Looper.getMainLooper())
    private val match = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        sv = ScrollView(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(40), dp(16), dp(32))
        }
        sv.addView(root)
        setContentView(sv)
        Notifier.channels(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        Sched.rescheduleAll(this)
        render()
    }

    // ---- мелкие помощники для интерфейса ----
    // Старые цвета текста заменяются на цвета выбранной темы
    private fun themed(c: String?): Int = Color.parseColor(
        when (c) {
            null, "#1E293B", "#0F172A" -> Theme.text(this)
            "#64748B", "#475569" -> Theme.muted(this)
            "#2563EB" -> Theme.accent(this)
            else -> c ?: Theme.text(this)
        }
    )

    private fun tv(t: String, size: Float = 15f, bold: Boolean = false, color: String? = null): TextView =
        TextView(this).apply {
            text = t
            textSize = size
            setTextColor(themed(color))
            if (bold) setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(3), 0, dp(3))
        }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = GradientDrawable().apply {
            setColor(Color.parseColor(Theme.card(this@MainActivity)))
            setStroke(dp(1), Color.parseColor(Theme.line(this@MainActivity)))
            cornerRadius = dp(20).toFloat()
        }
        val lp = LinearLayout.LayoutParams(match, wrap)
        lp.topMargin = dp(12)
        layoutParams = lp
    }

    private fun btn(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        transformationMethod = null
        textSize = 15f
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setTextColor(Color.parseColor(Theme.text(this@MainActivity)))
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = GradientDrawable().apply {
            setColor(Color.parseColor(Theme.chip(this@MainActivity)))
            cornerRadius = dp(14).toFloat()
        }
        setOnClickListener { onClick() }
        val lp = LinearLayout.LayoutParams(match, wrap)
        lp.topMargin = dp(6)
        layoutParams = lp
    }

    private fun pick(title: String, labels: List<String>, onPick: (Int) -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(labels.toTypedArray()) { _, which -> onPick(which) }
            .show()
    }

    // ---- главный экран ----
    private fun render() {
        sv.setBackgroundColor(Color.parseColor(Theme.bg(this)))
        applyBars()
        root.removeAllViews()
        root.addView(tv("⏰ Будильник для школы", 26f, true, "#0F172A"))

        val now = System.currentTimeMillis()
        val slots = Sched.slots(this)
        val next = slots.firstOrNull { !it.skipped && it.wakeAt > now }

        val st = card().apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor(Theme.accent(this@MainActivity)))
                cornerRadius = dp(24).toFloat()
            }
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        if (next == null) {
            st.addView(tv("Нет ближайших будильников. Включи учебные дни ниже 👇", 16f, false, "#FFFFFF"))
        } else {
            st.addView(tv("Следующий подъём", 14f, false, "#E2E8F0"))
            st.addView(tv(dateText(next.date) + " в " + clock(next.wakeAt), 36f, true, "#FFFFFF"))
            st.addView(
                tv(
                    "😴 Ложись спать в ${clock(Sched.bedAt(this, next))} — это ${dur(Store.sleepMin(this))} сна. Напомню за 15 минут.",
                    14f, false, "#F1F5F9"
                )
            )
        }
        val skipped = slots.filter { it.skipped && it.wakeAt > now }
        if (skipped.isNotEmpty()) {
            st.addView(tv("🚫 Пропущено: " + skipped.joinToString(", ") { dateText(it.date) }, 14f, false, "#FEF3C7"))
        }
        root.addView(st)

        root.addView(btn("🚫 В ближайший день нет школы — пропустить") {
            Sched.skipNext(this)
            render()
        })
        if (skipped.isNotEmpty()) {
            root.addView(btn("↩️ Вернуть пропущенные дни") {
                Store.setSkips(this, emptySet())
                Sched.rescheduleAll(this)
                render()
            })
        }
        root.addView(btn("🔔 Проверить будильник (зазвонит через 10 секунд)") {
            Sched.setClock(this, Sched.REQ_TEST, System.currentTimeMillis() + 10_000L, "test")
            Toast.makeText(this, "Заблокируй экран и жди 10 секунд", Toast.LENGTH_LONG).show()
        })

        // ---- сон и звук ----
        val set = card()
        set.addView(tv("Сон и звук", 18f, true))
        set.addView(btn("😴 Сколько спать: ${dur(Store.sleepMin(this))}") {
            val opts = (420..600 step 30).toList()
            pick("Сколько времени нужно спать?", opts.map { dur(it) }) {
                Store.setSleep(this, opts[it])
                Sched.rescheduleAll(this)
                render()
            }
        })
        set.addView(btn("🌗 Тема: ${if (Store.dark(this)) "тёмная" else "светлая"}") {
            Store.setDark(this, !Store.dark(this))
            render()
        })
        set.addView(btn("🎨 Цвет: ${Theme.ACCENTS[Store.accent(this).coerceIn(0, Theme.ACCENTS.size - 1)].first}") {
            pick("Цвет приложения", Theme.ACCENTS.map { it.first }) {
                Store.setAccent(this, it)
                render()
            }
        })
        val lvlNames = listOf("Очень лёгкие (до 20)", "Лёгкие", "Средние")
        set.addView(btn("🧮 Сложность примеров: ${lvlNames[Store.level(this).coerceIn(0, 2)]}") {
            pick("Сложность примеров", lvlNames) {
                Store.setLevel(this, it)
                render()
            }
        })
        set.addView(btn("🔢 Сколько примеров решать: ${Store.count(this)}") {
            val opts = listOf(1, 2, 3, 4, 5)
            pick("Сколько примеров решать?", opts.map { "$it" }) {
                Store.setCount(this, opts[it])
                render()
            }
        })
        val modeText = if (Store.soundMode(this) == 0) "📢 Сирена (самая громкая)" else "🎵 Мелодия из телефона"
        set.addView(btn("Звук: $modeText") {
            pick("Звук будильника", listOf("📢 Сирена (громче всего, рекомендую)", "🎵 Мелодия из телефона…")) {
                if (it == 0) {
                    Store.setSoundMode(this, 0)
                    render()
                } else {
                    pickRingtone()
                }
            }
        })
        val sw = Switch(this).apply {
            text = "Проверка «ты встал?» через 10 минут"
            setTextColor(Color.parseColor(Theme.text(this@MainActivity)))
            isChecked = Store.checkOn(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Store.setCheck(this@MainActivity, v) }
        }
        set.addView(sw)
        set.addView(tv("Громкость растёт постепенно, вибрация включается сама. Если не выключишь — зазвонит снова через 5 минут.", 13f, false, "#64748B"))
        root.addView(set)

        // ---- дни недели ----
        root.addView(tv("Расписание", 20f, true, "#0F172A").apply { setPadding(0, dp(18), 0, 0) })
        for (d in 0..6) {
            val on = Store.dayOn(this, d)
            val c = card()
            val daySwitch = Switch(this).apply {
                text = DAYS[d]
                textSize = 18f
                setTextColor(Color.parseColor(Theme.text(this@MainActivity)))
                isChecked = on
                setOnCheckedChangeListener { _, v ->
                    Store.setDayOn(this@MainActivity, d, v)
                    Sched.rescheduleAll(this@MainActivity)
                    ui.post { render() }
                }
            }
            c.addView(daySwitch)
            if (on) {
                val lesson = Store.lesson(this, d)
                val prep = Store.prep(this, d)
                c.addView(btn("📚 Первый урок: ${hm(lesson)}") {
                    TimePickerDialog(this, { _, h, m ->
                        Store.setLesson(this, d, h * 60 + m)
                        Sched.rescheduleAll(this)
                        render()
                    }, lesson / 60, lesson % 60, true).show()
                })
                c.addView(btn("🚌 Сборы и дорога: ${dur(prep)}") {
                    val opts = (30..180 step 15).toList()
                    pick("Сколько нужно на сборы и дорогу?", opts.map { dur(it) }) {
                        Store.setPrep(this, d, opts[it])
                        Sched.rescheduleAll(this)
                        render()
                    }
                })
                c.addView(tv("⏰ Подъём в ${hm(lesson - prep)}", 18f, true, "#2563EB"))
            } else {
                c.addView(tv("Будильник выключен", 14f, false, "#64748B"))
            }
            root.addView(c)
        }

        // ---- настройка Xiaomi ----
        val x = card()
        x.addView(tv("⚙️ Настройка Xiaomi — сделай один раз!", 18f, true, "#B91C1C"))
        x.addView(tv("Без этого MIUI/HyperOS может «убить» приложение ночью, и будильник не зазвонит.", 14f))
        x.addView(btn("1. Разрешить уведомления") { openNotif() })
        x.addView(btn("2. Автозапуск → включить") { openAutostart() })
        x.addView(btn("3. Батарея → без ограничений") { openBattery() })
        x.addView(btn("4. Полноэкранные уведомления (Android 14+)") { openFullScreen() })
        x.addView(btn("5. Другие разрешения → экран блокировки") { openAppInfo() })
        x.addView(
            tv(
                "В пункте 5 открой «Другие разрешения» и включи: «Показывать на экране блокировки» и «Всплывающие окна в фоне».\n\n" +
                    "Ещё: открой список недавних приложений, зажми карточку «Будильник» и нажми на замок 🔒. " +
                    "Планшет на ночь ставь на зарядку, звук не выключай и не смахивай приложение.",
                13f, false, "#475569"
            )
        )
        root.addView(x)
    }

    @Suppress("DEPRECATION")
    private fun applyBars() {
        val bar = Color.parseColor(Theme.bg(this))
        window.statusBarColor = bar
        window.navigationBarColor = bar
        window.decorView.systemUiVisibility =
            if (Store.dark(this)) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
    }

    // ---- открытие системных настроек ----
    private fun openAppInfo() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            Toast.makeText(this, "Открой Настройки → Приложения → Будильник", Toast.LENGTH_LONG).show()
        }
    }

    private fun openNotif() {
        try {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            )
        } catch (e: Exception) {
            openAppInfo()
        }
    }

    private fun openAutostart() {
        try {
            startActivity(
                Intent().setComponent(
                    ComponentName(
                        "com.miui.securitycenter",
                        "com.miui.permcenter.autostart.AutoStartManagementActivity"
                    )
                )
            )
        } catch (e: Exception) {
            openAppInfo()
        }
    }

    private fun openBattery() {
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            )
        } catch (e: Exception) {
            openAppInfo()
        }
    }

    private fun openFullScreen() {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName"))
                )
                return
            } catch (e: Exception) { }
        }
        Toast.makeText(this, "На твоей версии Android это уже разрешено", Toast.LENGTH_LONG).show()
    }

    private fun pickRingtone() {
        val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Выбери мелодию будильника")
        Store.soundUri(this)?.let { i.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(it)) }
        startActivityForResult(i, 2)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 2 && res == RESULT_OK) {
            val u = data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (u != null) {
                Store.setSoundUri(this, u.toString())
                Store.setSoundMode(this, 1)
            }
            render()
        }
    }
}
