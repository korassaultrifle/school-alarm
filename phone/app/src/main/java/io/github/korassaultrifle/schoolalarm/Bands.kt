package io.github.korassaultrifle.schoolalarm

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils

/** 하루를 일정마다 한 색으로 나눈 띠. 지난 일정은 가는 줄로 접히고, 누르면 펴져요 */
class Bands(
    private val ctx: Context,
    private val minute: Int, // 지금 시각(분). 오늘이 아니면 -1
    private val next: Pair<Int, String>?, // 다음 알람이 시작하는 분과 "30분 뒤"
    private val muted: Set<String>, // 하나씩 꺼 둔 알람
    private val off: Boolean, // 통째로 꺼 뒀는지. 맨 위에 크게 적혀 있어서 줄마다 적지는 않아요
    private val showPast: Boolean,
    private val onShowPast: (Boolean) -> Unit,
    private val onPick: () -> Unit,
) {
    private val paper = ctx.getColor(R.color.paper)
    private var live: Item? = null

    fun into(list: LinearLayout, items: List<Item>) {
        live = items.lastOrNull { minute >= it.start && !past(it) } // 겹치면 나중에 시작한 것
        if (showPast && items.any(::past)) list.addView(ctx.block("지난 일정 접기", 15f, paper, 44, semi = false) { onShowPast(false) }.apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setTextColor(ctx.getColor(R.color.muted))
        }, ctx.params(top = -16, width = MATCH_PARENT))
        val bands = nest(items).flatMap { b -> if (folded(b.item)) (listOf(b.item) + b.inner).map { Band(it) } else listOf(b) }
        fill(list, bands, wide = ctx.resources.displayMetrics.widthPixels)
    }

    private fun past(it: Item) = minute >= it.end
    private fun folded(it: Item) = past(it) && !showPast

    // 지난 일정은 바탕만 옅게 하고, 글자는 읽히게
    private fun back(it: Item) = if (past(it)) ColorUtils.blendARGB(it.color, paper, 0.5f) else it.color
    private fun ink(it: Item) = if (past(it)) ColorUtils.setAlphaComponent(ctx.getColor(R.color.ink), 168) else inkOn(it.color)

    private fun fill(list: LinearLayout, bands: List<Band>, wide: Int) {
        val old = ArrayList<Item>()
        fun flush() {
            if (old.isNotEmpty()) list.addView(lines(old.toList()), ctx.params(width = MATCH_PARENT))
            old.clear()
        }
        for (b in bands) {
            if (folded(b.item)) {
                old += b.item
                continue
            }
            flush()
            val view = if (b.inner.isEmpty()) {
                band(b.item, wide)
            } else {
                val inner = ctx.column()
                fill(inner, b.inner.map { Band(it) }, wide - ctx.dp(24))
                ctx.column().apply {
                    setBackgroundColor(back(b.item))
                    setPadding(0, 0, 0, ctx.dp(20))
                    addView(band(b.item, wide), ctx.params(width = MATCH_PARENT))
                    addView(inner, ctx.params(left = 24, width = MATCH_PARENT))
                }
            }
            list.addView(view, ctx.params(width = MATCH_PARENT))
        }
        flush()
    }

    private fun lines(old: List<Item>) = ctx.column().apply {
        contentDescription = "지난 일정 ${old.size}개 보기"
        isClickable = true
        isFocusable = true
        setOnClickListener { onShowPast(true) }
        old.forEach { one ->
            addView(View(ctx).apply { setBackgroundColor(one.color) }, LinearLayout.LayoutParams(MATCH_PARENT, ctx.dp(7)))
        }
    }

    private fun band(it: Item, wide: Int): View {
        val ink = ink(it)
        val time = ctx.label(hhmm(it.start), 21f, ink).apply { minWidth = ctx.dp(78) }
        val name = ctx.label(it.name, 21f, ink, semi = true)
        val memo = it.note.ifEmpty { if (it.ring == Ring.NONE) "${hhmm(it.end)}까지" else "" }
        val end: View? = when {
            !off && it.ring != Ring.NONE && it.key in muted -> ctx.label("꺼짐", 17f, ink)
            it === live -> ctx.label("지금", 17f, ink, semi = true)
            next != null && it.start == next.first && it.ring != Ring.NONE -> ctx.label(next.second, 17f, ink, semi = true)
            !off && it.ring == Ring.LOUD -> ImageView(ctx).apply {
                setImageResource(R.drawable.ic_bell)
                imageTintList = ColorStateList.valueOf(ink)
                contentDescription = "끌 때까지 울리는 알람"
            }
            else -> null
        }

        val text = LinearLayout(ctx).apply { addView(name) }
        if (memo.isNotEmpty()) {
            val note = ctx.label(memo, 15f, ink)
            // 한 줄에 다 안 들어가면 메모를 아랫줄로
            val oneLine = listOfNotNull(time, name, note, end).sumOf { v -> wideOf(v) } + ctx.dp(48 + 9 + 12) <= wide
            if (!oneLine) text.orientation = LinearLayout.VERTICAL
            text.addView(note, if (oneLine) ctx.params(left = 9) else ctx.params(top = 2))
        }
        return LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.dp(64)
            setPadding(ctx.dp(24), ctx.dp(12), ctx.dp(24), ctx.dp(12))
            setBackgroundColor(back(it))
            press(ink) { onPick() }
            addView(time)
            addView(text, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (end != null) addView(end, ctx.params(left = 12))
        }
    }

    private fun wideOf(v: View): Int {
        v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        return v.measuredWidth
    }
}

/** 날짜 고르는 칸에 넣는, 하루를 작게 줄인 띠 */
class Strip(ctx: Context, private val stripes: List<Stripe>) : View(ctx) {
    private val paint = Paint()

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(context.getColor(R.color.empty))
        for (s in stripes) {
            paint.color = s.color
            canvas.drawRect(0f, s.top * height, width.toFloat(), s.bottom * height, paint)
        }
    }
}
