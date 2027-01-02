package io.github.korassaultrifle.schoolalarm

import android.annotation.SuppressLint
import android.app.Dialog
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.NumberPicker
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.max

/** 아래에서 올라오는 창. 아래로 쓸어내리거나 바깥을 누르면 닫혀요 */
open class Sheet(protected val app: MainActivity) : Dialog(app, R.style.Sheet) {
    protected val body = app.column().apply { setPadding(0, app.dp(14), 0, 0) }

    init {
        val card = app.column().apply {
            background = app.rounded(WHITE, 28)
            setPadding(app.dp(12), app.dp(10), app.dp(12), app.dp(16))
            addView(View(app).apply { background = app.rounded(app.getColor(R.color.off), 2) },
                LinearLayout.LayoutParams(app.dp(40), app.dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            addView(body, app.wide())
        }
        slide(card)
        setContentView(FrameLayout(app).apply {
            setPadding(app.dp(10), 0, app.dp(10), app.dp(10))
            addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        })
        window?.run {
            setGravity(Gravity.BOTTOM)
            setLayout(MATCH_PARENT, WRAP_CONTENT)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun slide(card: View) {
        var from = 0f
        card.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> from = e.rawY
                MotionEvent.ACTION_MOVE -> v.translationY = max(0f, e.rawY - from)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (v.translationY > v.height / 4f) dismiss() else v.animate().translationY(0f).setDuration(160).start()
                }
            }
            true
        }
    }

    /** 돌려서 고르는 숫자 하나 */
    protected fun wheel(names: List<String>, at: Int, wrap: Boolean = true) = NumberPicker(app).apply {
        minValue = 0
        maxValue = names.size - 1
        displayedValues = names.toTypedArray()
        value = at
        wrapSelectorWheel = wrap
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS // 글자판이 올라오지 않게
        textSize = app.dp(24).toFloat()
        textColor = INK
        selectionDividerHeight = 0
    }

    /** 나란히 놓고 돌리는 숫자 둘. 가운데 회색 띠에 있는 게 고른 것이에요 */
    protected fun wheels(left: NumberPicker, mark: String, right: NumberPicker, unit: String = "") = FrameLayout(app).apply {
        addView(View(app).apply { background = app.rounded(app.getColor(R.color.back), 14) },
            FrameLayout.LayoutParams(MATCH_PARENT, app.dp(50), Gravity.CENTER).apply { setMargins(app.dp(8), 0, app.dp(8), 0) })
        addView(LinearLayout(app).apply {
            gravity = Gravity.CENTER
            addView(left, LinearLayout.LayoutParams(app.dp(92), app.dp(184)))
            addView(app.label(mark, 24f, weight = 600))
            addView(right, LinearLayout.LayoutParams(app.dp(92), app.dp(184)))
        }, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        if (unit.isNotEmpty()) addView(app.label(unit, 17f, app.getColor(R.color.soft), 600), FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.END).apply { marginEnd = app.dp(32) })
    }
}

/** 일정 하나를 누르면 나오는 창: 바로 시작하기, 언제 어떻게 울리는지, 켜고 끄기, 시각 바꾸기 */
class ItemSheet(app: MainActivity, private val item: Item, private val day: LocalDate) : Sheet(app) {
    private val how = app.memo("")
    private val toggle = Toggle(app)
    private val pick = app.column()

    /** 이 일정이 시작할 때의 상태를 보여 줘요. 다 꺼 뒀어도 내일 것은 켜져 있을 수 있어요 */
    private val at get() = maxOf(LocalDateTime.now(), item.startsAt(day))

    init {
        val head = LinearLayout(app).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(app.dp(12), app.dp(4), app.dp(12), app.dp(10))
            addView(app.tile(Icons.of(item.icon), item.color, size = 52))
            addView(app.column().apply {
                addView(app.label(item.name, 22f, weight = 700).apply { letterSpacing = -0.02f })
                addView(app.label(whenText(), 15f, app.getColor(R.color.muted)), app.params(top = 4))
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { leftMargin = app.dp(14) })
        }
        body.addView(head, app.wide())
        body.addView(pick, app.wide(side = 8))
        when {
            item.starts.isEmpty() -> {
                val memo = hhmm(item.start) + if (item.start == item.base) "" else ", 원래는 ${hhmm(item.base)}"
                body.addView(app.row(null, app.name("시작 시각"), app.memo(memo), app.chip("바꾸기")).apply { pressRow { app.open(TimeSheet(app, item, day)) } }, app.wide())
            }
            day == LocalDate.now() -> body.addView(app.row(null, app.name("다른 시각"), app.memo("둘 다 아닐 때 골라요"), app.chip("고르기")).apply { pressRow { app.open(TimeSheet(app, item, day)) } }, app.wide())
        }
        body.addView(app.row(null, app.name(if (item.ring == Ring.BUZZ) "진동" else "알람"), how, toggle).apply {
            pressSwitch {
                Alarms.switch(app, Store.switches(app).flip(item, at))
                app.redraw()
                draw()
            }
        }, app.wide())
        val target = Open.of(app, item)
        if (item.opens.isNotEmpty()) body.addView(app.row(null, app.name("바로 열기"), app.memo(target?.name ?: "앱을 골라 두면 여기서 열려요"), app.chip(if (target == null) "고르기" else "바꾸기")).apply {
            pressRow { app.open(AppSheet(app, item, day)) }
        }, app.wide())
        draw()
        if (target == null) body.addView(app.cta("확인") { dismiss() }, app.wide(top = 14, side = 8))
        else {
            body.addView(app.cta(target.button) { dismiss(); app.openLink(target.link) }, app.wide(top = 12, side = 8))
            body.addView(app.cta("확인", app.getColor(R.color.back), app.getColor(R.color.soft)) { dismiss() }, app.wide(top = 8, side = 8))
        }
    }

