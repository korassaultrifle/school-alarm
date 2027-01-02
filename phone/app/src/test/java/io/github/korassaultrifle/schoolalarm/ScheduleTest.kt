package io.github.korassaultrifle.schoolalarm

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/** 실제 data/schedule.json이 앱에서 읽히는지, 시간표 규칙이 맞는지 */
class ScheduleTest {
    private val real = Schedule.parse(File("../../data/schedule.json").readText())

    private fun small(extra: String = "") = Schedule.parse(
        """{ "updated": "2026-12-25", "from": "2026-12-26", "until": "2027-01-10",
             "holidays": { "2027-01-01": "새해 첫날" },
             "items": [
               { "name": "기상", "days": "월화수목금", "start": "07:00", "end": "07:05", "ring": "loud", "button": "일어났어요", "work": true },
               { "name": "체중", "days": "월화수목금", "start": "07:05", "end": "07:10", "work": true },
               { "name": "알바", "days": "월화수목금", "start": "09:00", "end": "18:00", "ring": "none", "work": true },
               { "name": "영어", "days": "토", "start": "11:00", "end": "12:00" } $extra ] }"""
    )

    private companion object {
        const val LUNCH = """, { "name": "점심", "note": "아니면 12:30", "days": "월화수목금", "start": "11:30", "end": "12:30", "or": "12:30", "ask": "11:00", "ring": "none", "work": true }"""
    }

    private fun Schedule.names(d: String, off: Set<LocalDate> = emptySet()) =
        itemsOn(LocalDate.parse(d), off).map { "${hhmm(it.start)} ${it.name}" }

    @Test fun `진짜 시간표를 읽고 끝까지 알람을 셀 수 있다`() {
        val all = real.eventsAfter(LocalDateTime.of(2020, 1, 1, 0, 0), limit = 100_000)
        assertTrue(all.isNotEmpty())
        assertEquals(all.sortedBy { it.at }, all)
        assertEquals(all.size, all.map { it.at }.toSet().size)
    }

    @Test fun `시작 전에는 첫 일정이 다음 알람`() {
        val ev = small().eventsAfter(LocalDateTime.parse("2026-12-25T12:00")).single()
        assertEquals(LocalDateTime.parse("2026-12-26T11:00"), ev.at)
        assertEquals("영어", ev.title)
    }

    @Test fun `출근하는 날`() {
        val s = small()
        assertEquals(listOf("07:00 기상", "07:05 체중", "09:00 알바"), s.names("2026-12-28"))
        val evs = s.eventsAfter(LocalDateTime.parse("2026-12-28T06:59:59"), limit = 3)
        assertEquals(listOf("기상", "체중", "기상"), evs.map { it.title }) // 알바는 목록에만
        assertEquals(listOf(true, false, true), evs.map { it.loud })
        assertEquals("일어났어요", evs[0].button)
    }

    @Test fun `울린 시각 뒤에는 그다음 알람`() {
        val ev = small().eventsAfter(LocalDateTime.parse("2026-12-28T07:00")).single()
        assertEquals("체중", ev.title)
    }

    @Test fun `공휴일과 쉬는 날에는 출근 알람이 없다`() {
        val s = small()
        assertEquals(emptyList<String>(), s.names("2027-01-01"))
        assertEquals("새해 첫날", s.holiday(LocalDate.parse("2027-01-01")))
        val off = setOf(LocalDate.parse("2026-12-29"))
        assertEquals(emptyList<String>(), s.names("2026-12-29", off))
        val next = s.eventsAfter(LocalDateTime.parse("2026-12-28T12:00"), off).single()
        assertEquals(LocalDateTime.parse("2026-12-30T07:00"), next.at)
        assertTrue(s.worksOn(LocalDate.parse("2026-12-29")))
        assertTrue(!s.worksOn(LocalDate.parse("2027-01-01")))
        assertTrue(!s.worksOn(LocalDate.parse("2026-12-26")))
    }

