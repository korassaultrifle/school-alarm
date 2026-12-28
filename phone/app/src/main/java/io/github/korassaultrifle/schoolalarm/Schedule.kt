package io.github.korassaultrifle.schoolalarm

import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.max
import kotlin.math.pow

/** LOUD = 끌 때까지 울림, SOFT = 알림 한 번, NONE = 목록에만 보임 */
enum class Ring { LOUD, SOFT, NONE }

data class Item(
    val name: String,
    val note: String,
    val start: Int, // 0시부터 분
    val end: Int,
    val ring: Ring,
    val work: Boolean, // 출근하는 날에만. 공휴일과 쉬는 날엔 빠져요
    val eve: Boolean, // 다음 날 출근할 때만
    val button: String,
    val link: String,
    val days: Set<DayOfWeek>,
    val on: LocalDate?, // 하루만 있는 일정
    val from: LocalDate,
    val until: LocalDate,
    val skip: Set<LocalDate>,
    val color: Int,
) {
    fun fallsOn(d: LocalDate): Boolean = when {
        d in skip -> false
        on != null -> d == on
        else -> d.dayOfWeek in days && d >= from && d <= until
    }

    /** 이 알람을 껐다고 기억할 때 쓰는 이름표. 시각이나 색을 바꿔도 꺼진 채로 있어요 */
    val key: String get() = "$name|" + (on ?: days.sorted().joinToString("") { "${it.value}" })

    /** 켜고 끄는 화면에서 어느 묶음에 넣을지 */
    val group: String get() = when {
        on != null -> "하루만"
        days.any { it <= DayOfWeek.FRIDAY } -> "평일"
        days.size == 2 -> "주말"
        DayOfWeek.SATURDAY in days -> "토요일"
        else -> "일요일"
    }

    /** "월·수·금", "일~목"처럼. 묶음 이름만으로 알 수 있으면 비워요 */
    val dayText: String get() {
        if (on != null) return "${on.monthValue}월 ${on.dayOfMonth}일"
        val at = days.map { it.value % 7 }.sorted() // 일요일이 0
        return when {
            group != "평일" || at == listOf(1, 2, 3, 4, 5) -> ""
            at.size == 1 -> "${WEEK[at[0]]}요일"
            at.size > 2 && at.last() - at.first() == at.size - 1 -> "${WEEK[at.first()]}~${WEEK[at.last()]}"
            else -> at.joinToString("·") { "${WEEK[it]}" }
        }
    }

    private companion object {
        const val WEEK = "일월화수목금토"
    }
}

data class AlarmEvent(
    val at: LocalDateTime,
    val title: String,
    val note: String = "",
    val loud: Boolean = false,
    val button: String = "끄기",
    val link: String = "",
    val color: Int = DAWN,
)

/** 켜고 끈 상태. 통째로 꺼도 하나씩 꺼 둔 것은 그대로 기억해요. all은 시간표에 있는 알람 전부의 이름표 */
data class Switches(val allOff: Boolean = false, val muted: Set<String> = emptySet()) {
    /** 지금 안 울리는 알람들 */
    fun silent(all: Set<String>): Set<String> = if (allOff) all else muted

    /** 하나씩 꺼서 남은 게 없어도 꺼진 거예요 */
    fun isOff(all: Set<String>): Boolean = all.isNotEmpty() && (allOff || muted.containsAll(all))

    /** 통째로 켜고 끄기. 하나씩 다 꺼 둔 상태에서 켜면 다 켜요 */
    fun flipAll(all: Set<String>): Switches = when {
        !isOff(all) -> copy(allOff = true)
        muted.containsAll(all) -> Switches()
        else -> copy(allOff = false)
    }

    /** 하나만 켜고 끄기. 통째로 꺼 둔 동안 하나를 켜면 그것만 켜져요 */
    fun flip(key: String, all: Set<String>): Switches {
        val quiet = silent(all)
        return Switches(muted = if (key in quiet) quiet - key else quiet + key)
    }
}

const val DAWN = 0xFFF8CF9C.toInt()
const val SKY = 0xFFDBE8F0.toInt()
private const val INK = 0xFF151515.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()

/** 띠 위의 글자색. 흰 글자가 잘 읽히면 흰색, 아니면 검정 */
fun inkOn(color: Int): Int {
    fun part(shift: Int): Double {
        val v = (color shr shift and 0xFF) / 255.0
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }
    val light = 0.2126 * part(16) + 0.7152 * part(8) + 0.0722 * part(0)
    return if (1.05 / (light + 0.05) >= 4.5) WHITE else INK
}

/** 띠 하나와 그 안에 겹치는 일정 (알바 안의 점심) */
class Band(val item: Item, val inner: List<Item> = emptyList())

/** 겹치는 일정은 먼저 시작한 일정 안에 넣어요 */
fun nest(items: List<Item>): List<Band> {
    val out = ArrayList<Band>()
    for (one in items) {
        val last = out.lastOrNull()
        if (last != null && last.item.end > one.start) out[out.lastIndex] = Band(last.item, last.inner + one)
        else out += Band(one)
    }
    return out
}

