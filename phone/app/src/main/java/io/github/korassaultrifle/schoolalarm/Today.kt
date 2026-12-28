package io.github.korassaultrifle.schoolalarm

import android.animation.ValueAnimator
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle

/** 「오늘」 탭: 다음 알람, 모든 알람 스위치, 고른 날의 일정 */
class Today(app: MainActivity) : Page(app) {
    private var day: LocalDate = LocalDate.now() // 고른 날
    private var showPast = false // 지난 일정을 펼쳤는지

    private val date = app.heading()
    private val setup = app.column()

    private val next = app.card(top = 24)
    private val count = app.label("", 25f, weight = 700).apply { letterSpacing = -0.03f }
    private val until = app.label("", 16f)
    private val again = app.column()
    private val line = View(app)
    private val power = Power(app)

    private val plan = app.card(top = 18)
    private val week = LinearLayout(app)
    private val list = app.column()

    private val restName = app.name("")
    private val restMemo = app.memo("")
    private val restToggle = Toggle(app)
    private val rest = app.card()

    init {
        body.addView(date)
        body.addView(setup, app.wide())

        next.addView(count, app.wide(side = 12))
        next.addView(until, app.wide(top = 6, side = 12))
        next.addView(again, app.wide(top = 10))
        next.addView(line, LinearLayout.LayoutParams(MATCH_PARENT, dp(1)).apply { setMargins(dp(12), dp(12), dp(12), dp(4)) })
        next.addView(power.view, app.wide())
        body.addView(next, app.wide())

        plan.addView(week, app.wide(side = 4))
        plan.addView(list, app.wide(top = 12))
        body.addView(plan, app.wide(top = 10))

        rest.addView(app.row(null, restName, restMemo, restToggle).apply {
            pressSwitch {
                Store.setDayOff(app, day, day !in Store.daysOff(app))
                Alarms.reschedule(app)
                app.redraw()
            }
        })
        body.addView(rest, app.wide(top = 10))
    }

    /** 다시 열면 맨 위에서 오늘부터 보여요 */
    fun reset() {
        day = LocalDate.now()
        showPast = false
        view.scrollTo(0, 0)
    }

    override fun draw() {
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        if (day < today) day = today
        val daysOff = Store.daysOff(app)
        val switches = Store.switches(app)
        val off = switches.isOff(app.keys())
        val event = if (off) null else app.schedule.eventsAfter(now, daysOff, muted = switches.muted).firstOrNull()
        val left = event?.let { remaining((Duration.between(now, it.at).seconds + 59) / 60) }.orEmpty()

        date.text = longDate(today)
        setup.removeAllViews()
        app.setup.card()?.let { setup.addView(it, app.wide().apply { bottomMargin = dp(10) }) }
        drawNext(today, event, left, off)
        drawWeek(today, daysOff)
        drawList(now, event, left, daysOff, if (off) emptySet() else switches.muted)

        rest.visibility = if (app.schedule.worksOn(day)) View.VISIBLE else View.GONE
        restName.text = if (day == today) "오늘은 알바 쉬기" else "${day.dayOfMonth}일은 알바 쉬기"
        restMemo.text = if (day in daysOff) "알바하는 날 알람이 안 울려요" else "켜면 알바하는 날 알람이 안 울려요"
        restToggle.show(day in daysOff)
    }

    /** 모두 꺼 두면 카드가 검게 바뀌어서 잊지 않게 해요 */
    private fun drawNext(today: LocalDate, event: AlarmEvent?, left: String, off: Boolean) {
        fade(next.background as GradientDrawable, app.getColor(if (off) R.color.ink else R.color.card))
        val soft = app.getColor(if (off) R.color.off else R.color.muted)
        count.setTextColor(if (off) WHITE else INK)
        until.setTextColor(soft)
        line.setBackgroundColor(app.getColor(if (off) R.color.text else R.color.back))
        val on = when (val d = event?.at?.toLocalDate()) {
            null, today -> ""
            today.plusDays(1) -> "내일 "
            else -> weekday(d) + " "
        }
        count.text = when {
            off -> "알람을 모두 꺼 뒀어요"
            event == null -> "남은 알람이 없어요"
            else -> "${left}에 울려요"
        }
        until.text = when {
            off -> "켤 때까지 아무것도 안 울려요"
            event == null -> "새 시간표가 필요해요"
            else -> "$on${hhmm(event.at)} ${event.title}"
        }
        power.show(off, if (off) WHITE else app.getColor(R.color.text))
        line.visibility = power.view.visibility

        val later = Alarms.laterAt(app)
        again.removeAllViews()
        if (later != null) again.addView(app.row(null, app.name("${hhmm(later)}에 다시 울려요"), null, app.chip("안 울리기")).apply {
            contentDescription = "${hhmm(later)}에 다시 울리는 알람 끄기"
            pressRow { Alarms.cancelLater(app); app.redraw() }
        })
    }

