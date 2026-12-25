package io.github.korassaultrifle.schoolalarm

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.SpannableString
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

class MainActivity : Screen() {
    private val tick = Handler(Looper.getMainLooper())
    private lateinit var schedule: Schedule
    private var day: LocalDate = LocalDate.now()
    private var drawnMinute = -1L

    private lateinit var date: TextView
    private lateinit var count: TextView
    private lateinit var until: TextView
    private lateinit var again: Button
    private lateinit var setup: LinearLayout
    private lateinit var days: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var dayOff: Button
    private lateinit var foot: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Alarms.channels(this)
        schedule = Store.load(this)
        build()
        if (savedInstanceState == null) {
            if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) askNotifications()
            openLink(intent)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openLink(intent)
    }

    override fun onResume() {
        super.onResume()
        keepAlarms()
        if (RingService.current != null) startActivity(Intent(this, AlarmActivity::class.java))
        if (day < LocalDate.now()) day = LocalDate.now()
        draw()
        tick.post(object : Runnable {
            override fun run() {
                if (System.currentTimeMillis() / 60_000 != drawnMinute) draw()
                tick.postDelayed(this, 1000)
            }
        })
        Thread {
            val changed = Store.refresh(applicationContext)
            if (changed) Alarms.reschedule(applicationContext)
            if (changed) runOnUiThread { schedule = Store.load(this); draw() }
        }.start()
    }

    override fun onPause() {
        tick.removeCallbacksAndMessages(null)
        keepAlarms()
        super.onPause()
    }

    /** 앱을 강제 중지하면 폰이 걸어 둔 알람을 다 지워요. 그래서 열 때와 나갈 때마다 다시 걸어요 */
    private fun keepAlarms() {
        RefreshJob.ensure(this)
        Alarms.reschedule(this)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) = draw()

    private fun build() {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(28), dp(24), dp(40))
        }
        count = label("", 0f, R.color.go, bold = true).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 68f) // 글자 크게 설정을 써도 한 줄에 들어가게
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            maxLines = 1
        }
        col.addView(count)
        until = label("", 17f, R.color.fg)
        col.addView(until, params(top = 6))
        again = button("", main = false) { Alarms.cancelLater(this); draw() }
        col.addView(again)

        setup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(setup, params(width = MATCH_PARENT))

        days = LinearLayout(this)
        col.addView(days, params(top = 36, width = MATCH_PARENT))
        date = label("", 17f, R.color.fg, bold = true)
        col.addView(date, params(top = 20))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(list, params(top = 6, width = MATCH_PARENT))
        dayOff = button("", main = false) {
            Store.setDayOff(this, day, day !in Store.daysOff(this))
            Alarms.reschedule(this)
            draw()
        }
        col.addView(dayOff, params(top = 8))

        col.addView(button("10초 뒤에 울려 보기", main = false) {
            Alarms.ringLater(this, AlarmEvent(LocalDateTime.now(), "알람 시험", "이렇게 울려요"), 10)
            Toast.makeText(this, "화면을 끄고 기다려 보세요", Toast.LENGTH_LONG).show()
        }, params(top = 28))
        col.addView(button("체중 기록 열기", main = false) { open(WEIGHT) })
        foot = label("", 14f, R.color.muted)
        col.addView(foot, params(top = 12))

        setContentView(ScrollView(this).apply {
            setBackgroundColor(getColor(R.color.bg))
            isVerticalScrollBarEnabled = false
            addView(col)
        })
    }

    private fun draw() {
        val now = LocalDateTime.now()
        drawnMinute = System.currentTimeMillis() / 60_000
        date.text = longDate(day)
        drawNext(now)
        drawSetup()
        drawDays(now.toLocalDate())
        drawList(now)
        foot.text = "${shortDate(schedule.until)}까지의 시간표예요."
    }

    private fun drawNext(now: LocalDateTime) {
        val ev = schedule.eventsAfter(now, Store.daysOff(this)).firstOrNull()
        if (ev == null) {
            count.text = "없음"
            until.text = "남은 알람이 없어요. 새 시간표가 필요해요."
        } else {
            val minutes = (Duration.between(now, ev.at).seconds + 59) / 60
            count.text = remaining(minutes)
            val d = ev.at.toLocalDate()
            val word = when (d) {
                now.toLocalDate() -> ""
                now.toLocalDate().plusDays(1) -> "내일 "
                else -> weekday(d, TextStyle.FULL) + " "
            }
            until.text = "$word${hhmm(ev.at)} ${ev.title}까지"
        }
        val later = Alarms.laterAt(this)
        again.visibility = if (later == null) View.GONE else View.VISIBLE
        if (later != null) again.text = "${hhmm(later)}에 다시 울리기로 했어요. 눌러서 취소"
    }

    /** "7시간 32분"에서 숫자는 크게, 단위는 작게 */
    private fun remaining(minutes: Long): CharSequence {
        val (d, h, m) = Triple(minutes / 1440, minutes / 60 % 24, minutes % 60)
        val text = when {
            d > 0 -> "${d}일" + if (h > 0) " ${h}시간" else ""
            h > 0 -> "${h}시간" + if (m > 0) " ${m}분" else ""
            else -> "${m}분"
        }
        return SpannableString(text).apply {
            Regex("[가-힣]+").findAll(text).forEach { setSpan(RelativeSizeSpan(0.42f), it.range.first, it.range.last + 1, 0) }
        }
    }

    private fun drawDays(today: LocalDate) {
        days.removeAllViews()
        for (i in 0L..6L) {
            val d = today.plusDays(i)
            val on = d == day
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(8), 0, dp(8))
                isClickable = true
                isFocusable = true
                isSelected = on
                contentDescription = longDate(d)
                setOnClickListener { day = d; draw() }
            }
            cell.addView(label(weekday(d, TextStyle.SHORT), 14f, if (on) R.color.fg else R.color.muted))
            cell.addView(label("${d.dayOfMonth}", 20f, if (on) R.color.go else R.color.muted, bold = on).apply {
                fontFeatureSettings = "tnum"
            }, params(top = 2))
            days.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
    }

    private fun drawList(now: LocalDateTime) {
        list.removeAllViews()
        val off = Store.daysOff(this)
        val isToday = day == now.toLocalDate()
        val minute = now.hour * 60 + now.minute
        val holiday = schedule.holiday(day)
        if (holiday != null) list.addView(label("$holiday, 알바 쉬는 날이에요.", 15f, R.color.muted), params(top = 8))
        val items = schedule.itemsOn(day, off)
        items.forEach { list.addView(row(it, isToday, minute)) }
        if (items.isEmpty() && holiday == null) list.addView(label("이날은 알람이 없어요.", 15f, R.color.muted), params(top = 8))

        dayOff.visibility = if (schedule.worksOn(day)) View.VISIBLE else View.GONE
        dayOff.text = if (day in off) "다시 출근하는 날로 바꾸기" else "이날은 알바 쉬기"
    }

    private fun row(it: Item, isToday: Boolean, minute: Int): View {
        val live = isToday && minute >= it.start && minute < it.end
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(9), 0, dp(9))
            alpha = if (isToday && minute >= it.end) 0.4f else 1f
        }
        val quiet = it.ring == Ring.NONE
        row.addView(label(hhmm(it.start), 17f, if (quiet) R.color.muted else R.color.fg).apply {
            fontFeatureSettings = "tnum"
        }, LinearLayout.LayoutParams(dp(68), WRAP_CONTENT))
        row.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(it.name, 17f, if (quiet) R.color.muted else R.color.fg, bold = it.ring == Ring.LOUD))
            val note = if (quiet && it.note.isEmpty()) "${hhmm(it.end)}까지" else it.note
            if (note.isNotEmpty()) addView(label(note, 14f, R.color.muted))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (live) row.addView(label("지금", 14f, R.color.done, bold = true))
        else if (it.ring == Ring.LOUD) row.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_bell)
            contentDescription = "끌 때까지 울리는 알람"
        }, LinearLayout.LayoutParams(dp(22), dp(22)))
        return row
    }

    // 알람이 제대로 울리는 데 필요한 폰 설정

    private fun drawSetup() {
        setup.removeAllViews()
        val todo = missing()
        if (todo.isEmpty()) return
        setup.addView(label("알람이 제대로 울리게 켜 주세요", 17f, R.color.fg, bold = true), params(top = 32))
        todo.forEach { (text, fix) ->
            setup.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(label(text, 17f, R.color.fg), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(button("켜기", main = false, onClick = fix).apply {
                    setTextColor(getColor(R.color.go))
                    typeface = BOLD
                    setPadding(dp(16), dp(12), dp(4), dp(12))
                    contentDescription = "$text 켜기"
                })
            }, params(width = MATCH_PARENT))
        }
    }

    @SuppressLint("BatteryLife")
    private fun missing(): List<Pair<String, () -> Unit>> {
        val me = Uri.parse("package:$packageName")
        val out = ArrayList<Pair<String, () -> Unit>>()
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) out += "알림 받기" to { askNotifications() }
        if (!Alarms.canExact(this) && Build.VERSION.SDK_INT >= 31)
            out += "정해진 시각에 울리기" to { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, me)) }
        if (Build.VERSION.SDK_INT >= 34 && !getSystemService(NotificationManager::class.java).canUseFullScreenIntent())
            out += "잠금 화면에 띄우기" to { startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, me)) }
        if (!getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName))
            out += "배터리 절약에서 빼기" to { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, me)) }
        val am = getSystemService(AudioManager::class.java)
        if (am.getStreamVolume(AudioManager.STREAM_ALARM) * 3 < am.getStreamMaxVolume(AudioManager.STREAM_ALARM))
            out += "알람 음량 키우기" to { startActivity(Intent(Settings.Panel.ACTION_VOLUME)) }
        return out
    }

    /** 처음엔 권한 창을 띄우고, 이미 거절했으면 폰 설정을 열어요 */
    private fun askNotifications() {
        val p = Store.prefs(this)
        if (Build.VERSION.SDK_INT >= 33 && (!p.getBoolean("asked", false) || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            p.edit().putBoolean("asked", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        } else {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    private fun openLink(intent: Intent) {
        val link = intent.getStringExtra("link").orEmpty()
        intent.removeExtra("link")
        if (link.isNotEmpty()) open(link)
    }

    /** 체중 기록은 크롬에 저장돼 있어서 크롬으로 먼저 열어요 */
    private fun open(link: String) {
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(link))
        try {
            startActivity(Intent(view).setPackage("com.android.chrome"))
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(view)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, "열 수 있는 브라우저가 없어요", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun weekday(d: LocalDate, style: TextStyle): String = d.dayOfWeek.getDisplayName(style, Locale.KOREAN)
    private fun shortDate(d: LocalDate) = "${d.monthValue}월 ${d.dayOfMonth}일"
    private fun longDate(d: LocalDate) = "${shortDate(d)} ${weekday(d, TextStyle.FULL)}"

    companion object {
        private const val WEIGHT = "https://korassaultrifle.github.io/school-alarm/#weight"
    }
}
