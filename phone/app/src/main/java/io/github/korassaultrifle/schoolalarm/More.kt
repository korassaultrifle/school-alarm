package io.github.korassaultrifle.schoolalarm

import android.view.Gravity
import android.widget.Toast
import java.time.LocalDateTime

/** 「전체」 탭: 체중 기록, 알람 시험, 폰 설정 */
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
        tools.addView(app.row(app.tile(R.drawable.ic_bell, grey, ink), app.name("알람 미리 울려 보기"), app.memo("10초 뒤에 울려요"), app.chip("울리기")).apply {
            pressRow {
                Alarms.ringLater(app, AlarmEvent(LocalDateTime.now(), "알람 시험", "이렇게 울려요"), 10)
                Toast.makeText(app, "화면을 끄고 기다려 보세요", Toast.LENGTH_LONG).show()
            }
        })
        body.addView(tools, app.wide())

        val setup = app.setup.card() ?: app.card().apply {
            addView(app.row(app.tile(R.drawable.ic_check, app.getColor(R.color.blueSoft), app.getColor(R.color.blue)), app.name("폰 설정"), app.memo("알람이 울릴 준비가 됐어요")))
        }
        body.addView(setup, app.wide(top = 10))

        body.addView(app.memo("${shortDate(app.schedule.until)}까지의 시간표예요").apply { gravity = Gravity.CENTER }, app.wide(top = 24))
    }

    private companion object {
        const val WEIGHT = "https://korassaultrifle.github.io/school-alarm/#weight"
    }
}
