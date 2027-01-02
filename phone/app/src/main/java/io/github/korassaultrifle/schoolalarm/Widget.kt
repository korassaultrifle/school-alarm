package io.github.korassaultrifle.schoolalarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.UserManager
import android.view.View
import android.widget.RemoteViews
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** 폰 첫 화면에 놓는 위젯. 지금 할 일과 오늘 남은 일정을 보여 주고, 점심 시각은 여기서 바로 골라요 */
class Widget : AppWidgetProvider() {
    override fun onReceive(ctx: Context, intent: Intent) = if (intent.action == TICK) refresh(ctx) else super.onReceive(ctx, intent)

    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) = refresh(ctx)

    /** 위젯 크기를 바꿨을 때 */
    override fun onAppWidgetOptionsChanged(ctx: Context, manager: AppWidgetManager, id: Int, options: Bundle) = refresh(ctx)

    companion object {
        private const val TICK = "tick"

        private fun ids(ctx: Context): IntArray =
            AppWidgetManager.getInstance(ctx)?.getAppWidgetIds(ComponentName(ctx, Widget::class.java)) ?: IntArray(0)

        /** 알람을 다시 걸 때마다, 그리고 할 일이 바뀌는 때마다 다시 그려요. 그것 때문에 자는 폰을 깨우지는 않아요 */
        fun refresh(ctx: Context) {
            if (!ctx.getSystemService(UserManager::class.java).isUserUnlocked) return // 재부팅하고 잠금을 풀기 전에는 위젯도 없어요
            val placed = ids(ctx)
            val am = ctx.getSystemService(AlarmManager::class.java)
            val tick = PendingIntent.getBroadcast(
                ctx, 7, Intent(ctx, Widget::class.java).setAction(TICK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            if (placed.isEmpty()) return am.cancel(tick)
            val now = LocalDateTime.now()
            val schedule = Store.load(ctx)
            val daysOff = Store.daysOff(ctx)
            val manager = AppWidgetManager.getInstance(ctx)
            for (id in placed) {
                val height = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) // 세로로 들었을 때의 높이(dp)
                manager.updateAppWidget(id, draw(ctx, schedule, daysOff, now, if (height == 0) 160 else height))
            }
            val at = schedule.nextChange(now, daysOff).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            if (Alarms.canExact(ctx)) am.setExact(AlarmManager.RTC, at, tick) else am.set(AlarmManager.RTC, at, tick)
        }

        private fun draw(ctx: Context, schedule: Schedule, daysOff: Set<LocalDate>, now: LocalDateTime, height: Int): RemoteViews {
            val view = RemoteViews(ctx.packageName, R.layout.widget)
            val asking = schedule.toPick(now, daysOff)
            val live = if (asking == null) schedule.live(now, daysOff) else null
            val target = Open.now(ctx, live) // 지금 할 일을 바로 시작하는 단추
            val (title, next) = schedule.nowAndNext(now, daysOff)
            val top = if (asking != null) 74 else if (target != null) 64 else 52
            val room = if (height < 110) 0 else (height - top) / 39 // 남은 일정이 몇 줄 들어가는지
            val rows = schedule.later(now, daysOff).filter { it.key != asking?.key }.take(room.coerceIn(0, 6))
            view.setTextViewText(R.id.now, asking?.let { Alarms.together(it.askText) } ?: title)
            view.setTextViewText(R.id.next, next)
            view.setViewVisibility(R.id.next, if (asking == null && rows.isEmpty()) View.VISIBLE else View.GONE)
            view.setViewVisibility(R.id.first, if (asking == null && target == null) View.GONE else View.VISIBLE)
            view.setViewVisibility(R.id.second, if (asking == null) View.GONE else View.VISIBLE)
            if (asking != null) Alarms.times(ctx, view, asking, now.toLocalDate())
            else if (live != null && target != null) {
                view.setTextViewText(R.id.first, if (target.link == WEIGHT) "넣기" else "열기")
                view.setOnClickPendingIntent(R.id.first, Alarms.openApp(ctx, live.key, 5))
            }
            view.removeAllViews(R.id.rows)
            for (one in rows) view.addView(R.id.rows, row(ctx, one))
            view.setOnClickPendingIntent(android.R.id.background, Alarms.openApp(ctx))
            return view
        }

        private fun row(ctx: Context, one: Item) = RemoteViews(ctx.packageName, R.layout.widget_row).apply {
            setInt(R.id.tile, "setColorFilter", one.color)
            setImageViewResource(R.id.icon, Icons.of(one.icon))
            setInt(R.id.icon, "setColorFilter", inkOn(one.color))
            setTextViewText(R.id.name, one.name)
            setTextViewText(R.id.time, if (one.undecided) one.startsText else hhmm(one.start))
        }

        /** 폰이 첫 화면에 놓을지 물어봐요 */
        fun place(app: MainActivity) {
            Store.prefs(app).edit().putBoolean("widgetOffered", true).apply()
            app.redraw()
            val manager = AppWidgetManager.getInstance(app)
            val asked = manager?.isRequestPinAppWidgetSupported == true && manager.requestPinAppWidget(ComponentName(app, Widget::class.java), null, null)
            if (!asked) app.say("폰 첫 화면을 길게 눌러 위젯에서 놓아 주세요")
        }

        /** 「오늘」 맨 위에서 한 번만 권해요. 그 뒤로는 「전체」에 있어요 */
        fun card(app: MainActivity): View? =
            if (Store.prefs(app).getBoolean("widgetOffered", false) || ids(app).isNotEmpty()) null
            else app.card().apply { addView(line(app, app.getColor(R.color.blueSoft), app.getColor(R.color.blue), strong = true)) }

        fun line(app: MainActivity, back: Int, ink: Int, strong: Boolean): View =
            app.row(app.tile(R.drawable.ic_widget, back, ink), app.name("첫 화면 위젯"), app.memo("앱을 안 열어도 일정이 보여요"), app.chip("놓기", strong))
                .apply { pressRow { place(app) } }
    }
}
