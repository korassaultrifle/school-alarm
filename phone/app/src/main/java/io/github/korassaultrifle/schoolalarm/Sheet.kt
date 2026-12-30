package io.github.korassaultrifle.schoolalarm

import android.annotation.SuppressLint
import android.app.Dialog
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.max

/** 아래에서 올라오는 창. 아래로 쓸어내리거나 바깥을 누르면 닫혀요 */
open class Sheet(app: MainActivity) : Dialog(app, R.style.Sheet) {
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
}

/** 일정 하나를 누르면 나오는 창: 언제 어떻게 울리는지, 켜고 끄기. 점심은 시각도 여기서 바꿔요 */
class ItemSheet(private val app: MainActivity, private val item: Item, private val day: LocalDate) : Sheet(app) {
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
        body.addView(app.row(null, app.name(if (item.ring == Ring.BUZZ) "진동" else "알람"), how, toggle).apply {
            pressSwitch {
                Alarms.switch(app, Store.switches(app).flip(item, at))
                app.redraw()
                draw()
            }
        }, app.wide())
        draw()
        if (item.link.isNotEmpty()) body.addView(app.cta(if ("weight" in item.link) "체중 기록하기" else "열기", app.getColor(R.color.back), app.getColor(R.color.soft)) {
            dismiss()
            app.openLink(item.link)
        }, app.wide(top = 12, side = 8))
        body.addView(app.cta("확인") { dismiss() }, app.wide(top = if (item.link.isEmpty()) 14 else 8, side = 8))
    }

    private fun whenText(): String {
        val days = item.dayText.ifEmpty { item.group }
        if (item.starts.isNotEmpty()) return "$days ${item.startsText}"
        return listOf("$days ${hhmm(item.start)}", item.note).filter { it.isNotEmpty() }.joinToString(", ")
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
