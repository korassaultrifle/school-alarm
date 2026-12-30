package io.github.korassaultrifle.schoolalarm

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.StateListAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.graphics.text.LineBreakConfig
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.DecelerateInterpolator
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

// 모양과 치수는 토스가 공개한 디자인 문서(tossmini-docs.toss.im)를 참고했어요.
// 회색 바탕에 흰 카드, 파랑은 누르거나 지금 봐야 하는 것에만, 누르면 살짝 작아지게.

/** 이 앱 화면이 앞에 나와 있는 동안 front가 true */
open class Screen : Activity() {
    override fun onResume() {
        super.onResume()
        front = true
    }

    override fun onPause() {
        front = false
        super.onPause()
    }

    companion object {
        @Volatile
        var front = false
            private set
    }
}

/** 앱에 넣은 글꼴 Pretendard. 파일이 없으면 폰 글꼴 */
object Type {
    private val names = mapOf(500 to "Medium", 600 to "SemiBold", 700 to "Bold")
    private val loaded = HashMap<Int, Typeface>()

    fun of(ctx: Context, weight: Int): Typeface = loaded.getOrPut(weight) {
        try {
            Typeface.createFromAsset(ctx.assets, "${names[weight]}.otf")
        } catch (_: RuntimeException) {
            Typeface.create(Typeface.DEFAULT, weight, false)
        }
    }
}

/** schedule.json의 icon 이름에 맞는 그림(Tabler Icons, MIT). 모르는 이름이면 시계 */
object Icons {
    private val byName = mapOf(
        "해" to R.drawable.ic_sun, "체중계" to R.drawable.ic_scale, "걷기" to R.drawable.ic_walk, "책" to R.drawable.ic_book,
        "가방" to R.drawable.ic_bag, "그릇" to R.drawable.ic_bowl, "히라가나" to R.drawable.ic_hiragana, "역기" to R.drawable.ic_barbell,
        "연필" to R.drawable.ic_pencil, "그래프" to R.drawable.ic_chart, "달걀" to R.drawable.ic_egg, "공책" to R.drawable.ic_notebook,
        "달" to R.drawable.ic_moon, "알파벳" to R.drawable.ic_letters, "자전거" to R.drawable.ic_bike, "교회" to R.drawable.ic_church,
        "달리기" to R.drawable.ic_run, "종" to R.drawable.ic_bell,
    )

