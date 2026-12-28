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

/** 일정 하나를 누르면 나오는 창: 언제 어떻게 울리는지, 켜고 끄기 */
class ItemSheet(private val app: MainActivity, private val item: Item) : Sheet(app) {
    private val how = app.memo("")
    private val toggle = Toggle(app)

    init {
        val head = LinearLayout(app).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(app.dp(12), app.dp(4), app.dp(12), app.dp(10))
            addView(app.tile(Icons.of(item.icon), item.color, size = 52))
            addView(app.column().apply {
                addView(app.label(item.name, 22f, weight = 700).apply { letterSpacing = -0.02f })
                addView(app.label(listOf("${item.dayText.ifEmpty { item.group }} ${hhmm(item.start)}", item.note).filter { it.isNotEmpty() }.joinToString(", "), 15f, app.getColor(R.color.muted)), app.params(top = 4))
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { leftMargin = app.dp(14) })
        }
        body.addView(head, app.wide())
        if (item.ring == Ring.NONE) {
            body.addView(app.row(null, app.name("알람 없이 시간표에만 있어요")), app.wide())
        } else {
            body.addView(app.row(null, app.name("이 알람"), how, toggle).apply {
                pressSwitch {
                    Alarms.switch(app, Store.switches(app).flip(item.key, app.keys()))
                    app.redraw()
                    draw()
                }
            }, app.wide())
            draw()
        }
        if (item.link.isNotEmpty()) body.addView(app.cta(if ("weight" in item.link) "체중 기록하기" else "열기", app.getColor(R.color.back), app.getColor(R.color.soft)) {
            dismiss()
            app.openLink(item.link)
        }, app.wide(top = 12, side = 8))
        body.addView(app.cta("확인") { dismiss() }, app.wide(top = if (item.link.isEmpty()) 14 else 8, side = 8))
    }

    private fun draw() {
        val on = item.key !in Store.switches(app).silent(app.keys())
        toggle.show(on)
        how.text = when {
            !on -> "꺼 뒀어요"
            item.ring == Ring.LOUD -> "끌 때까지 울려요"
            else -> "알림이 한 번 와요"
        }
    }
}
