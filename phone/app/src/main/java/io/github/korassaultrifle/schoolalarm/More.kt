package io.github.korassaultrifle.schoolalarm

import android.view.Gravity
import android.widget.Toast
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** 「전체」 탭: 체중 기록, 알람 시험, 새로고침, 위젯 놓기, 폰 설정 */
class More(app: MainActivity) : Page(app) {
    override fun draw() {
        body.removeAllViews()
        body.addView(app.heading("전체"))

        val grey = app.getColor(R.color.back)
        val ink = app.getColor(R.color.soft)
        val tools = app.card()
        tools.addView(app.row(app.tile(R.drawable.ic_scale, grey, ink), app.name("체중 기록"), app.memo("크롬에서 열려요"), app.chip("열기")).apply {
            pressRow { app.openLink(WEIGHT) }
        })
        tools.addView(app.row(app.tile(R.drawable.ic_bell, grey, ink), app.name("미리 울려 보기"), app.memo("10초 뒤에 울려요"), app.chip("울리기")).apply {
            pressRow {
                Alarms.ringLater(app, AlarmEvent(LocalDateTime.now(), "알람 시험", "이렇게 울려요"), 10)
                Toast.makeText(app, "화면을 끄고 기다려 보세요", Toast.LENGTH_LONG).show()
            }
        })
        tools.addView(app.row(app.tile(R.drawable.ic_refresh, grey, ink), app.name("새로고침"), app.memo("시간표와 앱을 받아요"), app.chip("받기")).apply {
            pressRow(app::refresh)
        })
        tools.addView(Widget.line(app, grey, ink, strong = false))
        body.addView(tools, app.wide())

        val setup = app.setup.card() ?: app.card().apply {
            addView(app.row(app.tile(R.drawable.ic_check, app.getColor(R.color.blueSoft), app.getColor(R.color.blue)), app.name("폰 설정"), app.memo("알람이 울릴 준비가 됐어요")))
        }
        body.addView(setup, app.wide(top = 10))
        Update.card(app)?.let { body.addView(it, app.wide(top = 10)) }

        val made = LocalDateTime.ofInstant(Instant.ofEpochSecond(Update.mine(app) * 60), ZoneId.systemDefault())
        body.addView(app.memo("${shortDate(made.toLocalDate())} ${hhmm(made)}에 만든 앱이에요\n시간표는 ${shortDate(app.schedule.until)}까지 있어요").apply { gravity = Gravity.CENTER }, app.wide(top = 24))
    }

    private companion object {
        const val WEIGHT = "https://korassaultrifle.github.io/school-alarm/#weight"
    }
}
