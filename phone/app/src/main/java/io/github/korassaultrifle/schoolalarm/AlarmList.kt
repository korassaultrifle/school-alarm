package io.github.korassaultrifle.schoolalarm

import android.view.View
import android.widget.ImageView
import android.widget.TextView
import java.time.LocalDate

/** 「알람」 탭: 알람마다 켜고 끄기. 누르는 즉시 저장되고 알람도 다시 걸려요 */
class AlarmList(app: MainActivity) : Page(app) {
    private class Line(val item: Item, val row: View, val tile: ImageView, val name: TextView, val toggle: Toggle)

    private val lead = app.memo("")
    private val power = Power(app, lead)
    private val groups = app.column()
    private var built = emptyList<Item>()
    private var lines = emptyList<Line>()

    init {
        body.addView(app.heading("알람"))
        body.addView(app.card().apply { addView(power.view) }, app.wide())
        body.addView(groups, app.wide())
    }

    override fun draw() {
        val alarms = app.schedule.alarms(LocalDate.now())
        if (alarms != built) build(alarms)
        val switches = Store.switches(app)
        val off = switches.isOff(app.keys())
        val quiet = switches.silent(app.keys())
        lead.text = if (off) "다 꺼져 있어요. 아래에서 켜면 그 알람만 켜져요" else "끈 알람은 다시 켤 때까지 안 울려요"
        power.show(off, app.getColor(R.color.text))
        for (line in lines) line.run {
            val on = item.key !in quiet
            toggle.show(on)
            if (on) tile.paint(item.color) else tile.paint(app.getColor(R.color.back), app.getColor(R.color.faint))
            name.setTextColor(app.getColor(if (on) R.color.text else R.color.muted))
            row.contentDescription = "${item.group} ${hhmm(item.start)} ${item.name} ${if (on) "켜짐" else "꺼짐"}"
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
                val memo = listOf(hhmm(one.start), one.dayText, if (one.ring == Ring.LOUD) "끌 때까지 울려요" else "").filter { it.isNotEmpty() }.joinToString(", ")
                val row = app.row(tile, name, app.memo(memo), toggle)
                row.pressSwitch {
                    Alarms.switch(app, Store.switches(app).flip(one.key, app.keys()))
                    app.redraw()
                }
                card.addView(row, app.wide())
                Line(one, row, tile, name, toggle)
            }
        }
    }

    private companion object {
        val GROUPS = listOf("평일", "토요일", "일요일", "주말", "하루만")
    }
}
