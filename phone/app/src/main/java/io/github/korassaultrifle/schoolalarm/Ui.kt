package io.github.korassaultrifle.schoolalarm

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min
import kotlin.math.roundToInt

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
    private var medium: Typeface? = null
    private var semi: Typeface? = null

    fun medium(ctx: Context): Typeface = medium ?: load(ctx, "Medium", 500).also { medium = it }
    fun semi(ctx: Context): Typeface = semi ?: load(ctx, "SemiBold", 600).also { semi = it }

    private fun load(ctx: Context, name: String, weight: Int): Typeface = try {
        Typeface.createFromAsset(ctx.assets, "$name.otf")
    } catch (_: RuntimeException) {
        Typeface.create(Typeface.DEFAULT, weight, false)
    }
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

fun Context.label(text: CharSequence, size: Float, color: Int = getColor(R.color.ink), semi: Boolean = false) = TextView(this).apply {
    this.text = text
    textSize = size
    setTextColor(color)
    typeface = if (semi) Type.semi(context) else Type.medium(context)
    fontFeatureSettings = "tnum"
    includeFontPadding = false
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

fun Context.params(top: Int = 0, left: Int = 0, width: Int = WRAP_CONTENT) =
    LinearLayout.LayoutParams(width, WRAP_CONTENT).apply {
        topMargin = dp(top)
        leftMargin = dp(left)
    }

/** 폭을 꽉 채우는 네모 버튼. 글자는 왼쪽 */
fun Context.block(text: String, size: Float, back: Int, height: Int, semi: Boolean = true, onClick: () -> Unit) = Button(this, null, 0).apply {
    val ink = inkOn(back)
    this.text = text
    isAllCaps = false
    isClickable = true
    isFocusable = true
    textSize = size
    typeface = if (semi) Type.semi(context) else Type.medium(context)
    fontFeatureSettings = "tnum"
    letterSpacing = -0.02f
    setTextColor(ink)
    gravity = Gravity.CENTER_VERTICAL
    minHeight = dp(height)
    setPadding(dp(24), dp(8), dp(24), dp(8))
    background = RippleDrawable(ColorStateList.valueOf(ink and 0x33FFFFFF), ColorDrawable(back), null)
    setOnClickListener { onClick() }
}

/** 가운데 글자의 둥근 버튼 */
fun Context.pill(text: String, size: Float, back: Int, height: Int, onClick: () -> Unit) = block(text, size, back, height, onClick = onClick).apply {
    gravity = Gravity.CENTER
    val shape = GradientDrawable().apply {
        setColor(back)
        cornerRadius = dp(22).toFloat()
    }
    background = RippleDrawable(ColorStateList.valueOf(inkOn(back) and 0x33FFFFFF), shape, null)
}

/** 누를 수 있게 하고, 누르면 살짝 번지게 */
fun View.press(ink: Int, onClick: () -> Unit) {
    isClickable = true
    isFocusable = true
    foreground = RippleDrawable(ColorStateList.valueOf(ink and 0x22FFFFFF), null, ColorDrawable(Color.WHITE))
    setOnClickListener { onClick() }
}
