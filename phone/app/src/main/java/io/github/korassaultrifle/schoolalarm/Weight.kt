package io.github.korassaultrifle.schoolalarm

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.SortedMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/** 그날 잰 몸. 체지방률과 골격근량은 잰 날에만 있어요 */
data class Body(val kg: Double, val fat: Double? = null, val muscle: Double? = null)

/** 체중 기록. 맨 처음 기록과 견줘요 */
class Weights(all: Map<LocalDate, Body> = emptyMap()) {
    val all: SortedMap<LocalDate, Body> = all.toSortedMap()
    val days: List<LocalDate> = this.all.keys.toList()

    /** 그날까지 7일 동안 잰 체중의 평균. 하루 숫자는 물 때문에 흔들려요 */
    fun mean(d: LocalDate): Double = all.subMap(d.minusDays(6), d.plusDays(1)).values.map { it.kg }.average()

    /** "12월 28일보다 0.8kg 줄었어요". 기록이 하나뿐이면 null */
    val story: String? get() {
        if (days.size < 2) return null
        val gap = mean(days.last()) - all.getValue(days.first()).kg
        val since = shortDate(days.first())
        return if (one(abs(gap)) == "0.0") "${since}과 같아요" else "${since}보다 ${one(abs(gap))}kg ${if (gap < 0) "줄었어요" else "늘었어요"}"
    }

    /** 체지방률이나 골격근량을 마지막으로 잰 값과, 처음 쟀을 때와의 차이 */
    fun last(of: (Body) -> Double?): Pair<Double, Double?>? {
        val some = all.values.mapNotNull(of)
        return some.lastOrNull()?.let { it to if (some.size < 2) null else it - some.first() }
    }

    fun with(d: LocalDate, b: Body) = Weights(all + (d to b))

    /** 다른 기록을 더해요. 같은 날이 둘 다 있으면 여기 있는 것을 써요 */
    operator fun plus(more: Weights) = Weights(more.all + all)

    fun toJson(): String = JSONObject().apply {
        for ((d, b) in all) put("$d", JSONObject().put("kg", b.kg).put("fat", b.fat).put("muscle", b.muscle))
    }.toString()

    companion object {
        fun parse(text: String): Weights {
            val o = JSONObject(text)
            fun JSONObject.number(key: String) = if (has(key)) getDouble(key) else null
            return Weights(o.keys().asSequence().associate { d -> LocalDate.parse(d) to o.getJSONObject(d).run { Body(getDouble("kg"), number("fat"), number("muscle")) } })
        }

        /** 크롬에서 넘어온 글. "2026-12-28,70.1,20.5,30.2;2026-12-29,70.0,,"처럼 날짜, 체중, 체지방률, 골격근량. 이상한 줄은 빼요 */
        fun read(text: String): Weights = Weights(text.split(";").mapNotNull { line ->
            val part = line.split(",")
            fun number(i: Int, ok: ClosedFloatingPointRange<Double>) = part.getOrNull(i)?.toDoubleOrNull()?.takeIf { it in ok }
            val d = runCatching { LocalDate.parse(part[0]) }.getOrNull() ?: return@mapNotNull null
            number(1, 30.0..200.0)?.let { d to Body(it, number(2, 3.0..60.0), number(3, 10.0..80.0)) }
        }.toMap())
    }
}

/** 소수점 한 자리 */
fun one(v: Double): String = String.format(Locale.US, "%.1f", v)

/** 「체중」 탭: 7일 평균과 그래프, 오늘 잰 것 넣기 */
class WeightPage(app: MainActivity) : Page(app) {
    override fun draw() {
        val w = Store.weights(app)
        body.removeAllViews()
        body.addView(app.heading("체중"))

        val card = app.card(top = 22, bottom = 16)
        val now = if (w.days.isEmpty()) "아직 기록이 없어요" else "${one(w.mean(w.days.last()))}kg"
        val about = when (w.days.size) {
            0 -> "아침에 화장실 다녀와서 재면 가장 정확해요"
            1 -> "이틀 넘게 넣으면 그래프가 보여요"
            else -> "${w.story}"
        }
        card.addView(app.label(now, if (w.days.isEmpty()) 19f else 32f, weight = 700).apply { letterSpacing = -0.03f }, app.wide(side = 12))
        card.addView(app.label(about, 15f, app.getColor(R.color.muted)), app.wide(top = 6, side = 12))
        if (w.days.size > 1) {
            card.addView(WeightChart(app, w), app.wide(top = 18, side = 12))
            card.addView(app.memo("점은 그날 잰 것, 파란 선은 7일 평균이에요"), app.wide(top = 8, side = 12))
        }
        val done = LocalDate.now() in w.all
        card.addView(app.cta(if (done) "오늘 기록 고치기" else "오늘 체중 넣기", app.getColor(if (done) R.color.back else R.color.blue), if (done) app.getColor(R.color.soft) else WHITE) {
            app.open(WeightSheet(app))
        }, app.wide(top = 20, side = 8))
        body.addView(card, app.wide())

        val more = listOfNotNull(line("체지방률", "%", "%p", w.last { it.fat }), line("골격근량", "kg", "kg", w.last { it.muscle }))
        if (more.isNotEmpty()) body.addView(app.card().apply { for (one in more) addView(one) }, app.wide(top = 10))

        if (!Store.moved(app)) body.addView(app.card().apply {
            addView(app.row(app.tile(R.drawable.ic_refresh, app.getColor(R.color.back), app.getColor(R.color.soft)), app.name("전에 적은 기록"), app.memo("크롬과 루틴에 있는 걸 가져와요"), app.chip("가져오기")).apply {
                pressRow { Open.browse(app, MOVE) }
            })
        }, app.wide(top = 10))
        body.addView(app.memo("이 폰에만 저장돼요").apply { gravity = Gravity.CENTER }, app.wide(top = 24))
    }