    fun has(name: String) = name in byName
    fun of(name: String): Int = byName[name] ?: R.drawable.ic_alarm
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

/** 두세 개를 세로로 쌓아요. 폭은 저마다 글자만큼 */
fun Context.stack(align: Int, vararg views: View, gap: Int = 3) = column().apply {
    gravity = align
    views.forEachIndexed { i, one -> addView(one, params(top = if (i == 0) 0 else gap)) }
}

fun Context.params(top: Int = 0, left: Int = 0, right: Int = 0, width: Int = WRAP_CONTENT) =
    LinearLayout.LayoutParams(width, WRAP_CONTENT).apply { setMargins(dp(left), dp(top), dp(right), 0) }

/** 폭을 꽉 채우는 자리 */
fun Context.wide(top: Int = 0, side: Int = 0) = params(top, side, side, MATCH_PARENT)

// ── 글자

fun Context.label(text: CharSequence, size: Float, color: Int = getColor(R.color.ink), weight: Int = 500) = TextView(this).apply {
    this.text = text
    textSize = size
    setTextColor(color)
    typeface = Type.of(context, weight)
    fontFeatureSettings = "tnum"
    letterSpacing = -0.01f
    includeFontPadding = false
    setLineSpacing(0f, 1.18f)
    // 줄이 넘칠 때 "울려 / 요"처럼 낱말 가운데서 끊지 않게
    textLocale = Locale.KOREAN
    if (Build.VERSION.SDK_INT >= 33) lineBreakWordStyle = LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE
}

/** 화면 맨 위 제목 */
fun Context.heading(text: String = "") = label(text, 22f, weight = 700).apply {
    letterSpacing = -0.02f
    isAccessibilityHeading = true
    setPadding(dp(12), dp(20), dp(12), dp(16))
}

fun Context.name(text: String) = label(text, 17f, getColor(R.color.text), 600)
fun Context.memo(text: String) = label(text, 14f, getColor(R.color.muted))

/** 글자 크게 설정을 써도 그대로인 글자. 좁은 칸에만 써요 */
fun Context.fixed(text: String, size: Float, color: Int, weight: Int) = label(text, size, color, weight).apply {
    setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
    maxLines = 1
}

/**
 * text가 한 줄로 wide 안에 들어가는 크기로. 아무리 커도 max(dp)까지만. 글자 크게 설정을 써도 안 넘쳐요.
 * 안드로이드 버전마다 글자 폭을 조금씩 다르게 재서, 폭에 딱 맞추면 마지막 글자가 다음 줄로 밀려 안 보여요.
 * 그래서 조금 남기고, 줄도 바꾸지 않게 해요.
 */
fun TextView.fit(text: String, wide: Int, max: Int) {
    setHorizontallyScrolling(true)
    val at100 = Paint(paint).apply { textSize = 100f }.measureText(text)
    setTextSize(TypedValue.COMPLEX_UNIT_PX, min(context.dp(max).toFloat(), wide * 0.98f / at100 * 100f))
}

// ── 상자와 줄

fun Context.rounded(color: Int, radius: Int) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radius).toFloat()
}

/** 흰 카드. 안에 든 줄은 양옆으로 12dp씩 더 들어가요 */
fun Context.card(top: Int = 8, bottom: Int = 8) = column().apply {
    background = rounded(getColor(R.color.card), 22)
    setPadding(dp(8), dp(top), dp(8), dp(bottom))
}

/** 목록 한 줄. 왼쪽 그림, 이름과 작은 설명, 오른쪽에 시각이나 스위치 */
fun Context.row(left: View?, name: TextView, memo: TextView? = null, right: View? = null) = LinearLayout(this).apply {
    gravity = Gravity.CENTER_VERTICAL
    minimumHeight = dp(64)
    setPadding(dp(12), dp(8), dp(12), dp(8))
    if (left != null) addView(left)
    val words = column().apply {
        addView(name)
        if (memo != null) addView(memo, params(top = 3))
    }
    addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (left != null) leftMargin = dp(14) })
    if (right != null) addView(right, params(left = 12))
}

/** 둥근 네모 안의 외곽선 아이콘 */
fun Context.tile(icon: Int, back: Int, ink: Int = inkOn(back), size: Int = 42) = ImageView(this).apply {
    setImageResource(icon)
    val pad = dp(size) / 4
    setPadding(pad, pad, pad, pad)
    layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    background = rounded(back, size / 3)
    imageTintList = ColorStateList.valueOf(ink)
}

fun ImageView.paint(back: Int, ink: Int = inkOn(back)) {
    (background as GradientDrawable).setColor(back)
    imageTintList = ColorStateList.valueOf(ink)
}

// ── 누르는 것

/** 줄 오른쪽에 붙는 작은 버튼. 누르는 건 줄 전체가 받아도 돼요 */
fun Context.chip(text: String, strong: Boolean = false) = label(text, 14f, getColor(if (strong) R.color.blueText else R.color.soft), 600).apply {
    gravity = Gravity.CENTER
    minHeight = dp(36)
    setPadding(dp(13), 0, dp(13), 0)
    background = rounded(getColor(if (strong) R.color.blueSoft else R.color.back), 11)
}