    @Test fun `하루만 있는 일정, 빠지는 날, 같은 시각 합치기`() {
        val s = small(""", { "name": "면접", "on": "2027-01-20", "start": "14:00", "end": "15:00", "ring": "loud" },
            { "name": "일본어", "note": "단어", "days": "토", "start": "11:00", "end": "12:00", "skip": ["2027-01-02"] }""")
        assertEquals(listOf("14:00 면접"), s.names("2027-01-20")) // until 뒤여도
        assertEquals(LocalDateTime.parse("2027-01-20T14:00"), s.eventsAfter(LocalDateTime.parse("2027-01-10T12:00")).single().at)
        assertEquals("영어, 일본어", s.eventsAfter(LocalDateTime.parse("2026-12-26T00:00")).single().title)
        assertEquals(listOf("11:00 영어"), s.names("2027-01-02"))
    }

    @Test fun `방금 지나간 알람은 다시 걸고, 울린 알람과 한참 지난 알람은 안 건다`() {
        fun next(last: String, now: String) =
            small().eventsAfter(ringFrom(LocalDateTime.parse(last), LocalDateTime.parse(now))).single().at.toString()
        assertEquals("2026-12-28T07:00", next("2026-12-26T11:00", "2026-12-28T07:00:00.004")) // 막 걸리는 순간에 앱을 열어도
        assertEquals("2026-12-28T07:05", next("2026-12-28T07:00", "2026-12-28T07:00:00.004"))
        assertEquals("2026-12-29T07:00", next("2026-12-26T11:00", "2026-12-28T09:00"))
        val ev = AlarmEvent(LocalDateTime.parse("2026-12-28T07:00"), "기상")
        assertTrue(!ev.isLate(LocalDateTime.parse("2026-12-28T07:20")))
        assertTrue(ev.isLate(LocalDateTime.parse("2026-12-28T20:00")))
    }

    @Test fun `끈 알람은 안 울리고 목록에는 남는다`() {
        val s = small()
        val mon = LocalDate.parse("2026-12-28")
        val wake = s.alarms(mon).single { it.name == "기상" }
        assertEquals("기상|12345", wake.key)
        assertEquals("2026-12-28T07:05", s.eventsAfter(LocalDateTime.parse("2026-12-28T06:00"), switches = Switches(muted = setOf(wake.key))).single().at.toString())
        assertTrue(wake in s.itemsOn(mon))
        assertTrue(s.eventsAfter(LocalDateTime.parse("2026-12-26T00:00"), switches = Switches(muted = s.keys(mon))).isEmpty())
        assertTrue(s.eventsAfter(LocalDateTime.parse("2026-12-26T00:00"), switches = Switches(offUntil = LocalDateTime.parse("2030-01-01T18:00"))).isEmpty())
    }

    @Test fun `원래 안 울리는 일정도 켜면 한 번 알려 준다`() {
        val s = small()
        val mon = LocalDate.parse("2026-12-28")
        val now = LocalDateTime.parse("2026-12-28T08:00")
        val job = s.itemsOn(mon).single { it.name == "알바" }
        assertTrue(!Switches().on(job, now))
        assertTrue(job !in s.alarms(mon))
        val on = Switches().flip(job, now)
        val ev = s.eventsAfter(now, switches = on).single()
        assertEquals("2026-12-28T09:00 알바 false", "${ev.at} ${ev.title} ${ev.loud}")
        assertTrue(job in s.alarms(mon, on.extra))
        val off = on.flip(job, now) // 다시 끄면 안 울리지만 알람 목록에는 남아요
        assertTrue(!off.on(job, now) && job in s.alarms(mon, off.extra))
    }

