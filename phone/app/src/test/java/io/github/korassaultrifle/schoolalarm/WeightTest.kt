package io.github.korassaultrifle.schoolalarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** 체중 기록을 읽고 쓰고 견주는 규칙. 숫자는 시험용으로 지어낸 것이에요 */
class WeightTest {
    private fun d(day: Int) = LocalDate.of(2026, 12, day)
    private val some = Weights(mapOf(d(1) to Body(61.0, 20.0, 25.0), d(8) to Body(60.0), d(9) to Body(60.4, 19.5)))

    @Test fun `저장했다가 다시 읽으면 그대로`() {
        assertEquals(some.all, Weights.parse(some.toJson()).all)
        assertEquals(0, Weights.parse("{}").days.size)
    }

    @Test fun `7일 평균과 처음 기록을 견준다`() {
        assertEquals(61.0, some.mean(d(1)), 1e-9)
        assertEquals(60.0, some.mean(d(8)), 1e-9) // 1일 것은 7일이 넘어서 빠져요
        assertEquals(60.2, some.mean(d(9)), 1e-9)
        assertEquals("12월 1일보다 0.8kg 줄었어요", some.story)
        assertEquals("12월 1일보다 1.0kg 늘었어요", Weights(mapOf(d(1) to Body(60.0), d(20) to Body(61.0))).story)
        assertEquals("12월 1일과 같아요", Weights(mapOf(d(1) to Body(60.0), d(20) to Body(60.0))).story)
        assertNull(Weights(mapOf(d(1) to Body(60.0))).story)
        assertNull(Weights().story)
    }

    @Test fun `체지방률과 골격근량은 잰 날만`() {
        assertEquals("19.5 -0.5", some.last { it.fat }!!.let { "${one(it.first)} ${one(it.second!!)}" })
        assertEquals(25.0 to null, some.last { it.muscle })
        assertNull(Weights(mapOf(d(1) to Body(60.0))).last { it.fat })
    }

    @Test fun `오늘 것을 다시 넣으면 바뀌고, 가져온 기록은 앱에 있는 것을 안 건드린다`() {
        assertEquals(Body(59.9), some.with(d(9), Body(59.9)).all[d(9)])
        val all = some + Weights(mapOf(d(8) to Body(70.0), d(5) to Body(60.7)))
        assertEquals(listOf(d(1), d(5), d(8), d(9)), all.days)
        assertEquals(60.0, all.all.getValue(d(8)).kg, 1e-9)
    }

    @Test fun `크롬에서 넘어온 글 읽기`() {
        val got = Weights.read("2026-12-01,61,20.1,25.5;2026-12-02,60.5,,;2026-12-03,,20,;엉뚱한 줄;2026-13-40,60,,;2026-12-04,999,,;2026-12-05,60.1,99,1")
        assertEquals(mapOf(d(1) to Body(61.0, 20.1, 25.5), d(2) to Body(60.5), d(5) to Body(60.1)), got.all.toMap())
        assertEquals(0, Weights.read("").days.size)
    }
}
