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
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.LocalDateTime
import java.time.ZoneId

object Alarms {
    const val RINGING = "ringing"
    private const val SOFT = "soft"
    private const val BACKUP = "backup"
    const val SNOOZE_MIN = 5L

    private const val FIRST = 100 // 알람 자리 번호 100~123
    private const val COUNT = 24 // 사흘 치쯤 미리 걸어 둬요. 하나가 빠져도 다음 것이 울리게
    private const val SNOOZE = 90
    private const val SOFT_ID = 11
    private const val BACKUP_ID = 12

    fun canExact(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun reschedule(ctx: Context) {
        val now = LocalDateTime.now()
        val last = Store.lastRung(ctx, now) ?: now.also { Store.setRung(ctx, it) }
        val events = Store.load(ctx).eventsAfter(ringFrom(last, now), Store.daysOff(ctx), COUNT, Store.muted(ctx))
        for (i in 0 until COUNT) {
            val ev = events.getOrNull(i)
            if (ev != null) set(ctx, FIRST + i, ev, 0) else cancel(ctx, FIRST + i)
        }
        Log.i(TAG, "알람 ${events.size}개, 다음은 ${events.firstOrNull()}")
    }

    private fun set(ctx: Context, code: Int, ev: AlarmEvent, round: Int) {
        val fire = Intent(ctx, AlarmReceiver::class.java).putEvent(ev).putExtra("round", round).putExtra("again", code == SNOOZE)
        val pi = PendingIntent.getBroadcast(ctx, code, fire, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val at = ev.at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val am = ctx.getSystemService(AlarmManager::class.java)
        when {
            !canExact(ctx) -> am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            ev.loud -> am.setAlarmClock(AlarmManager.AlarmClockInfo(at, openApp(ctx)), pi)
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
    }

    fun openApp(ctx: Context, link: String = ""): PendingIntent = PendingIntent.getActivity(
        ctx, if (link.isEmpty()) 2 else 3,
        Intent(ctx, MainActivity::class.java).putExtra("link", link),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun soft(ctx: Context, ev: AlarmEvent) {
        Log.i(TAG, "알림: ${ev.title} ${ev.at}")
        channels(ctx)
        post(ctx, SOFT_ID, NotificationCompat.Builder(ctx, SOFT)
            .setSmallIcon(R.drawable.ic_alarm)
            .setColor(ctx.getColor(R.color.accent))
            .setContentTitle(ev.title)
            .setContentText(ev.note.ifEmpty { null })
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp(ctx, ev.link))
            .setAutoCancel(true)
            .setTimeoutAfter(60 * 60_000L)
            .build())
    }

    /** 앞선 일정 알림을 치워요. 남아 있으면 안드로이드 16이 울리는 알림과 묶어서 끄는 버튼을 가려요 */
    fun clearSoft(ctx: Context) = NotificationManagerCompat.from(ctx).cancel(SOFT_ID)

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
    .putExtra("button", ev.button).putExtra("link", ev.link).putExtra("color", ev.color)

fun Intent.event(): AlarmEvent? {
    val at = getStringExtra("at") ?: return null
    return AlarmEvent(
        LocalDateTime.parse(at), getStringExtra("title") ?: "알람", getStringExtra("note") ?: "",
        getBooleanExtra("loud", false), getStringExtra("button") ?: "끄기", getStringExtra("link") ?: "",
        getIntExtra("color", DAWN),
    )
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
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
            else -> Alarms.soft(ctx, ev)
        }
        if (planned && !early && !done) Store.setRung(ctx, ev.at)
        Alarms.reschedule(ctx)
    }
}

/** 재부팅, 앱 업데이트, 시계 변경 뒤에 알람을 다시 걸어요 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Log.i(TAG, "다시 걸기: ${intent.action}")
        Alarms.reschedule(ctx)
    }
}
