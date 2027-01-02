package io.github.korassaultrifle.schoolalarm

import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle

/** 「오늘」 탭: 지금 할 일과 바로 시작하는 단추, 언제든 여는 단추들, 다음 알람, 고른 날의 일정 */
class Today(app: MainActivity) : Page(app) {
    private var day: LocalDate = LocalDate.now() // 고른 날
    private var showPast = false // 지난 일정을 펼쳤는지

    private val now = app.heading().apply { textSize = 26f; setPadding(dp(12), dp(24), dp(12), 0) }
    private val next = app.label("", 16f, app.getColor(R.color.muted))
    private val ask = app.column()
    private val start = app.column()
    private val setup = app.column()

    private val quick = LinearLayout(app).apply { setPadding(dp(14), dp(16), dp(14), dp(14)) }
    private val quickCard = app.card().apply {
        setPadding(0, 0, 0, 0)
        clipToOutline = true // 옆으로 넘길 때 둥근 모서리 밖으로 안 나가게
        addView(HorizontalScrollView(app).apply {
            isHorizontalScrollBarEnabled = false
            addView(quick)
        }, app.wide())
    }

    private val alarm = app.card()
    private val bell = app.tile(R.drawable.ic_bell, app.getColor(R.color.blueSoft), app.getColor(R.color.blue))
    private val power = Power(app, bell)
    private val again = app.column()

    private val plan = app.card(top = 18)
    private val week = LinearLayout(app)
    private val list = app.column()

    private val restName = app.name("")
    private val restMemo = app.memo("")
    private val restToggle = Toggle(app)
    private val rest = app.card()

    init {
        body.addView(now, app.wide())
        body.addView(next, app.wide(top = 6, side = 12).apply { bottomMargin = dp(20) })
        body.addView(ask, app.wide())
        body.addView(start, app.wide())
        body.addView(setup, app.wide())
        body.addView(quickCard, app.wide().apply { bottomMargin = dp(10) })

        alarm.addView(power.view, app.wide())
        alarm.addView(again, app.wide())
        body.addView(alarm, app.wide())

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
        val time = LocalDateTime.now()
        val today = time.toLocalDate()
        if (day < today) day = today
        val daysOff = Store.daysOff(app)
        val switches = Store.switches(app)

        app.schedule.nowAndNext(time, daysOff).let { (title, text) -> now.text = title; next.text = text }
        val asking = app.schedule.toPick(time, daysOff)
        drawAsk(asking, today, switches)
        drawStart(if (asking == null) Open.now(app, app.schedule.live(time, daysOff)) else null)
        setup.removeAllViews()
        val todo = listOfNotNull(app.setup.card(), Update.card(app)).ifEmpty { listOfNotNull(Widget.card(app)) }
        for (card in todo) setup.addView(card, app.wide().apply { bottomMargin = dp(10) })
        drawQuick()
        drawAlarm(time, daysOff, switches)
        drawWeek(today, daysOff)
        drawList(time, daysOff, switches)

        rest.visibility = if (app.schedule.worksOn(day)) View.VISIBLE else View.GONE
        restName.text = if (day == today) "오늘은 알바 쉬기" else "${day.dayOfMonth}일은 알바 쉬기"
        restMemo.text = if (day in daysOff) "기상, 출근 알람도 쉬어요" else "켜면 기상, 출근 알람도 쉬어요"
        restToggle.show(day in daysOff)
    }

    /** 11시부터 점심 시각을 고를 때까지는 맨 위에서 그것만 물어봐요 */
    private fun drawAsk(item: Item?, today: LocalDate, switches: Switches) {
        ask.removeAllViews()
        if (item == null) return
        now.text = item.askText
        next.text = if (item.key in switches.muted) "고르면 오늘 일정에 맞춰 둘게요" else "시작할 때와 끝나기 ${SOON}분 전에 진동만 와요"
        ask.addView(app.choice(item, app.getColor(R.color.card)) { minute ->
            Alarms.pick(app, today, minute)
            app.redraw()
        }, app.wide().apply { bottomMargin = dp(18) })
    }

    /** 지금 할 일을 바로 시작하는 단추. "NHK 일본어 강의 열기" */
    private fun drawStart(target: Open.Target?) {
        start.removeAllViews()
        if (target != null) start.addView(app.cta(target.button) { app.openLink(target.link) }, app.wide().apply { bottomMargin = dp(18) })
    }