    @Test fun `누르면 바로 여는 것`() {
        val s = small(""", { "name": "일본어", "days": "월", "start": "18:10", "end": "19:20", "ring": "none", "open": "강의", "link": "https://example.com/", "apps": ["a.b", "c.d"] }""")
        val it = s.live(LocalDateTime.parse("2026-12-28T18:30"))!!
        assertEquals("강의 https://example.com/ [a.b, c.d]", "${it.opens} ${it.link} ${it.apps}")
        assertEquals(it, s.find(it.key))
        assertNull(s.find(""))
        assertNull(s.live(LocalDateTime.parse("2026-12-28T19:20")))
        val bell = s.eventsAfter(LocalDateTime.parse("2026-12-28T12:00"), switches = Switches(extra = setOf(it.key))).single()
        assertEquals(it.key, bell.key) // 알림을 누르면 이 일정의 것이 열려요
        assertEquals("" to emptyList<String>(), s.itemsOn(LocalDate.parse("2026-12-28")).first().run { opens to apps })
    }

    @Test fun `첫 화면에 늘 있는 바로 여는 단추`() {
        fun quick(text: String) = Schedule.parse("""{ "from": "2026-12-26", "until": "2027-01-10", "quick": $text,
            "items": [{ "name": "헬스장", "days": "월", "start": "19:30", "end": "20:40", "ring": "none" }] }""").quick.map { (name, item) -> "$name ${item.name}" }
        assertEquals(listOf("운동 헬스장"), quick("""[{ "name": "운동", "item": "헬스장" }, { "name": "수영", "item": "수영장" }, 3]""")) // 잘못 적힌 것만 빠져요
        assertEquals(emptyList<String>(), quick("\"운동\""))
        assertTrue(small().quick.isEmpty())
        // 진짜 시간표: 단추마다 열 것이 있고, 시각을 바꿔도 남아 있어요
        assertEquals(JSONObject(File("../../data/schedule.json").readText()).getJSONArray("quick").length(), real.quick.size)
        for ((name, item) in real.quick) assertTrue(name, item.opens.isNotEmpty() && (item.link.isNotEmpty() || item.apps.isNotEmpty()))
        assertEquals("운동 루틴", real.quick.first().let { (name, item) -> "$name ${item.opens}" })
        assertEquals(real.quick, real.with(emptyMap()).quick)
    }

    @Test fun `전날 밤 일정은 다음 날 출근할 때만`() {
        val s = small(""", { "name": "점심 싸기", "days": "일월화수목", "start": "22:00", "end": "22:10", "eve": true }""")
        fun has(d: String, vararg off: String) = s.itemsOn(LocalDate.parse(d), off.map { LocalDate.parse(it) }.toSet()).any { it.name == "점심 싸기" }
        assertTrue(has("2026-12-28"))
        assertTrue(!has("2026-12-31")) // 다음 날이 새해 첫날
        assertTrue(!has("2026-12-28", "2026-12-29")) // 다음 날을 쉬기로 함
        assertTrue(has("2026-12-29", "2026-12-29")) // 오늘은 쉬어도 내일은 출근
    }

    @Test fun `켜고 끄는 목록에 모든 알람이 한 줄씩 있다`() {
        val from = LocalDate.parse("2026-12-28")
        val all = real.alarms(from)
        assertEquals(all.size, all.map { it.key }.toSet().size)
        assertTrue(all.all { it.group in listOf("평일", "토요일", "일요일", "주말", "하루만") })
        assertTrue(real.eventsAfter(from.atStartOfDay(), limit = 100_000, switches = Switches(muted = real.keys(from))).isEmpty())
    }