    private fun fade(box: GradientDrawable, to: Int) {
        val from = box.color?.defaultColor ?: to
        if (from == to) return
        if (!next.isShown) return box.setColor(to)
        ValueAnimator.ofArgb(from, to).apply {
            duration = 180
            addUpdateListener { box.setColor(it.animatedValue as Int) }
        }.start()
    }

    private fun drawWeek(today: LocalDate, daysOff: Set<LocalDate>) {
        week.removeAllViews()
        for (i in 0L..6L) {
            val d = today.plusDays(i)
            val on = d == day
            val free = d in daysOff || app.schedule.holiday(d) != null // 달력처럼 빨간 날
            val cell = app.column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                isSelected = on
                contentDescription = longDate(d)
                press(0.92f) { day = d; showPast = false; draw() }
            }
            cell.addView(app.fixed(weekday(d, TextStyle.SHORT), 13f, app.getColor(if (on) R.color.ink else R.color.muted), if (on) 600 else 500))
            val number = app.fixed("${d.dayOfMonth}", 16f, if (on) WHITE else app.getColor(if (free) R.color.red else R.color.text), 600)
            number.gravity = Gravity.CENTER
            if (on) number.background = app.rounded(INK, 18)
            cell.addView(number, LinearLayout.LayoutParams(dp(36), dp(36)).apply { topMargin = dp(5) })
            week.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
    }

    private fun drawList(now: LocalDateTime, event: AlarmEvent?, left: String, daysOff: Set<LocalDate>, muted: Set<String>) {
        val minute = if (day == now.toLocalDate()) now.hour * 60 + now.minute else -1
        val items = app.schedule.itemsOn(day, daysOff)
        val past = items.filter { minute >= it.end }
        val live = items.lastOrNull { minute >= it.start && minute < it.end } // 겹치면 나중에 시작한 것

        list.removeAllViews()
        val holiday = app.schedule.holiday(day)
        when {
            holiday != null -> note(isA(holiday), "알바 쉬는 날이에요")
            items.isEmpty() -> note("알람이 없는 날이에요", if (day in daysOff) "알바를 쉬기로 했어요" else "푹 쉬어요")
        }
        if (past.isNotEmpty()) list.addView(app.label(if (showPast) "지난 일정 접기" else "지난 일정 ${past.size}개 보기", 14f, app.getColor(R.color.soft), 600).apply {
            gravity = Gravity.CENTER
            minHeight = dp(44)
            background = app.rounded(app.getColor(R.color.back), 14)
            press(0.98f) { showPast = !showPast; draw() }
        }, app.wide(side = 12).apply { bottomMargin = dp(8) })

        for (one in if (showPast) items else items - past.toSet()) {
            val silent = one.ring != Ring.NONE && one.key in muted
            val rings = event != null && one.ring != Ring.NONE && event.at == day.atStartOfDay().plusMinutes(one.start.toLong())
            val state = when {
                silent -> "꺼짐"
                one === live -> "지금"
                rings -> left
                else -> ""
            }
            // 지난 일정과 꺼 둔 알람은 회색으로
            val dim = one in past || silent
            val ink = app.getColor(if (dim) R.color.muted else R.color.text)
            val icon = Icons.of(one.icon)
            val tile = if (dim) app.tile(icon, app.getColor(R.color.back), app.getColor(R.color.faint)) else app.tile(icon, one.color)
            val time = app.column().apply {
                gravity = Gravity.END
                addView(app.name(hhmm(one.start)).apply { setTextColor(ink) })
                if (state.isNotEmpty()) addView(app.label(state, 13f, app.getColor(if (silent) R.color.muted else R.color.blueText), 600), app.params(top = 3))
            }
            val row = app.row(tile, app.name(one.name).apply { setTextColor(ink) }, one.memo.ifEmpty { null }?.let(app::memo), time)
            row.pressRow { app.openItem(one) }
            list.addView(row, app.wide())
        }
    }

    private fun note(title: String, text: String) = list.addView(app.column().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(12), dp(24), dp(12), dp(28))
        addView(app.name(title))
        addView(app.memo(text), app.params(top = 5))
    }, app.wide())
}
