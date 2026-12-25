package io.github.korassaultrifle.schoolalarm

import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/** LOUD = 끌 때까지 울림, SOFT = 알림 한 번, NONE = 목록에만 보임 */
enum class Ring { LOUD, SOFT, NONE }

data class Item(
    val name: String,
    val note: String,
    val start: Int, // 0시부터 분
    val end: Int,
    val ring: Ring,
    val work: Boolean, // 출근하는 날에만. 공휴일과 쉬는 날엔 빠져요
    val button: String,
    val link: String,
    val days: Set<DayOfWeek>,
    val on: LocalDate?, // 하루만 있는 일정
    val from: LocalDate,
    val until: LocalDate,
    val skip: Set<LocalDate>,
) {
    fun fallsOn(d: LocalDate): Boolean = when {
        d in skip -> false
        on != null -> d == on
        else -> d.dayOfWeek in days && d >= from && d <= until
    }
}

data class AlarmEvent(
    val at: LocalDateTime,
    val title: String,
    val note: String = "",
    val loud: Boolean = false,
    val button: String = "끄기",
    val link: String = "",
)

/** 울릴 때를 한참 놓친 알람. 시계를 크게 바꾸면 지난 알람이 한꺼번에 와요 */
fun AlarmEvent.isLate(now: LocalDateTime): Boolean = at < now.minusMinutes(30)

/** 어느 시각 뒤부터 알람을 걸지. 5분 안에 지나갔는데 아직 안 울린 알람도 넣어서 바로 울리게 해요 */
fun ringFrom(lastRung: LocalDateTime, now: LocalDateTime): LocalDateTime = maxOf(lastRung, now.minusMinutes(5))

/** data/schedule.json 하나를 웹앱, 폰 앱, 캘린더 파일이 같이 써요 */
class Schedule(
    val updated: String,
    val until: LocalDate,
    private val holidays: Map<LocalDate, String>,
    private val items: List<Item>,
) {
    private val lastDay: LocalDate = items.fold(until) { a, it ->
        val b = it.on ?: it.until
        if (b > a) b else a
    }

    fun holiday(d: LocalDate): String? = holidays[d]

    /** 원래 출근하는 날인지 (쉬는 날로 바꿀 수 있는 날) */
    fun worksOn(d: LocalDate): Boolean = d !in holidays && items.any { it.work && it.fallsOn(d) }

    fun itemsOn(d: LocalDate, daysOff: Set<LocalDate> = emptySet()): List<Item> {
        val off = d in holidays || d in daysOff
        return items.filter { it.fallsOn(d) && !(off && it.work) }.sortedBy { it.start }
    }

    /** now 뒤에 울릴 것들을 가까운 순서로 */
    fun eventsAfter(now: LocalDateTime, daysOff: Set<LocalDate> = emptySet(), limit: Int = 1): List<AlarmEvent> =
        generateSequence(now.toLocalDate()) { it.plusDays(1) }
            .takeWhile { it <= lastDay }
            .flatMap { eventsOn(it, daysOff).asSequence() }
            .filter { it.at > now }
            .take(limit)
            .toList()

    /** 같은 시각에 시작하는 일정은 알람 하나로 합쳐요 */
    private fun eventsOn(d: LocalDate, daysOff: Set<LocalDate>): List<AlarmEvent> =
        itemsOn(d, daysOff).filter { it.ring != Ring.NONE }.groupBy { it.start }.map { (minute, same) ->
            val main = same.firstOrNull { it.ring == Ring.LOUD } ?: same.first()
            AlarmEvent(
                at = d.atStartOfDay().plusMinutes(minute.toLong()),
                title = same.joinToString(", ") { it.name },
                note = same.map { it.note }.filter { it.isNotEmpty() }.joinToString(", "),
                loud = main.ring == Ring.LOUD,
                button = main.button,
                link = main.link,
            )
        }

    companion object {
        private const val KO = "월화수목금토일"

        /** 내용이 잘못되면 예외. 부르는 쪽에서 쓰던 시간표를 그대로 써요 */
        fun parse(text: String): Schedule {
            val o = JSONObject(text)
            val from = LocalDate.parse(o.getString("from"))
            val until = LocalDate.parse(o.getString("until"))
            val holidays = HashMap<LocalDate, String>()
            o.optJSONObject("holidays")?.let { h -> h.keys().forEach { holidays[LocalDate.parse(it)] = h.getString(it) } }
            val list = o.getJSONArray("items")
            val items = List(list.length()) { item(list.getJSONObject(it), from, until) }
            require(items.isNotEmpty()) { "일정이 비어 있어요" }
            return Schedule(o.optString("updated"), until, holidays, items)
        }

        private fun item(o: JSONObject, from: LocalDate, until: LocalDate): Item {
            val on = date(o, "on")
            val days = o.optString("days").map { DayOfWeek.of(KO.indexOf(it) + 1) }.toSet()
            require(on != null || days.isNotEmpty()) { "요일이나 날짜가 없어요: $o" }
            val skip = o.optJSONArray("skip")
            return Item(
                name = o.getString("name"),
                note = o.optString("note"),
                start = minutes(o.getString("start")),
                end = minutes(o.getString("end")),
                ring = when (val r = o.optString("ring", "soft")) {
                    "loud" -> Ring.LOUD
                    "soft" -> Ring.SOFT
                    "none" -> Ring.NONE
                    else -> error("모르는 ring 값: $r")
                },
                work = o.optBoolean("work"),
                button = o.optString("button", "끄기"),
                link = o.optString("link"),
                days = days,
                on = on,
                from = date(o, "from") ?: from,
                until = date(o, "until") ?: until,
                skip = if (skip == null) emptySet() else List(skip.length()) { LocalDate.parse(skip.getString(it)) }.toSet(),
            )
        }

        private fun date(o: JSONObject, key: String): LocalDate? =
            o.optString(key).ifEmpty { null }?.let { LocalDate.parse(it) }

        private fun minutes(s: String): Int {
            val (h, m) = s.split(":").map { it.toInt() }
            require(h in 0..24 && m in 0..59) { "시각이 이상해요: $s" }
            return h * 60 + m
        }
    }
}

fun hhmm(minute: Int): String = "%02d:%02d".format(minute / 60 % 24, minute % 60)
fun hhmm(t: LocalDateTime): String = hhmm(t.hour * 60 + t.minute)