    @Test fun `통째로 끄면 저녁 6시에 저절로 켜진다`() {
        val s = small()
        val mon = LocalDate.parse("2026-12-28")
        val all = s.keys(mon)
        val (wake, weight, english) = s.alarms(mon)
        val noon = LocalDateTime.parse("2026-12-28T12:50")
        val dusk = LocalDateTime.parse("2026-12-28T18:00")
        fun Switches.rings(at: LocalDateTime) = s.alarms(mon).filter { on(it, at) }
        assertEquals(dusk, evening(noon))
        assertEquals(dusk.plusDays(1), evening(dusk))

        val one = Switches().flip(weight, noon)
        assertEquals(listOf(wake, english), one.rings(noon))
        assertTrue(!one.isOff(all, noon))
        val off = one.flipAll(all, noon)
        assertTrue(off.isOff(all, noon) && off.rings(noon).isEmpty())
        assertTrue(!off.isOff(all, dusk))
        assertEquals(listOf(wake, english), off.rings(dusk)) // 하나씩 꺼 둔 것은 그대로 꺼져 있어요
        assertEquals("2026-12-29T07:00", s.eventsAfter(noon, switches = off).single().at.toString())
        assertEquals(one, off.flipAll(all, noon)) // 기다리지 않고 바로 켜기

        // 꺼 둔 동안 하나를 켜면 그것만 먼저 켜지고, 나머지는 저녁에. 켰다가 다시 꺼도 저녁에는 켜져요
        val only = off.flip(wake, noon)
        assertEquals(listOf(wake), only.rings(noon))
        assertTrue(only.isOff(all, noon))
        assertEquals(listOf(wake, english), only.rings(dusk))
        assertEquals(off, only.flip(wake, noon))
        val job = s.itemsOn(mon).single { it.name == "알바" } // 원래 안 울리는 일정은 켰다가 끄면 저녁에도 안 울려요
        val twice = off.flip(job, noon).also { assertTrue(it.on(job, noon) && it.on(job, dusk)) }.flip(job, noon)
        assertTrue(!twice.on(job, noon) && !twice.on(job, dusk))
        assertTrue(!s.alarms(mon).fold(Switches().flipAll(all, noon)) { now, it -> now.flip(it, noon) }.isOff(all, noon)) // 하나씩 다 켜면 켜진 거예요

        val none = s.alarms(mon).fold(Switches()) { now, it -> now.flip(it, noon) } // 하나씩 다 꺼도 꺼진 거예요
        assertTrue(none.isOff(all, noon) && none.isOff(all, dusk))
        assertEquals(Switches(), none.flipAll(all, noon))
        assertTrue(!off.isOff(emptySet(), noon)) // 시간표가 끝나서 남은 알람이 없을 때
    }

    @Test fun `꺼 둔 동안 적는 말`() {
        val day = LocalDate.parse("2026-12-29")
        val s = small(LUNCH).with(mapOf(day to 12 * 60 + 30))
        val all = s.keys(day)
        fun note(t: String, sw: Switches = Switches().flipAll(all, LocalDateTime.parse(t))) =
            s.offNote(LocalDateTime.parse(t), emptySet(), sw).run { "$first / $second" }
        assertEquals("알람을 모두 꺼 뒀어요 / 18:00에 저절로 켜져요", note("2026-12-29T11:00"))
        assertEquals("알람을 모두 꺼 뒀어요 / 07:00 기상도 안 울려요\n18:00에 저절로 켜져요", note("2026-12-29T06:50"))
        assertEquals("알람을 모두 꺼 뒀어요 / 내일 07:00 기상도 안 울려요\n내일 18:00에 저절로 켜져요", note("2026-12-28T19:00"))
        assertEquals("알람을 모두 꺼 뒀어요 / 내일 18:00에 저절로 켜져요", note("2026-12-31T19:00")) // 내일은 새해 첫날
        assertEquals("알람을 모두 꺼 뒀어요 / 켤 때까지 안 울려요", note("2026-12-29T11:00", Switches(muted = all)))

        val lunch = Switches(offUntil = LocalDateTime.parse("2026-12-29T18:00"), kept = setOf("점심|12345"))
        assertEquals("점심 진동만 켜 뒀어요 / 나머지는 18:00에 저절로 켜져요", note("2026-12-29T11:10", lunch))
        assertEquals("알람을 모두 꺼 뒀어요 / 18:00에 저절로 켜져요", note("2026-12-29T13:30", lunch)) // 점심이 끝난 뒤
        val wake = Switches(offUntil = LocalDateTime.parse("2026-12-29T18:00"), kept = setOf("기상|12345"))
        assertEquals("기상만 켜 뒀어요 / 내일 07:05 체중도 안 울려요\n나머지는 내일 18:00에 저절로 켜져요", note("2026-12-28T22:30", wake))
    }

