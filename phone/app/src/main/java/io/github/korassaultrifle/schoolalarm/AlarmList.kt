package io.github.korassaultrifle.schoolalarm

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import java.time.LocalDateTime

/** 「알람」 탭: 스위치로 켜고 끄고, 이름을 누르면 시각을 바꿀 수 있어요. 누르는 즉시 저장되고 알람도 다시 걸려요 */
class AlarmList(app: MainActivity) : Page(app) {
    private class Line(val item: Item, val box: View, val tile: ImageView, val name: TextView, val toggle: Toggle)

    private val power = Power(app)
    private val groups = app.column()
    private var built = emptyList<Item>()
    private var lines = emptyList<Line>()

    init {
        body.addView(app.heading("알람"))
        body.addView(app.card().apply { addView(power.view) }, app.wide())
        body.addView(groups, app.wide())
        body.addView(app.memo("다른 일정은 「오늘」에서 누르면 알람을 켤 수 있어요").apply { gravity = Gravity.CENTER }, app.wide(top = 24, side = 24))
    }

    override fun draw() {
        val now = LocalDateTime.now()
        val switches = Store.switches(app)
        val alarms = app.schedule.alarms(now.toLocalDate(), switches.extra)
        if (alarms != built) build(alarms)
        val off = switches.isOff(app.keys(), now)
        power.memo.text = if (off) app.schedule.offNote(now, Store.daysOff(app), switches).second
        else evening(now).let { "끄면 ${nearDay(it.toLocalDate(), now.toLocalDate())}${hhmm(it)}에 저절로 켜져요" }
        power.show(off)
        for (line in lines) line.run {
            val on = switches.on(item, now)
            toggle.show(on)
            if (on) tile.paint(item.color) else tile.paint(app.getColor(R.color.back), app.getColor(R.color.faint))
            name.setTextColor(app.getColor(if (on) R.color.text else R.color.muted))
            box.contentDescription = "${item.group} ${hhmm(item.start)} ${item.name} ${if (on) "켜짐" else "꺼짐"}"
        }
    }

    private fun build(alarms: List<Item>) {
        built = alarms
        groups.removeAllViews()
        lines = GROUPS.flatMap { group ->
            val some = alarms.filter { it.group == group }
            if (some.isEmpty()) return@flatMap emptyList<Line>()
            val card = app.card(top = 20)
            card.addView(app.label(group, 18f, weight = 700), app.wide(side = 12).apply { bottomMargin = dp(6) })
            groups.addView(card, app.wide(top = 10))
            some.map { one ->
                val tile = app.tile(Icons.of(one.icon), one.color)
                val name = app.name(one.name)
                val toggle = Toggle(app)
                val how = when (one.ring) {
                    Ring.LOUD -> "끌 때까지 울려요"
                    Ring.BUZZ -> "진동만"
                    else -> ""
                }
                val memo = listOf(one.startsText.ifEmpty { hhmm(one.start) }, one.dayText, how).filter { it.isNotEmpty() }.joinToString(", ")
                val box = FrameLayout(app).apply {
                    setPadding(0, dp(9), 0, dp(9))
                    addView(toggle)
                    pressSwitch {
                        Alarms.switch(app, Store.switches(app).flip(one, LocalDateTime.now()))
                        app.redraw()
                    }
                }
                card.addView(app.row(tile, name, app.memo(memo), box).apply { pressRow { open(one) } }, app.wide())
                Line(one, box, tile, name, toggle)
            }
        }
    }

    private fun open(one: Item) {
        val daysOff = Store.daysOff(app)
        val day = app.schedule.nextDay(one, LocalDateTime.now(), daysOff)
        app.openItem(app.schedule.itemsOn(day, daysOff).firstOrNull { it.key == one.key } ?: one, day)
    }

    private companion object {
        val GROUPS = listOf("평일", "토요일", "일요일", "주말", "하루만")
    }
}