    /** 운동앱이나 강의를 언제든 여는 단추들. 위의 큰 단추는 그 시간에만 나와서, 쉬는 날에는 열 데가 없었어요 */
    private fun drawQuick() {
        quick.removeAllViews()
        for ((name, item) in app.schedule.quick) quick.addView(app.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            contentDescription = "$name 바로 열기"
            addView(app.tile(Icons.of(item.icon), item.color, size = 46))
            addView(app.fixed(name, 13f, app.getColor(R.color.text), 600), app.params(top = 7))
            press(0.92f) { app.openNow(item) }
        }, LinearLayout.LayoutParams(dp(58), WRAP_CONTENT))
        quickCard.visibility = if (quick.childCount == 0) View.GONE else View.VISIBLE
    }

    /** 다음 알람과 모든 알람 스위치. 모두 꺼 두면 카드가 검게 바뀌어서 잊지 않게 해요 */
    private fun drawAlarm(time: LocalDateTime, daysOff: Set<LocalDate>, switches: Switches) {
        val off = switches.isOff(app.keys(), time)
        val (offName, offMemo) = app.schedule.offNote(time, daysOff, switches)
        val event = app.schedule.nextRing(time, daysOff, switches)
        alarm.visibility = if (app.keys().isEmpty()) View.GONE else View.VISIBLE
        fade(alarm.background as GradientDrawable, app.getColor(if (off) R.color.ink else R.color.card))
        bell.paint(app.getColor(if (off) R.color.text else R.color.blueSoft), app.getColor(if (off) R.color.off else R.color.blue))
        power.name.setTextColor(if (off) WHITE else app.getColor(R.color.text))
        power.memo.setTextColor(app.getColor(if (off) R.color.off else R.color.muted))
        power.name.text = if (off) offName else "다음 알람"
        power.memo.text = when {
            off -> offMemo
            event == null -> "남은 알람이 없어요"
            else -> "${nearDay(event.at.toLocalDate(), time.toLocalDate())}${hhmm(event.at)} ${event.title}"
        }
        power.show(off)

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
        if (!alarm.isShown) return box.setColor(to)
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
            cell.addView(app.fixed(weekday(d, TextStyle.SHORT), 13f, app.getColor(if (on) R.color.ink else R.color.muted), if (on) 600 else 500), app.params())
            val number = app.fixed("${d.dayOfMonth}", 16f, if (on) WHITE else app.getColor(if (free) R.color.red else R.color.text), 600)
            number.gravity = Gravity.CENTER
            if (on) number.background = app.rounded(INK, 18)
            cell.addView(number, LinearLayout.LayoutParams(dp(36), dp(36)).apply { topMargin = dp(5) })
            week.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
    }

    private fun drawList(time: LocalDateTime, daysOff: Set<LocalDate>, switches: Switches) {
        val minute = if (day == time.toLocalDate()) time.hour * 60 + time.minute else -1 // 지금 시각(분). 오늘이 아니면 -1
        val items = app.schedule.itemsOn(day, daysOff)
        val past = items.filter { minute >= it.lastEnd }
        val live = items.lastOrNull { minute >= it.start && minute < it.end && !it.undecided } // 겹치면 나중에 시작한 것
        val soon = if (minute < 0) null else items.firstOrNull { it.start > minute }

        list.removeAllViews()
        val holiday = app.schedule.holiday(day)
        when {
            holiday != null && minute < 0 -> note(isA(holiday), "알바 쉬는 날이에요")
            holiday != null -> note("알바 쉬는 날이에요", "푹 쉬어요") // 오늘이면 맨 위에 무슨 날인지 적혀 있어요
            items.isEmpty() -> note("일정이 없는 날이에요", if (day in daysOff) "알바를 쉬기로 했어요" else "푹 쉬어요")
            items.size == past.size && !showPast -> note("푹 쉬어요", "내일 일정은 ${day.plusDays(1).dayOfMonth}일을 누르면 보여요")
        }
        if (past.isNotEmpty()) list.addView(app.label(if (showPast) "지난 일정 접기" else "지난 일정 ${past.size}개 보기", 14f, app.getColor(R.color.soft), 600).apply {
            gravity = Gravity.CENTER
            minHeight = dp(44)
            background = app.rounded(app.getColor(R.color.back), 14)
            press(0.98f) { showPast = !showPast; draw() }
        }, app.wide(side = 12).apply { bottomMargin = dp(8) })

        for (one in if (showPast) items else items - past.toSet()) {
            val old = one in past // 지난 일정은 회색으로
            val ink = app.getColor(if (old) R.color.muted else R.color.text)
            val icon = Icons.of(one.icon)
            val tile = if (old) app.tile(icon, app.getColor(R.color.back), app.getColor(R.color.faint)) else app.tile(icon, one.color)
            val start = clock(one, ink, rings = switches.on(one, maxOf(time, one.startsAt(day))) && !one.undecided)
            val state = when (one) {
                live -> "지금"
                soon -> remaining((one.start - minute).toLong())
                else -> ""
            }
            val end = if (state.isEmpty()) start else app.stack(Gravity.END, start, app.label(state, 13f, app.getColor(R.color.blueText), 600))
            val row = app.row(tile, app.name(one.name).apply { setTextColor(ink) }, one.memo.ifEmpty { null }?.let(app::memo), end)
            row.pressRow { app.openItem(one, day) }
            list.addView(row, app.wide())
        }
    }

    /** 시각. 알람이 울리는 일정이면 앞에 작은 종, 진동만 오면 떨리는 폰 */
    private fun clock(one: Item, ink: Int, rings: Boolean): View {
        val time = app.name(hhmm(one.start)).apply { setTextColor(ink) }
        if (!rings) return time
        return LinearLayout(app).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(app).apply {
                setImageResource(if (one.ring == Ring.BUZZ) R.drawable.ic_buzz else R.drawable.ic_bell)
                imageTintList = ColorStateList.valueOf(ink)
                contentDescription = "${hhmm(one.start)}에 ${if (one.ring == Ring.BUZZ) "진동이 와요" else "울려요"}"
            }, LinearLayout.LayoutParams(dp(17), dp(17)).apply { marginEnd = dp(5) })
            addView(time)
        }
    }

    private fun note(title: String, text: String) = list.addView(app.stack(Gravity.CENTER_HORIZONTAL, app.name(title), app.memo(text), gap = 5).apply {
        setPadding(dp(12), dp(24), dp(12), dp(28))
    }, app.wide())
}