/** 하루를 작게 줄인 띠의 한 줄. 맨 위가 0, 맨 아래가 1 */
class Stripe(val color: Int, val top: Float, val bottom: Float)

/** "7시간 32분 뒤". 하루가 넘으면 분은 빼요 */
fun remaining(minutes: Long): String {
    val h = minutes / 60 % 24
    val parts = if (minutes >= 1440) listOf(minutes / 1440 to "일", h to "시간") else listOf(h to "시간", minutes % 60 to "분")
    return parts.filter { it.first > 0 }.joinToString(" ") { "${it.first}${it.second}" } + " 뒤"
}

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
        val tomorrow = d.plusDays(1)
        val worksTomorrow = tomorrow !in daysOff && worksOn(tomorrow)
        return items.filter { it.fallsOn(d) && !(off && it.work) && (worksTomorrow || !it.eve) }.sortedBy { it.start }
    }

    /** 하루를 작게 줄인 띠. 5분짜리도 색이 보이게 조금 두껍게 하고, 가려지지 않게 아래로 밀어요 */
    fun stripes(d: LocalDate, daysOff: Set<LocalDate> = emptySet()): List<Stripe> {
        val from = items.minOf { it.start }
        val to = items.maxOf { it.end }
        fun at(minute: Int) = (minute - from) / (to - from).toFloat()
        var below = 0f
        return nest(itemsOn(d, daysOff)).flatMap { band ->
            val top = max(at(band.item.start), below).coerceAtMost(1 - THIN)
            below = max(top + THIN, at(band.item.end))
            listOf(Stripe(band.item.color, top, below)) +
                band.inner.map { Stripe(it.color, at(it.start), max(at(it.start) + THIN, at(it.end))) }
        }
    }

    /** 켜고 끌 수 있는 알람들. 이미 끝난 일정은 빼요 */
    fun alarms(today: LocalDate): List<Item> = items
        .filter { it.ring != Ring.NONE && (it.on ?: it.until) >= today }
        .distinctBy { it.key }
        .sortedBy { it.start }

    fun keys(today: LocalDate): Set<String> = alarms(today).map { it.key }.toSet()

    /** now 뒤에 울릴 것들을 가까운 순서로. muted는 꺼 둔 알람의 이름표 */
    fun eventsAfter(now: LocalDateTime, daysOff: Set<LocalDate> = emptySet(), limit: Int = 1, muted: Set<String> = emptySet()): List<AlarmEvent> =
        generateSequence(now.toLocalDate()) { it.plusDays(1) }
            .takeWhile { it <= lastDay }
            .flatMap { eventsOn(it, daysOff, muted).asSequence() }
            .filter { it.at > now }
            .take(limit)
            .toList()

    /** 같은 시각에 시작하는 일정은 알람 하나로 합쳐요 */
    private fun eventsOn(d: LocalDate, daysOff: Set<LocalDate>, muted: Set<String>): List<AlarmEvent> =
        itemsOn(d, daysOff).filter { it.ring != Ring.NONE && it.key !in muted }.groupBy { it.start }.map { (minute, same) ->
            val main = same.firstOrNull { it.ring == Ring.LOUD } ?: same.first()
            AlarmEvent(
                at = d.atStartOfDay().plusMinutes(minute.toLong()),
                title = same.joinToString(", ") { it.name },
                note = same.map { it.note }.filter { it.isNotEmpty() }.joinToString(", "),
                loud = main.ring == Ring.LOUD,
                button = main.button,
                link = main.link,
                color = main.color,
            )
        }

    companion object {
        private const val KO = "월화수목금토일"
        private const val THIN = 0.026f

        /** 내용이 잘못되면 예외. 부르는 쪽에서 쓰던 시간표를 그대로 써요 */
        fun parse(text: String): Schedule {
            val o = JSONObject(text)
            val from = LocalDate.parse(o.getString("from"))
            val until = LocalDate.parse(o.getString("until"))
            val holidays = HashMap<LocalDate, String>()
            o.optJSONObject("holidays")?.let { h -> h.keys().forEach { holidays[LocalDate.parse(it)] = h.getString(it) } }
            val colors = o.optJSONObject("colors")
            val list = o.getJSONArray("items")
            val items = List(list.length()) { item(list.getJSONObject(it), from, until, colors) }
            require(items.isNotEmpty()) { "일정이 비어 있어요" }
            return Schedule(o.optString("updated"), until, holidays, items)
        }

        private fun item(o: JSONObject, from: LocalDate, until: LocalDate, colors: JSONObject?): Item {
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
                eve = o.optBoolean("eve"),
                button = o.optString("button", "끄기"),
                link = o.optString("link"),
                days = days,
                on = on,
                from = date(o, "from") ?: from,
                until = date(o, "until") ?: until,
                skip = if (skip == null) emptySet() else List(skip.length()) { LocalDate.parse(skip.getString(it)) }.toSet(),
                color = color(colors?.optString(o.optString("color")).orEmpty()),
            )
        }

        /** 색이 잘못 적혀 있어도 알람은 울려야 하니 기본색으로 */
        private fun color(hex: String): Int =
            if (hex.length == 7) hex.drop(1).toIntOrNull(16)?.let { it or 0xFF000000.toInt() } ?: SKY else SKY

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
