package io.github.korassaultrifle.schoolalarm

import android.view.View
import android.widget.ScrollView
import android.widget.TextView

/** 아래 탭 하나의 화면 */
abstract class Page(protected val app: MainActivity) {
    protected val body = app.column()

    val view = ScrollView(app).apply {
        isVerticalScrollBarEnabled = false
        addView(body)
    }

    protected fun dp(v: Int) = app.dp(v)

    /** 아래쪽은 떠 있는 탭과 폰의 손잡이에 가리지 않게 비워 둬요 */
    fun lift(bottom: Int) = body.setPadding(dp(12), dp(8), dp(12), bottom + dp(100))

    abstract fun draw()
}

/** 알람을 통째로 켜고 끄는 줄. 「오늘」과 「알람」 탭에 있어요 */
class Power(private val app: MainActivity, memo: TextView? = null) {
    private val name = app.name("모든 알람")
    private val toggle = Toggle(app)

    val view = app.row(null, name, memo, toggle).apply {
        pressSwitch {
            Alarms.switch(app, Store.switches(app).flipAll(app.keys()))
            app.redraw()
        }
    }

    fun show(off: Boolean, ink: Int) {
        view.visibility = if (app.keys().isEmpty()) View.GONE else View.VISIBLE
        view.contentDescription = if (off) "모든 알람 꺼짐" else "모든 알람 켜짐"
        name.setTextColor(ink)
        toggle.show(!off)
    }
}