    @Test fun `지금 할 일과 다음 일정`() {
        val s = small(""", { "name": "점심", "days": "월", "start": "12:30", "end": "13:30", "ring": "none" }""")
        fun at(t: String) = s.nowAndNext(LocalDateTime.parse(t)).run { "$first / $second" }
        assertEquals("오늘은 07:00에 시작해요 / 첫 일정은 기상이에요", at("2026-12-28T00:30"))
        assertEquals("기상 시간이에요 / 다음은 07:05 체중", at("2026-12-28T07:00"))
        assertEquals("쉬는 시간이에요 / 다음은 09:00 알바", at("2026-12-28T08:00"))
        assertEquals("점심 시간이에요 / 내일 07:00 기상", at("2026-12-28T13:00"))
        assertEquals("알바 시간이에요 / 내일 07:00 기상", at("2026-12-28T17:59"))
        assertEquals("오늘 일정이 끝났어요 / 내일 07:00 기상", at("2026-12-28T18:00"))
        assertEquals("새해 첫날이에요 / 내일 11:00 영어", at("2027-01-01T09:00"))
        assertEquals("오늘은 쉬는 날이에요 / 내일 07:00 기상", at("2027-01-03T09:00"))
        assertEquals("오늘은 쉬는 날이에요 / 새 시간표가 필요해요", at("2027-01-11T09:00"))
        val off = setOf(LocalDate.parse("2026-12-29"))
        assertEquals("오늘 일정이 끝났어요" to "수요일 07:00 기상", s.nowAndNext(LocalDateTime.parse("2026-12-28T20:00"), off))
    }

    @Test fun `점심 시각은 11시부터 골라요`() {
        val s = small(LUNCH)
        val day = LocalDate.parse("2026-12-29")
        fun lunch(s: Schedule) = s.itemsOn(day).single { it.name == "점심" }
        fun at(t: String, s: Schedule) = s.nowAndNext(LocalDateTime.parse(t)).run { "$first / $second" }
        fun events(s: Schedule, sw: Switches = Switches()) = s.eventsAfter(LocalDateTime.parse("2026-12-29T10:00"), limit = 3, switches = sw)
            .map { "${hhmm(it.at)} ${it.title}" + (if (it.buzz) " 진동" else "") + (if (it.ask) " 묻기" else "") }

        // 고르기 전: 11시에 조용히 물어보기만 하고, 점심에는 아무것도 안 와요
        assertEquals("알바 시간이에요 / 다음은 점심, 11:30이나 12:30", at("2026-12-29T10:00", s))
        assertEquals("알바 시간이에요 / 내일 07:00 기상", at("2026-12-29T11:40", s)) // 점심인지 아직 몰라요
        assertEquals(listOf("11:00 오늘 점심은 몇 시예요? 묻기", "07:00 기상", "07:05 체중"), events(s))
        fun asking(t: String, s: Schedule) = s.toPick(LocalDateTime.parse(t))?.name
        assertEquals(listOf(null, "점심", "점심", null), listOf("10:59", "11:00", "13:24", "13:25").map { asking("2026-12-29T$it", s) })
        assertNull(asking("2027-01-01T11:30", s)) // 공휴일
        assertNull(s.toPick(LocalDateTime.parse("2026-12-29T11:30"), setOf(day))) // 쉬는 날

        // 고른 뒤: 시작할 때와 끝나기 5분 전에 진동
        val late = s.with(mapOf(day to 12 * 60 + 30))
        assertEquals("12:30 13:30", lunch(late).run { "${hhmm(start)} ${hhmm(end)}" })
        assertEquals("13:30까지", lunch(late).memo)
        assertEquals("아니면 12:30", lunch(s).memo)
        val buzz = listOf("12:30 점심 시간이에요 진동", "13:25 점심 5분 남았어요 진동")
        assertEquals(buzz + "07:00 기상", events(late))
        assertNull(asking("2026-12-29T11:10", late))
        assertEquals("알바 시간이에요 / 다음은 12:30 점심", at("2026-12-29T11:10", late))
        assertEquals("점심 시간이에요 / 내일 07:00 기상", at("2026-12-29T13:00", late))
        assertEquals("점심", asking("2026-12-30T11:10", late)) // 다음 날은 다시 물어봐요
        assertEquals("12:00 13:00", lunch(s.with(mapOf(day to 12 * 60))).run { "${hhmm(start)} ${hhmm(end)}" }) // 둘 다 아닌 시각도 골라요

        // 진동을 끄면 물어보지도 않고, 소리 나는 알람만 「다음 알람」에 나와요
        assertEquals("점심|12345", lunch(s).key)
        val ten = LocalDateTime.parse("2026-12-29T10:00")
        val off = Switches().flip(lunch(s), ten)
        assertEquals(listOf("07:00 기상"), events(late, off).take(1))
        assertEquals(listOf("07:00 기상"), events(s, off).take(1))

        // 다 꺼 둬도 물어보는 건 와요. 진동은 점심을 켜 뒀을 때만
        val all = Switches().flipAll(s.keys(day), ten)
        assertEquals(listOf("11:00 오늘 점심은 몇 시예요? 묻기", "07:00 기상"), events(s, all).take(2))
        assertEquals(listOf("07:00 기상"), events(late, all).take(1))
        assertEquals(buzz + "07:00 기상", events(late, all.flip(lunch(s), ten)))
        assertEquals("기상", late.nextRing(LocalDateTime.parse("2026-12-29T11:30"), emptySet(), Switches())?.title)
    }

