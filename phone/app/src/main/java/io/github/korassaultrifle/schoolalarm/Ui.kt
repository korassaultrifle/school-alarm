package io.github.korassaultrifle.schoolalarm

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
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

val BOLD: Typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

fun Context.label(text: CharSequence, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
    this.text = text
    textSize = size
    setTextColor(context.getColor(color))
    if (bold) typeface = BOLD
}

fun Context.params(top: Int = 0, width: Int = WRAP_CONTENT) =
    LinearLayout.LayoutParams(width, WRAP_CONTENT).apply { topMargin = dp(top) }

/** main = 색을 채운 큰 버튼, 아니면 글자만 있는 버튼 */
fun Context.button(text: String, main: Boolean, onClick: () -> Unit) = Button(this, null, 0).apply {
    this.text = text
    isAllCaps = false
    isClickable = true
    isFocusable = true
    textSize = 17f
    minHeight = dp(52)
    val shape = GradientDrawable().apply {
        cornerRadius = dp(14).toFloat()
        setColor(if (main) context.getColor(R.color.go) else Color.TRANSPARENT)
    }
    val mask = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(Color.WHITE) }
    background = RippleDrawable(ColorStateList.valueOf(Color.parseColor("#33FFFFFF")), shape, mask)
    if (main) {
        gravity = Gravity.CENTER
        typeface = BOLD
        setTextColor(context.getColor(R.color.on_go))
        setPadding(dp(20), dp(12), dp(20), dp(12))
    } else {
        gravity = Gravity.CENTER_VERTICAL
        setTextColor(context.getColor(R.color.fg))
        setPadding(0, dp(12), 0, dp(12))
    }
    setOnClickListener { onClick() }
}