    private fun line(name: String, unit: String, gapUnit: String, last: Pair<Double, Double?>?): View? {
        val (now, gap) = last ?: return null
        val memo = when {
            gap == null -> null
            one(abs(gap)) == "0.0" -> "처음과 같아요"
            else -> "처음보다 ${one(abs(gap))}$gapUnit ${if (gap < 0) "줄었어요" else "늘었어요"}"
        }
        return app.row(null, app.name(name), memo?.let(app::memo), app.name("${one(now)}$unit"))
    }

    private companion object {
        const val MOVE = "https://korassaultrifle.github.io/school-alarm/#move"
    }
}

/** 체중 그래프 */
class WeightChart(ctx: Context, private val w: Weights) : View(ctx) {
    private val unit = resources.displayMetrics.density
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12 * unit
        typeface = Type.of(ctx, 500)
        strokeCap = Paint.Cap.ROUND
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (170 * unit).roundToInt())

    override fun onDraw(canvas: Canvas) {
        val first = w.days.first()
        val end = w.days.last()
        val last = maxOf(end, first.plusDays(13)) // 며칠 안 됐을 때 점이 듬성듬성 벌어지지 않게
        val kg = w.all.values.map { it.kg }
        val low = floor(kg.min() - 0.5).toInt()
        val high = max(low + 2, ceil(kg.max() + 0.5).toInt()).let { if ((it - low) % 2 == 0) it else it + 1 } // 눈금 셋의 간격이 같게
        val left = 34 * unit
        val right = width - 6 * unit
        val top = 8 * unit
        val bottom = height - 26 * unit
        fun x(d: LocalDate) = left + (right - left) * ChronoUnit.DAYS.between(first, d) / ChronoUnit.DAYS.between(first, last)
        fun y(v: Double) = (top + (bottom - top) * (high - v) / (high - low)).toFloat()

        for (at in listOf(high, (high + low) / 2, low)) {
            brush.color = context.getColor(R.color.back)
            brush.strokeWidth = 1.5f * unit
            canvas.drawLine(left, y(at.toDouble()), right, y(at.toDouble()), brush)
            brush.color = context.getColor(R.color.muted)
            canvas.drawText("$at", 0f, y(at.toDouble()) + 4 * unit, brush)
        }
        canvas.drawText(shortDate(first), left, height - 4 * unit, brush)
        val text = shortDate(last)
        canvas.drawText(text, right - brush.measureText(text), height - 4 * unit, brush)

        brush.color = context.getColor(R.color.off)
        for ((d, b) in w.all) canvas.drawCircle(x(d), y(b.kg), 3 * unit, brush)
        brush.color = context.getColor(R.color.blue)
        brush.strokeWidth = 3 * unit
        w.days.zipWithNext { a, b -> canvas.drawLine(x(a), y(w.mean(a)), x(b), y(w.mean(b)), brush) }
        canvas.drawCircle(x(end), y(w.mean(end)), 5 * unit, brush)
    }
}

/** 오늘 잰 체중을 돌려서 넣는 창. 지난번 숫자에서 시작해요. 체지방률과 골격근량은 잰 날만 넣어요 */
class WeightSheet(app: MainActivity) : Sheet(app) {
    private class Part(val name: String, val ask: String, val hint: String, val unit: String, val range: IntRange, var tenths: Int, val of: (Body) -> Double?) {
        var filled = false // 저장할 숫자가 있는지
        val text get() = one(tenths / 10.0) + unit
    }

