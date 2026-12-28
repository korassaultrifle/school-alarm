package io.github.korassaultrifle.schoolalarm

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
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
    private var showPast = false // 지난 일정을 펼쳤는지
    private var drawnMinute = -1L

    private lateinit var scroll: ScrollView
    private lateinit var count: TextView
    private lateinit var until: TextView
    private lateinit var power: LinearLayout
    private lateinit var again: Button
    private lateinit var setup: LinearLayout
    private lateinit var days: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var each: Button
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

    /** 다시 열면 맨 위에서 오늘부터 보여요 */
    override fun onRestart() {
        super.onRestart()
        day = LocalDate.now()
        showPast = false
        scroll.scrollTo(0, 0)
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
        val paper = getColor(R.color.paper)
        val col = column().apply { setPadding(0, dp(24), 0, dp(40)) }
        count = label("", 60f, semi = true).apply {
            letterSpacing = -0.045f
            fontFeatureSettings = null
            maxLines = 1
            minHeight = dp(72) // 글자가 폭에 맞춰 작아져도 아랫줄이 움직이지 않게
            gravity = Gravity.BOTTOM
        }
        col.addView(count, params(width = MATCH_PARENT))
        until = label("", 22f).apply { setPadding(dp(24), 0, dp(24), 0) }
        col.addView(until, params(top = 2, width = MATCH_PARENT))
        power = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64)
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        col.addView(power, params(top = 14, width = MATCH_PARENT))
        again = block("", 17f, DAWN, 60) { Alarms.cancelLater(this); draw() }
        col.addView(again, params(top = 24, width = MATCH_PARENT))

        setup = column()
        col.addView(setup, params(width = MATCH_PARENT))

        days = LinearLayout(this).apply { setPadding(dp(24), dp(22), dp(24), dp(22)) }
        col.addView(days, params(width = MATCH_PARENT))
        list = column()
        col.addView(list, params(width = MATCH_PARENT))

        each = block("", 19f, paper, 60, semi = false) { openSwitches() }
        col.addView(each, params(top = 16, width = MATCH_PARENT))
        dayOff = block("", 19f, paper, 60, semi = false) {
            Store.setDayOff(this, day, day !in Store.daysOff(this))
            Alarms.reschedule(this)
            draw()
        }
        col.addView(dayOff, params(width = MATCH_PARENT))
        col.addView(block("10초 뒤에 울려 보기", 19f, paper, 60, semi = false) {
            Alarms.ringLater(this, AlarmEvent(LocalDateTime.now(), "알람 시험", "이렇게 울려요"), 10)
            Toast.makeText(this, "화면을 끄고 기다려 보세요", Toast.LENGTH_LONG).show()
        }, params(width = MATCH_PARENT))
        col.addView(block("체중 기록 열기", 19f, paper, 60, semi = false) { open(WEIGHT) }, params(width = MATCH_PARENT))
        foot = label("", 15f, getColor(R.color.muted)).apply { setPadding(dp(24), 0, dp(24), 0) }
        col.addView(foot, params(top = 16, width = MATCH_PARENT))

        scroll = ScrollView(this).apply {
            setBackgroundColor(paper)
            isVerticalScrollBarEnabled = false
            addView(col)
        }
        setContentView(scroll)
    }

    private fun draw() {
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        drawnMinute = System.currentTimeMillis() / 60_000
        val daysOff = Store.daysOff(this)
        val switches = Store.switches(this)
        val keys = schedule.keys(today)
        val off = switches.isOff(keys)
        val next = if (off) null else schedule.eventsAfter(now, daysOff, muted = switches.muted).firstOrNull()
        val left = next?.let { remaining((Duration.between(now, it.at).seconds + 59) / 60) }

        drawNext(today, next, left, off)
        drawPower(off, keys)
        drawSetup()
        drawDays(today, daysOff)

        list.removeAllViews()
        val items = schedule.itemsOn(day, daysOff)
        val holiday = schedule.holiday(day)
        val empty = if (holiday != null) "$holiday, 알바 쉬는 날이에요." else "이날은 알람이 없어요."
        if (holiday != null || items.isEmpty()) list.addView(label(empty, 21f, semi = true).apply { setPadding(dp(24), 0, dp(24), dp(20)) })
        Bands(
            this,
            minute = if (day == today) now.hour * 60 + now.minute else -1,
            next = if (next != null && left != null && next.at.toLocalDate() == day && day == today) next.at.hour * 60 + next.at.minute to left else null,
            muted = switches.muted,
            off = off,
            showPast = showPast,
            onShowPast = { showPast = it; draw() },
            onPick = ::openSwitches,
        ).into(list, items)

        val quiet = keys.count { it in switches.muted }
        each.text = if (off || quiet == 0) "하나씩 켜고 끄기" else "하나씩 켜고 끄기 (${quiet}개 꺼짐)"

        dayOff.visibility = if (schedule.worksOn(day)) View.VISIBLE else View.GONE
        dayOff.text = if (day in daysOff) "다시 출근하는 날로 바꾸기" else "이날은 알바 쉬기"
        foot.text = "${shortDate(schedule.until)}까지의 시간표예요."
    }

    private fun drawNext(today: LocalDate, next: AlarmEvent?, left: String?, off: Boolean) {
        count.text = if (off) "꺼짐" else left ?: "없음"
        count.fit(count.text.toString(), wide = resources.displayMetrics.widthPixels - dp(48), max = 60)
        count.setPadding((dp(24) - count.textSize * 0.05f).toInt(), 0, 0, 0) // 큰 글자는 왼쪽 여백이 커 보여서 아랫줄에 맞춰요
        until.text = if (off) {
            "켤 때까지 아무것도 안 울려요."
        } else if (next == null) {
            "남은 알람이 없어요. 새 시간표가 필요해요."
        } else {
            val word = when (val d = next.at.toLocalDate()) {
                today -> ""
                today.plusDays(1) -> "내일 "
                else -> weekday(d, TextStyle.FULL) + " "
            }
            "$word${hhmm(next.at)} ${next.title}"
        }
        val later = Alarms.laterAt(this)
        again.visibility = if (later == null) View.GONE else View.VISIBLE
        if (later != null) again.text = "${hhmm(later)}에 다시 울리기로 했어요. 눌러서 취소"
    }

    /** 알람을 통째로 켜고 끄는 줄. 꺼 두면 검은 줄이 돼서 잊지 않게 */
    private fun drawPower(off: Boolean, keys: Set<String>) {
        val back = getColor(if (off) R.color.ink else R.color.paper)
        val ink = inkOn(back)
        power.visibility = if (keys.isEmpty()) View.GONE else View.VISIBLE
        power.contentDescription = if (off) "알람 꺼짐" else "알람 켜짐"
        power.setBackgroundColor(back)
        power.press(ink) {
            Alarms.switch(this, Store.switches(this).flipAll(keys))
            draw()
        }
        power.removeAllViews()
        power.addView(label("알람", 21f, ink, semi = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        power.addView(Toggle(this, !off, ink, back, high = 36))
    }

    private fun drawDays(today: LocalDate, off: Set<LocalDate>) {
        days.removeAllViews()
        for (i in 0L..6L) {
            val d = today.plusDays(i)
            val on = d == day
            val cell = column().apply {
                isClickable = true
                isFocusable = true
                isSelected = on
                contentDescription = longDate(d)
                setOnClickListener { day = d; showPast = false; draw() }
            }
            cell.addView(Strip(this, schedule.stripes(d, off)), LinearLayout.LayoutParams(MATCH_PARENT, dp(54)))
            cell.addView(label("${weekday(d, TextStyle.SHORT)} ${d.dayOfMonth}", 14f, getColor(if (on) R.color.ink else R.color.muted), semi = on).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
                maxLines = 1
            }, params(top = 7))
            days.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (i < 6) marginEnd = dp(10) })
        }
    }

    // 알람이 제대로 울리는 데 필요한 폰 설정

    private fun drawSetup() {
        setup.removeAllViews()
        val todo = missing()
        if (todo.isEmpty()) return
        val ink = getColor(R.color.ink)
        val box = column().apply {
            setBackgroundColor(ink)
            setPadding(dp(24), dp(22), dp(24), dp(10))
        }
        box.addView(label("알람이 제대로 울리게 켜 주세요", 21f, Color.WHITE, semi = true), params(width = MATCH_PARENT))
        todo.forEach { (text, fix) ->
            box.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(label(text, 19f, Color.WHITE), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(block("켜기", 19f, ink, 56, onClick = fix).apply {
                    setTextColor(DAWN)
                    setPadding(dp(20), 0, 0, 0)
                    contentDescription = "$text 켜기"
                })
            }, params(width = MATCH_PARENT))
        }
        setup.addView(box, params(top = 24, width = MATCH_PARENT))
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

    private fun openSwitches() = startActivity(Intent(this, SwitchActivity::class.java))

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