    @Test fun `앱에서 시작 시각 바꾸기`() {
        val s = small()
        val tue = LocalDate.parse("2026-12-29")
        val wake = s.itemsOn(tue).single { it.name == "기상" }
        fun rings(s: Schedule, n: Int = 3) = s.eventsAfter(LocalDateTime.parse("2026-12-28T20:00"), limit = n, switches = Switches(muted = setOf("체중|12345"))).map { it.at.toString() }

        // 내일만: 그날만 옮기고, 끝나는 시각도 같이 옮겨요
        val once = s.with(emptyMap(), listOf(Move(wake.key, tue, 7 * 60, 8 * 60)))
        assertEquals(listOf("2026-12-29T08:00", "2026-12-30T07:00", "2026-12-31T07:00"), rings(once))
        assertEquals("08:00 08:05 07:00", once.itemsOn(tue).single { it.name == "기상" }.run { "${hhmm(start)} ${hhmm(end)} ${hhmm(base)}" })
        assertEquals("오늘 일정이 끝났어요" to "내일 07:05 체중", once.nowAndNext(LocalDateTime.parse("2026-12-28T20:00")))
        assertEquals(listOf(7 * 60, 7 * 60 + 5), once.alarms(tue).take(2).map { it.start }) // 알람 목록은 평소 시각

        // 앞으로 계속. 그중 하루만 또 바꿀 수도 있어요
        val always = Move(wake.key, null, 7 * 60, 6 * 60 + 30)
        assertEquals(listOf("2026-12-29T06:30", "2026-12-30T06:30"), rings(s.with(emptyMap(), listOf(always)), 2))
        assertEquals(listOf("2026-12-29T08:00", "2026-12-30T06:30"), rings(s.with(emptyMap(), listOf(always, Move(wake.key, tue, 7 * 60, 8 * 60))), 2))
        assertEquals(6 * 60 + 30, s.with(emptyMap(), listOf(always)).alarms(tue).first().start)
        assertEquals(wake.key, s.with(emptyMap(), listOf(always)).alarms(tue).first().key) // 꺼 둔 건 그대로 꺼져 있게

        // 시간표 파일에서 원래 시각이 바뀌면 파일을 따라요
        assertEquals(listOf("2026-12-29T07:00"), rings(s.with(emptyMap(), listOf(always.copy(from = 9 * 60))), 1))
    }

