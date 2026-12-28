package io.github.korassaultrifle.schoolalarm

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.LocalDate

/** 알람마다 켜고 끄는 화면. 누르는 즉시 저장되고 알람도 다시 걸려요 */
class SwitchActivity : Screen() {
    private lateinit var lead: TextView
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        list = column()
        val col = column().apply { setPadding(0, dp(28), 0, dp(28)) }
        col.addView(label("하나씩 켜고 끄기", 32f, semi = true).apply {
            letterSpacing = -0.03f
            setPadding(dp(24), 0, dp(24), 0)
        })
        lead = label("", 17f).apply { setPadding(dp(24), 0, dp(24), 0) }
        col.addView(lead, params(top = 6))
        col.addView(list, params(width = MATCH_PARENT))
        setContentView(ScrollView(this).apply {
            setBackgroundColor(getColor(R.color.paper))
            isVerticalScrollBarEnabled = false
            addView(col)
        })
    }

    override fun onResume() {
        super.onResume()
        draw()
    }

    private fun draw() {
        val alarms = Store.load(this).alarms(LocalDate.now())
        val keys = alarms.map { it.key }.toSet()
        val switches = Store.switches(this)
        val quiet = switches.silent(keys)
        lead.text = if (switches.isOff(keys)) "지금은 다 꺼져 있어요. 누르면 그 알람만 켜져요." else "끈 알람은 다시 켤 때까지 안 울려요."
        list.removeAllViews()
        for (group in GROUPS) {
            val some = alarms.filter { it.group == group }
            if (some.isEmpty()) continue
            list.addView(label(group, 19f, semi = true).apply { setPadding(dp(24), 0, dp(24), dp(10)) }, params(top = 26))
            some.forEach { list.addView(row(it, on = it.key !in quiet, keys), params(width = MATCH_PARENT)) }
        }
        list.addView(pill("닫기", 22f, getColor(R.color.ink), 76) { finish() }, params(top = 28, left = 24, width = MATCH_PARENT).apply { rightMargin = dp(24) })
    }

    private fun row(it: Item, on: Boolean, keys: Set<String>): LinearLayout {
        val back = if (on) it.color else getColor(R.color.empty)
        val ink = if (on) inkOn(it.color) else getColor(R.color.muted)
        val name = column()
        name.addView(label(it.name, 21f, ink, semi = true))
        val memo = listOf(it.dayText, if (it.ring == Ring.LOUD) "끌 때까지 울려요" else "").filter { t -> t.isNotEmpty() }.joinToString(", ")
        if (memo.isNotEmpty()) name.addView(label(memo, 15f, ink), params(top = 2))
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64)
            setPadding(dp(24), dp(11), dp(24), dp(11))
            setBackgroundColor(back)
            contentDescription = "${it.group} ${hhmm(it.start)} ${it.name} ${if (on) "켜짐" else "꺼짐"}"
            press(ink) { flip(it.key, keys) }
            addView(label(hhmm(it.start), 21f, ink).apply { minWidth = dp(78) })
            addView(name, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(Toggle(context, on, ink, back), params(left = 12))
        }
    }

    private fun flip(key: String, keys: Set<String>) {
        Alarms.switch(this, Store.switches(this).flip(key, keys))
        draw()
    }

    private companion object {
        val GROUPS = listOf("평일", "토요일", "일요일", "주말", "하루만")
    }
}

/** 켜짐은 꽉 찬 알약, 꺼짐은 테두리만. 누르는 건 줄 전체가 받아요 */
class Toggle(ctx: Context, on: Boolean, private val ink: Int, private val back: Int, private val high: Int = 30) : CompoundButton(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        isChecked = on
        isClickable = false
        isFocusable = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(context.dp(high * 26 / 15), context.dp(high))

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val line = context.dp(2).toFloat()
        paint.color = ink
        if (isChecked) {
            paint.style = Paint.Style.FILL
            canvas.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, paint)
            paint.color = back
            canvas.drawCircle(w - h / 2, h / 2, h / 2 - context.dp(4), paint)
        } else {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = line
            canvas.drawRoundRect(line / 2, line / 2, w - line / 2, h - line / 2, h / 2, h / 2, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(h / 2, h / 2, h / 2 - context.dp(7), paint)
        }
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.Switch"
}