    private fun whenText(): String {
        val days = item.dayText.ifEmpty { item.group }
        if (item.starts.isNotEmpty()) return "$days ${item.startsText}"
        return listOf(days, item.note).filter { it.isNotEmpty() }.joinToString(", ")
    }

    private fun draw() {
        val on = Store.switches(app).on(item, at)
        val now = app.schedule.itemsOn(day).firstOrNull { it.key == item.key } ?: item // 시각을 막 골랐을 수 있어요
        toggle.show(on)
        how.text = when {
            item.ring == Ring.BUZZ && !on -> "진동이 안 와요"
            !on -> "안 울려요"
            now.undecided -> "그날 시각을 고르면 진동만 와요"
            now.ring == Ring.BUZZ -> "${hhmm(now.start)}과 ${hhmm(now.end - SOON)}에 진동만 와요"
            now.ring == Ring.LOUD -> "끌 때까지 울려요"
            else -> "${hhmm(now.start)}에 한 번 알려 줘요"
        }
        pick.removeAllViews()
        if (item.starts.isNotEmpty() && day == LocalDate.now()) pick.addView(app.choice(now, app.getColor(R.color.back)) { minute ->
            Alarms.pick(app, day, minute)
            app.redraw()
            draw()
        }, app.wide(top = 4).apply { bottomMargin = app.dp(6) })
    }
}

/** 시작 시각을 돌려서 고르는 창. 그날만 바꾸거나 앞으로 계속 바꿔요 */
class TimeSheet(app: MainActivity, private val item: Item, private val day: LocalDate) : Sheet(app) {
    private val hour = wheel(List(24) { "%02d".format(it) }, item.start / 60)
    private val minute = wheel(List(12) { "%02d".format(it * 5) }, item.start % 60 / 5)
    private val picked get() = hour.value * 60 + minute.value * 5

    init {
        val lunch = item.starts.isNotEmpty()
        body.addView(app.label(if (lunch) item.askText else "몇 시에 시작할까요?", 22f, weight = 700).apply { letterSpacing = -0.02f }, app.wide(top = 4, side = 12))
        val memo = if (lunch) "시작할 때와 끝나기 ${SOON}분 전에 진동만 와요" else "${item.name}, 원래는 ${hhmm(item.base)}"
        body.addView(app.label(memo, 15f, app.getColor(R.color.muted)), app.wide(top = 5, side = 12))
        body.addView(wheels(hour, ":", minute), app.wide(top = 8))
        when {
            lunch -> body.addView(app.cta("고르기") { save("골랐어요") { Alarms.pick(app, day, picked) } }, app.wide(top = 8, side = 8))
            item.on != null -> body.addView(app.cta("바꾸기") { save("바꿨어요") { Alarms.move(app, item, null, picked) } }, app.wide(top = 8, side = 8))
            else -> body.addView(LinearLayout(app).apply {
                val only = when (day) {
                    LocalDate.now() -> "오늘만"
                    LocalDate.now().plusDays(1) -> "내일만"
                    else -> "${shortDate(day)}만"
                }
                addView(app.cta(only, app.getColor(R.color.back), app.getColor(R.color.soft)) { save("$only 바꿨어요") { Alarms.move(app, item, day, picked) } }, half(0))
                addView(app.cta("앞으로 계속") { save("앞으로 계속 이 시각이에요") { Alarms.move(app, item, null, picked) } }, half(8))
            }, app.wide(top = 8, side = 8))
        }
        if (!lunch && item.start != item.base) body.addView(
            app.cta("원래 시각으로 되돌리기", 0, app.getColor(R.color.muted), size = 15f, height = 44) { save("원래 시각으로 돌렸어요") { Alarms.move(app, item, null, null) } },
            app.wide(top = 6, side = 8),
        )
    }

    private fun half(left: Int) = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { leftMargin = app.dp(left) }

    private fun save(done: String, change: () -> Unit) {
        change()
        dismiss()
        app.redraw()
        app.say(done)
    }
}