    @Test fun `위젯이 다시 그려지는 때`() {
        val s = small(LUNCH)
        fun next(t: String, s: Schedule) = s.nextChange(LocalDateTime.parse(t)).toString()
        assertEquals("2026-12-29T07:00", next("2026-12-29T00:00", s))
        assertEquals("2026-12-29T07:05", next("2026-12-29T07:00", s))
        assertEquals("2026-12-29T11:00", next("2026-12-29T09:00", s)) // 점심을 묻기 시작할 때
        assertEquals("2026-12-29T13:25", next("2026-12-29T12:30", s)) // 그만 물을 때
        assertEquals("2026-12-29T18:00", next("2026-12-29T13:30", s))
        assertEquals("2026-12-30T00:00", next("2026-12-29T18:00", s))
        val picked = s.with(mapOf(LocalDate.parse("2026-12-29") to 12 * 60 + 30))
        assertEquals("2026-12-29T12:30", next("2026-12-29T11:05", picked))
        assertEquals("2026-12-29T13:30", next("2026-12-29T12:30", picked))
        assertEquals(listOf("점심"), picked.later(LocalDateTime.parse("2026-12-29T11:05")).map { it.name })
        assertEquals(emptyList<String>(), picked.later(LocalDateTime.parse("2026-12-29T12:30")).map { it.name })
        val lunch = s.itemsOn(LocalDate.parse("2026-12-29")).single { it.name == "점심" }
        assertEquals("2026-12-29", s.nextDay(lunch, LocalDateTime.parse("2026-12-29T09:00")).toString())
        assertEquals("2026-12-30", s.nextDay(lunch, LocalDateTime.parse("2026-12-29T20:00")).toString())
    }

    @Test fun `요일 글자`() {
        fun text(days: String) = small(""", { "name": "x", "days": "$days", "start": "20:00", "end": "21:00" }""")
            .alarms(LocalDate.parse("2026-12-28")).single { it.name == "x" }.let { it.group to it.dayText }
        assertEquals("평일" to "", text("월화수목금"))
        assertEquals("평일" to "월·수·금", text("월수금"))
        assertEquals("평일" to "화요일", text("화"))
        assertEquals("평일" to "일~목", text("일월화수목"))
        assertEquals("토요일" to "", text("토"))
        assertEquals("주말" to "", text("토일"))
    }

    @Test fun `끝난 뒤에는 알람이 없다`() {
        val s = small()
        assertTrue(s.eventsAfter(LocalDateTime.parse("2027-01-11T00:00")).isEmpty())
        assertNull(s.holiday(LocalDate.parse("2027-01-11")))
    }

    @Test fun `깨진 시간표는 받아들이지 않는다`() {
        val ok = """{ "from": "2026-12-26", "until": "2027-01-10", "items": [ITEM] }"""
        for (bad in listOf(
            "", """{ "name": "x", "days": "월", "start": "7시", "end": "08:00" }""",
            """{ "name": "x", "days": "Mon", "start": "07:00", "end": "08:00" }""",
            """{ "name": "x", "start": "07:00", "end": "08:00" }""",
            """{ "name": "x", "days": "월", "start": "07:00", "end": "08:00", "ring": "크게" }""",
        )) assertThrows(bad, Exception::class.java) { Schedule.parse(ok.replace("ITEM", bad)) }
        assertThrows(Exception::class.java) { Schedule.parse("<html>404</html>") }
    }

    @Test fun `진짜 시간표의 모든 일정에 색과 아이콘이 있다`() {
        val o = JSONObject(File("../../data/schedule.json").readText())
        val list = o.getJSONArray("items")
        for (i in 0 until list.length()) list.getJSONObject(i).let {
            assertTrue("$it", Regex("#[0-9a-f]{6}").matches(o.getJSONObject("colors").optString(it.optString("color"))))
            assertTrue("$it", Icons.has(it.optString("icon")))
        }
    }