    private val today = LocalDate.now()
    private val saved = Store.weights(app)
    private val parts = listOf(
        Part("체중", "오늘 몇 kg예요?", "아침에 화장실 다녀와서 재면 가장 정확해요", "kg", 30..199, 700) { it.kg },
        Part("체지방률", "체지방률은 몇 %예요?", "잰 날에만 넣으면 돼요", "%", 3..60, 200) { it.fat },
        Part("골격근량", "골격근량은 몇 kg예요?", "잰 날에만 넣으면 돼요", "kg", 10..80, 300) { it.muscle },
    )
    private var at = parts[0]
    private val title = app.label("", 22f, weight = 700).apply { letterSpacing = -0.02f }
    private val memo = app.label("", 15f, app.getColor(R.color.muted))
    private val tabs = LinearLayout(app)
    private val space = FrameLayout(app)

    init {
        for (part in parts) {
            saved.last(part.of)?.let { part.tenths = (it.first * 10).roundToInt() }
            part.filled = part === at || saved.all[today]?.let(part.of) != null
        }
        body.addView(title, app.wide(top = 4, side = 12))
        body.addView(memo, app.wide(top = 5, side = 12))
        body.addView(tabs, app.wide(top = 16, side = 8))
        body.addView(space, app.wide(top = 6))
        body.addView(app.cta("저장") { save() }, app.wide(top = 8, side = 8))
        draw()
    }

    private fun draw() {
        val part = at
        title.text = part.ask
        val before = saved.days.lastOrNull { it < today && part.of(saved.all.getValue(it)) != null }
        memo.text = if (before == null) part.hint else "지난번은 ${shortDate(before)} ${one(part.of(saved.all.getValue(before))!!)}${part.unit}"
        drawTabs()
        val whole = wheel(part.range.map { "$it" }, part.tenths / 10 - part.range.first, wrap = false)
        val tenth = wheel(List(10) { "$it" }, part.tenths % 10)
        fun moved() {
            part.tenths = (part.range.first + whole.value) * 10 + tenth.value
            part.filled = true
            drawTabs()
        }
        whole.setOnValueChangedListener { _, _, _ -> moved() }
        tenth.setOnValueChangedListener { _, from, to -> // 9에서 한 칸 올리면 앞자리도 하나 올라가요
            if (from == 9 && to == 0) whole.value = minOf(whole.value + 1, whole.maxValue)
            if (from == 0 && to == 9) whole.value = maxOf(whole.value - 1, whole.minValue)
            moved()
        }
        space.removeAllViews()
        space.addView(wheels(whole, ".", tenth, part.unit))
    }

    private fun drawTabs() {
        tabs.removeAllViews()
        parts.forEachIndexed { i, part ->
            val on = part === at
            tabs.addView(app.column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                background = app.rounded(app.getColor(if (on) R.color.blueSoft else R.color.back), 14)
                setPadding(0, app.dp(10), 0, app.dp(10))
                isSelected = on
                addView(app.fixed(part.name, 13f, app.getColor(if (on) R.color.blueText else R.color.muted), 500), app.params())
                addView(app.fixed(if (part.filled) part.text else "넣기", 16f, app.getColor(if (on) R.color.blueText else if (part.filled) R.color.text else R.color.muted), 600), app.params(top = 4))
                press(0.96f) { if (at !== part) { at = part; draw() } }
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (i > 0) leftMargin = app.dp(8) })
        }
    }

    private fun save() {
        fun value(part: Part) = if (part.filled) part.tenths / 10.0 else null
        val all = saved.with(today, Body(parts[0].tenths / 10.0, value(parts[1]), value(parts[2])))
        Store.setWeights(app, all)
        Alarms.reschedule(app) // 위젯의 단추도 치워요
        dismiss()
        app.redraw()
        app.say(listOfNotNull("저장했어요", all.story).joinToString(". "))
    }
}

/** 크롬에서 넘어온 체중 기록을 넣을지 묻는 창. 다른 데서 몰래 넣지 못하게 꼭 물어봐요 */
class MoveSheet(app: MainActivity, more: Weights) : Sheet(app) {
    init {
        val count = more.days.size
        body.addView(app.label("체중 기록 ${count}개를 가져올까요?", 22f, weight = 700).apply { letterSpacing = -0.02f }, app.wide(top = 4, side = 12))
        body.addView(app.label("${shortDate(more.days.first())}부터 ${shortDate(more.days.last())}까지예요", 15f, app.getColor(R.color.muted)), app.wide(top = 5, side = 12))
        body.addView(app.cta("가져오기") {
            Store.setWeights(app, Store.weights(app) + more)
            Store.setMoved(app)
            dismiss()
            app.showWeight()
            app.say("기록 ${count}개를 가져왔어요")
        }, app.wide(top = 20, side = 8))
    }
}