/** 폭을 꽉 채우는 큰 버튼 */
fun Context.cta(text: String, back: Int = getColor(R.color.blue), ink: Int = WHITE, size: Float = 17f, height: Int = 56, radius: Int = 16, onClick: () -> Unit) =
    label(text, size, ink, 600).apply {
        gravity = Gravity.CENTER
        minHeight = dp(height)
        setPadding(dp(16), dp(8), dp(16), dp(8))
        background = LayerDrawable(arrayOf<Drawable>(rounded(back, radius), touched(radius)))
        press(onClick = onClick)
    }

/** 점심 시각처럼 나란히 놓고 하나를 고르는 큰 버튼들. 고른 것만 파랗게. 둘 다 아닌 시각을 골랐으면 그것도 보여요 */
fun Context.choice(item: Item, back: Int, onPick: (Int) -> Unit) = LinearLayout(this).apply {
    (if (item.chosen) (item.starts + item.start).distinct().sorted() else item.starts).forEachIndexed { i, minute ->
        val on = item.chosen && minute == item.start
        val button = cta(hhmm(minute), if (on) getColor(R.color.blue) else back, if (on) WHITE else getColor(R.color.text), size = 20f, height = 64, radius = 18) { onPick(minute) }
        button.isSelected = on
        button.contentDescription = "${item.name} ${hhmm(minute)}"
        addView(button, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (i > 0) leftMargin = dp(8) })
    }
}

/** 누르는 동안만 보이는 옅은 바탕 */
fun Context.touched(radius: Int) = StateListDrawable().apply {
    addState(intArrayOf(android.R.attr.state_pressed), rounded(getColor(R.color.pressed), radius))
    addState(intArrayOf(), rounded(0, radius))
    setExitFadeDuration(180)
}

/** 누를 수 있게 하고, 누르는 동안 살짝 작아지게 */
fun View.press(to: Float = 0.97f, onClick: () -> Unit) {
    fun size(v: Float, ms: Long) = ObjectAnimator.ofPropertyValuesHolder(
        this, PropertyValuesHolder.ofFloat(View.SCALE_X, v), PropertyValuesHolder.ofFloat(View.SCALE_Y, v),
    ).apply { duration = ms }
    isClickable = true
    isFocusable = true
    stateListAnimator = StateListAnimator().apply {
        addState(intArrayOf(android.R.attr.state_pressed), size(to, 90))
        addState(intArrayOf(), size(1f, 180))
    }
    setOnClickListener { onClick() }
}

/** 카드 안의 줄을 누를 수 있게 */
fun View.pressRow(onClick: () -> Unit) {
    background = context.touched(14)
    press(0.98f, onClick)
}

/** 스위치가 있는 줄. 누르면 손끝에 톡 느껴져요 */
fun View.pressSwitch(onClick: () -> Unit) = pressRow {
    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    onClick()
}

/** 켜고 끄는 스위치. 누르는 건 줄 전체가 받아요 */
class Toggle(ctx: Context) : CompoundButton(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var at = -1f // 0이 꺼짐, 1이 켜짐. 아직 안 그렸으면 -1
    private var moving: ValueAnimator? = null

    init {
        isClickable = false
        isFocusable = false
    }

    /** 처음에는 바로, 그다음부터는 미끄러지며 바뀌어요 */
    fun show(on: Boolean) {
        val to = if (on) 1f else 0f
        if (at >= 0f && isChecked == on) return
        isChecked = on
        moving?.cancel()
        if (at < 0f || !isShown) {
            at = to
            return invalidate()
        }
        moving = ValueAnimator.ofFloat(at, to).apply {
            duration = 200
            interpolator = DecelerateInterpolator()
            addUpdateListener { at = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(context.dp(50), context.dp(30))

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val on = at.coerceIn(0f, 1f)
        paint.color = ColorUtils.blendARGB(context.getColor(R.color.off), context.getColor(R.color.blue), on)
        canvas.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, paint)
        paint.color = WHITE
        canvas.drawCircle(h / 2 + (w - h) * on, h / 2, h / 2 - context.dp(3), paint)
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.Switch"
}