    @Test fun `색이 없거나 잘못돼도 시간표는 읽는다`() {
        assertEquals(SKY, small().itemsOn(LocalDate.parse("2026-12-26")).single().color)
        fun one(colors: String) = Schedule.parse("""{ "from": "2026-12-26", "until": "2027-01-10", "colors": $colors,
            "items": [{ "name": "x", "color": "파랑", "days": "토", "start": "07:00", "end": "08:00", "ring": "loud" }] }""")
        val sat = LocalDate.parse("2026-12-26")
        assertEquals(0xFF2B5FD0.toInt(), one("""{ "파랑": "#2b5fd0" }""").itemsOn(sat).single().color)
        assertEquals(0xFF2B5FD0.toInt(), one("""{ "파랑": "#2b5fd0" }""").eventsAfter(sat.atStartOfDay()).single().color)
        assertEquals(SKY, one("""{ "파랑": "blue!!!" }""").itemsOn(sat).single().color)
        assertEquals(SKY, one("{}").itemsOn(sat).single().color)
    }

    @Test fun `이름 아래에 적는 말`() {
        fun memo(extra: String) = small(""", { "name": "x", "days": "월", "start": "20:00", "end": "21:00" $extra }""")
            .itemsOn(LocalDate.parse("2026-12-28")).single { it.name == "x" }.memo
        assertEquals("", memo(""))
        assertEquals("30분", memo(""", "note": "30분", "ring": "loud" """))
        assertEquals("끌 때까지 울려요", memo(""", "ring": "loud" """))
        assertEquals("21:00까지", memo(""", "ring": "none" """))
        assertEquals(listOf("새해 첫날이에요", "설 연휴예요"), listOf("새해 첫날", "설 연휴").map(::isA))
    }

    @Test fun `남은 시간과 글자색`() {
        assertEquals(listOf("5분 뒤", "1시간 뒤", "7시간 32분 뒤", "1일 뒤", "2일 3시간 뒤"), listOf(5L, 60, 452, 1450, 3065).map { remaining(it) })
        assertEquals(INK, inkOn(DAWN))
        assertEquals(WHITE, inkOn(0xFF2B5FD0.toInt()))
    }

    @Test fun `지금 시간표가 정한 대로인지`() {
        if (!real.updated.startsWith("2027-01-02")) return // 시간표를 바꾸면 이 검사는 건너뛰어요
        fun all(d: String) = real.itemsOn(LocalDate.parse(d))
        fun rings(d: String) = all(d).filter { it.ring != Ring.NONE }.map { "${hhmm(it.start)} ${it.name}" + if (it.ring == Ring.BUZZ) " 진동" else "" }
        var d = LocalDate.parse("2026-12-28")
        while (d <= real.until) {
            val s = d.toString()
            for (night in listOf("점심 싸기", "잘 준비")) assertEquals("$s $night", real.worksOn(d.plusDays(1)), all(s).any { it.name == night }) // 다음 날 출근할 때만
            // 기상과 출근만 울리고, 점심은 시각을 고르면 진동만, 나머지는 일정으로만
            assertEquals(s, when {
                real.worksOn(d) -> listOf("07:00 기상", "07:30 출근 출발", "11:30 점심 진동")
                d.dayOfWeek == DayOfWeek.SUNDAY -> listOf("10:00 기상")
                else -> emptyList<String>()
            }, rings(s))
            d = d.plusDays(1)
        }
        assertEquals(13, all("2026-12-30").count { it.name != "점심 싸기" })

        // 누르면 바로 열리는 것
        val week = listOf("2027-01-04", "2027-01-09", "2027-01-10").flatMap(::all)
        fun item(name: String) = week.first { it.name == name }
        assertEquals("NHK 일본어 강의", item("일본어").opens)
        for (name in listOf("헬스장", "달리기 5km"))
            assertEquals("루틴 https://korassaultrifle.github.io/routine/", "${item(name).opens} ${item(name).link}")
        assertTrue(item("말씀 통독").apps.size > 3)
        assertTrue(item("체중 재기").link.endsWith(WEIGHT))
    }
}
