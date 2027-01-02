package io.github.korassaultrifle.schoolalarm

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

object Alarms {
    const val RINGING = "ringing"
    private const val SOFT = "soft"
    private const val BACKUP = "backup"
    private const val QUIET = "quiet"
    private const val PEEK = "peek"
    const val SNOOZE_MIN = 5L

    private const val FIRST = 100 // 알람 자리 번호 100~123
    private const val COUNT = 24 // 열흘 치쯤 미리 걸어 둬요. 하나가 빠져도 다음 것이 울리게
    private const val SNOOZE = 90
    private const val EVENING = 91 // 모두 끄기가 저절로 풀리는 때
    private const val SOFT_ID = 11
    private const val BACKUP_ID = 12
    private const val QUIET_ID = 13
    private const val PEEK_ID = 14
    private const val ASK_ID = 15

    fun canExact(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun reschedule(ctx: Context) {
        val now = LocalDateTime.now()
        val last = Store.lastRung(ctx, now) ?: now.also { Store.setRung(ctx, it) }
        val schedule = Store.load(ctx)
        val switches = Store.switches(ctx)
        val events = schedule.eventsAfter(ringFrom(last, now), Store.daysOff(ctx), COUNT, switches)
        for (i in 0 until COUNT) {
            val ev = events.getOrNull(i)
            if (ev != null) set(ctx, FIRST + i, ev, 0) else cancel(ctx, FIRST + i)
        }
        val until = switches.offUntil?.takeIf { now < it }
        if (until == null) cancel(ctx, EVENING)
        else put(ctx, EVENING, Intent(ctx, AlarmReceiver::class.java).putExtra("evening", true), until, loud = false)
        // 점심을 묻는 동안에는 치워요. 두 알림이 같이 있으면 안드로이드 16이 묶어서 시각 단추를 가려요
        val asking = schedule.toPick(now, Store.daysOff(ctx))?.let { it.key !in switches.muted } == true
        val off = switches.isOff(schedule.keys(now.toLocalDate(), switches.extra), now) && !asking && RingService.current == null
        remind(ctx, if (off) schedule.offNote(now, Store.daysOff(ctx), switches) else null)
        Log.i(TAG, "알람 ${events.size}개, 다음은 ${events.firstOrNull()}")
        runCatching { Widget.refresh(ctx) }.onFailure { Log.w(TAG, "위젯을 못 그림", it) } // 위젯 때문에 알람이 멈추면 안 돼요
    }

    /** 켜고 끈 걸 저장하고 알람을 다시 걸어요 */
    fun switch(ctx: Context, to: Switches) {
        val now = LocalDateTime.now()
        Store.setSwitches(ctx, to)
        Store.setRung(ctx, now) // 꺼 둔 동안 지나간 알람이 켜자마자 울리지 않게
        if (to.allOff(now)) cancelLater(ctx)
        reschedule(ctx)
    }

    /** 저녁이 돼서 저절로 켜졌을 때. 「꺼져 있어요」 알림 대신 다음 알람을 소리 없이 알려 줘요 */
    fun backOn(ctx: Context) {
        reschedule(ctx)
        val now = LocalDateTime.now()
        val switches = Store.switches(ctx)
        if (switches.allOff(now)) return // 그사이에 다시 껐을 때
        val next = Store.load(ctx).nextRing(now, Store.daysOff(ctx), switches) ?: return
        val text = "다음은 ${nearDay(next.at.toLocalDate(), now.toLocalDate())}${hhmm(next.at)} ${isA(next.title)}"
        post(ctx, QUIET_ID, quiet(ctx, "알람을 다시 켰어요", text).setAutoCancel(true).setTimeoutAfter(4 * 60 * 60_000L).build())
    }

    /** 오늘 점심 시각을 고르면 그 시각에 맞춰 다시 걸어요 */
    fun pick(ctx: Context, d: LocalDate, minute: Int) {
        val now = LocalDateTime.now()
        val switches = Store.switches(ctx)
        val asked = Store.load(ctx).itemsOn(d, Store.daysOff(ctx)).firstOrNull { it.undecided && it.key !in switches.muted }
        // 다 꺼 둔 동안에도 물어보고 골랐으니 점심 진동만 켜요. 고른 걸 바꿀 때는 켜고 끈 걸 건드리지 않아요
        if (asked != null && switches.allOff(now)) Store.setSwitches(ctx, switches.copy(kept = switches.kept + asked.key))
        Store.setPick(ctx, d, minute)
        Store.setRung(ctx, now) // 방금 지나간 시각을 골라도 바로 진동이 오지 않게
        NotificationManagerCompat.from(ctx).cancel(ASK_ID)
        reschedule(ctx)
    }

    /** 시작 시각을 바꾸면 알람도 따라가요. day가 없으면 앞으로 계속, to가 없으면 원래대로 */
    fun move(ctx: Context, item: Item, day: LocalDate?, to: Int?) {
        Store.setMove(ctx, item, day, to)
        Store.setRung(ctx, LocalDateTime.now()) // 방금 지나간 시각으로 바꿔도 바로 울리지 않게
        reschedule(ctx)
    }

    /** 지금 울리는 것도, 10분 안에 울릴 것도 없는지 */
    fun calm(ctx: Context): Boolean {
        val now = LocalDateTime.now()
        val next = Store.load(ctx).eventsAfter(now.minusMinutes(1), Store.daysOff(ctx), switches = Store.switches(ctx)).firstOrNull()
        return RingService.current == null && laterAt(ctx) == null && (next == null || next.at > now.plusMinutes(10))
    }

    private fun set(ctx: Context, code: Int, ev: AlarmEvent, round: Int) {
        val fire = Intent(ctx, AlarmReceiver::class.java).putEvent(ev).putExtra("round", round).putExtra("again", code == SNOOZE)
        put(ctx, code, fire, ev.at, ev.loud)
    }

    private fun put(ctx: Context, code: Int, fire: Intent, time: LocalDateTime, loud: Boolean) {
        val pi = PendingIntent.getBroadcast(ctx, code, fire, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val at = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val am = ctx.getSystemService(AlarmManager::class.java)
        when {
            !canExact(ctx) -> am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            loud -> am.setAlarmClock(AlarmManager.AlarmClockInfo(at, openApp(ctx)), pi)
            else -> am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    private fun cancel(ctx: Context, code: Int) {
        val pi = PendingIntent.getBroadcast(
            ctx, code, Intent(ctx, AlarmReceiver::class.java), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        ctx.getSystemService(AlarmManager::class.java).cancel(pi)
        pi.cancel()
    }

    /** 몇 초 뒤에 한 번 울려 보기, 5분 뒤 다시 울리기 */
    fun ringLater(ctx: Context, ev: AlarmEvent, seconds: Long, round: Int = 0) {
        val at = LocalDateTime.now().plusSeconds(seconds)
        set(ctx, SNOOZE, ev.copy(at = at, loud = true), round)
        Store.prefs(ctx).edit().putString("again", at.toString()).apply()
    }

    fun cancelLater(ctx: Context) {
        cancel(ctx, SNOOZE)
        Store.prefs(ctx).edit().remove("again").apply()
    }

    /** 다시 울리기로 해 둔 시각 */
    fun laterAt(ctx: Context): LocalDateTime? =
        Store.prefs(ctx).getString("again", null)?.let { LocalDateTime.parse(it) }?.takeIf { it > LocalDateTime.now() }

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(SOFT, "일정 알림", NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(true)
        })
        // 소리와 진동은 RingService가 직접 내요
        nm.createNotificationChannel(NotificationChannel(RINGING, "기상, 출근 알람", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        nm.createNotificationChannel(NotificationChannel(PEEK, "소리 없이 뜨는 알림", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
            enableVibration(false)
        })
        nm.createNotificationChannel(NotificationChannel(QUIET, "조용한 안내", NotificationManager.IMPORTANCE_LOW))
    }

    /** 앱을 열어요. key를 주면 그 일정의 강의나 앱까지 바로 열려요 */
    fun openApp(ctx: Context, key: String = "", code: Int = if (key.isEmpty()) 2 else 3): PendingIntent = PendingIntent.getActivity(
        ctx, code,
        Intent(ctx, MainActivity::class.java).putExtra("key", key),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun soft(ctx: Context, ev: AlarmEvent) {
        Log.i(TAG, "알림: ${ev.title} ${ev.at}")
        channels(ctx)
        post(ctx, SOFT_ID, NotificationCompat.Builder(ctx, SOFT)
            .setSmallIcon(R.drawable.ic_alarm)
            .setColor(ctx.getColor(R.color.blue))
            .setContentTitle(ev.title)
            .setContentText(ev.note.ifEmpty { null })
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp(ctx, ev.key))
            .setAutoCancel(true)
            .setTimeoutAfter(60 * 60_000L)
            .build())
    }

    /** 다 꺼 둔 동안 소리 없이 떠 있어요. 언제 다시 켜지는지 잊지 않게 */
    private fun remind(ctx: Context, note: Pair<String, String>?) {
        if (note == null) return NotificationManagerCompat.from(ctx).cancel(QUIET_ID)
        post(ctx, QUIET_ID, quiet(ctx, note.first, note.second.replace("\n", ", ")).setOngoing(true).build())
    }

    /** 소리 없이 진동만 세 번. 무음이어도 와요 */
    fun buzz(ctx: Context, ev: AlarmEvent) {
        Log.i(TAG, "진동: ${ev.title} ${ev.at}")
        ctx.vibrate(longArrayOf(0, 600, 300, 600, 300, 600))
        peek(ctx, ev.title, ev.note)
    }

    /** 소리도 진동도 없이 화면 위에 잠깐 뜨는 알림 */
    fun peek(ctx: Context, title: String, text: String) {
        channels(ctx)
        post(ctx, PEEK_ID, NotificationCompat.Builder(ctx, PEEK)
            .setSmallIcon(R.drawable.ic_alarm)
            .setColor(ctx.getColor(R.color.blue))
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
            .setTimeoutAfter(15 * 60_000L)
            .build())
    }

    /** 점심 시각을 조용히 물어봐요. 앱을 안 열고, 알림을 펼치지 않고도 바로 고를 수 있어요 */
    fun ask(ctx: Context, ev: AlarmEvent) {
        if (Screen.front) return // 앱을 보고 있으면 첫 화면에서 물어봐요
        val day = ev.at.toLocalDate()
        val item = Store.load(ctx).itemsOn(day, Store.daysOff(ctx)).firstOrNull { it.undecided } ?: return
        Log.i(TAG, "물어보기: ${ev.title}")
        val view = RemoteViews(ctx.packageName, R.layout.ask)
        view.setTextViewText(R.id.question, together(ev.title))
        times(ctx, view, item, day)
        post(ctx, ASK_ID, quiet(ctx, ev.title, ev.note)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(view)
            .setAutoCancel(true)
            .setTimeoutAfter((item.lastEnd - SOON - item.askFrom) * 60_000L)
            .build())
    }

    /** 줄이 바뀌어도 "몇 시"는 붙어 있게 */
    fun together(text: String): String = text.replace("몇 시", "몇\u00A0시")

    /** 점심 시각 단추 두 개. 묻는 알림과 위젯이 같이 써요 */
    fun times(ctx: Context, view: RemoteViews, item: Item, day: LocalDate) =
        item.starts.zip(listOf(R.id.first, R.id.second)).forEachIndexed { i, (minute, id) ->
            val pick = Intent(ctx, PickReceiver::class.java).putExtra("day", day.toString()).putExtra("minute", minute)
            view.setTextViewText(id, hhmm(minute))
            view.setOnClickPendingIntent(id, PendingIntent.getBroadcast(ctx, 20 + i, pick, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }

    /** 알림이나 위젯에서 골랐을 때 잠깐 보여 주는 답 */
    fun picked(ctx: Context, d: LocalDate) {
        val item = Store.load(ctx).itemsOn(d, Store.daysOff(ctx)).firstOrNull { it.chosen } ?: return
        val left = item.buzzes(d).filter { it.at > LocalDateTime.now() }.joinToString("과 ") { hhmm(it.at) }
        val text = if (left.isEmpty()) "오늘 일정에 맞춰 뒀어요" else "${left}에 진동만 와요"
        post(ctx, ASK_ID, quiet(ctx, "오늘 ${item.name} ${hhmm(item.start)}", text).setTimeoutAfter(6000).build())
    }

    private fun quiet(ctx: Context, title: String, text: String): NotificationCompat.Builder {
        channels(ctx)
        return NotificationCompat.Builder(ctx, QUIET)
            .setSmallIcon(R.drawable.ic_alarm)
            .setColor(ctx.getColor(R.color.blue))
            .setContentTitle(title)
            .setContentText(text)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openApp(ctx))
            .setSilent(true)
            .setShowWhen(false)
    }

    /** 다른 알림을 치워요. 남아 있으면 안드로이드 16이 울리는 알림과 묶어서 끄는 버튼을 가려요 */
    fun clearOthers(ctx: Context) = NotificationManagerCompat.from(ctx).run {
        listOf(SOFT_ID, QUIET_ID, PEEK_ID, ASK_ID).forEach { cancel(it) }
    }

    /** RingService를 못 띄웠을 때: 알림 자체가 알람 소리로 계속 울려요 */
    fun backup(ctx: Context, ev: AlarmEvent) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(BACKUP, "예비 알람", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(Settings.System.DEFAULT_ALARM_ALERT_URI, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            enableVibration(true)
        })
        post(ctx, BACKUP_ID, NotificationCompat.Builder(ctx, BACKUP)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(ev.title)
            .setContentText(ev.note.ifEmpty { null })
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
            .build().apply { flags = flags or Notification.FLAG_INSISTENT })
    }

    private fun post(ctx: Context, id: Int, n: Notification) {
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (e: SecurityException) {
            Log.w(TAG, "알림 권한이 꺼져 있음")
        }
    }
}

fun Intent.putEvent(ev: AlarmEvent): Intent = putExtra("at", ev.at.toString())
    .putExtra("title", ev.title).putExtra("note", ev.note).putExtra("loud", ev.loud)
    .putExtra("button", ev.button).putExtra("key", ev.key)
    .putExtra("color", ev.color).putExtra("icon", ev.icon)
    .putExtra("buzz", ev.buzz).putExtra("ask", ev.ask)

fun Intent.event(): AlarmEvent? {
    val at = getStringExtra("at") ?: return null
    return AlarmEvent(
        LocalDateTime.parse(at), getStringExtra("title") ?: "알람", getStringExtra("note") ?: "",
        getBooleanExtra("loud", false), getStringExtra("button") ?: "끄기", getStringExtra("key") ?: "",
        getIntExtra("color", DAWN), getStringExtra("icon") ?: "",
        getBooleanExtra("buzz", false), getBooleanExtra("ask", false),
    )
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.getBooleanExtra("evening", false)) return Alarms.backOn(ctx)
        val ev = intent.event() ?: return
        val now = LocalDateTime.now()
        val planned = !intent.getBooleanExtra("again", false) // 시간표에 있는 알람인지, 다시 울리기인지
        val last = Store.lastRung(ctx, now)
        val done = planned && last != null && ev.at <= last
        // 시계가 크게 바뀌면 지난 알람의 신호가 새로 건 알람의 내용을 들고 오기도 해요. 넘기면 제시각에 다시 울려요
        val early = planned && ev.at > now.plusSeconds(2)
        when {
            early || done || ev.isLate(now) -> Log.i(TAG, "넘김: ${ev.title} ${ev.at}")
            ev.loud -> RingService.start(ctx, ev, intent.getIntExtra("round", 0))
            ev.ask -> Alarms.ask(ctx, ev)
            ev.buzz -> {
                Alarms.buzz(ctx, ev)
                val wait = goAsync() // 진동이 끝날 때까지 폰이 잠들지 않게
                Handler(Looper.getMainLooper()).postDelayed(wait::finish, 3000)
            }
            else -> Alarms.soft(ctx, ev)
        }
        if (planned && !early && !done) Store.setRung(ctx, ev.at)
        Alarms.reschedule(ctx)
    }
}

/** 점심 시각을 묻는 알림이나 위젯에서 시각을 눌렀을 때 */
class PickReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val day = LocalDate.parse(intent.getStringExtra("day") ?: return)
        Alarms.pick(ctx, day, intent.getIntExtra("minute", 0))
        Alarms.picked(ctx, day)
    }
}

/** 재부팅, 앱 업데이트, 시계 변경 뒤에 알람을 다시 걸어요 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Log.i(TAG, "다시 걸기: ${intent.action}")
        Alarms.reschedule(ctx)
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            RefreshJob.ensure(ctx)
            Update.done(ctx)
        }
    }
}
