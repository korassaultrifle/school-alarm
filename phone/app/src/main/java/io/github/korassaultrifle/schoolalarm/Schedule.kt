package io.github.korassaultrifle.schoolalarm

import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.pow

/** LOUD = 끌 때까지 울림, SOFT = 알림 한 번, NONE = 일정으로만. 켜면 알림 한 번. BUZZ = 시각을 고른 날에만 소리 없이 진동 */
enum class Ring { LOUD, SOFT, NONE, BUZZ }

/** 점심처럼 시각을 고르는 일정은 끝나기 몇 분 전에 한 번 더 진동이 오는지 */
const val SOON = 5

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
    val icon: String,
    val starts: List<Int> = emptyList(), // 그날그날 고르는 시작 시각들. 점심은 11:30이나 12:30
    val askFrom: Int = 0, // 언제부터 고를 수 있는지
    val chosen: Boolean = false, // 그날 시각을 골랐는지
    val base: Int = start, // 시간표 파일에 적힌 시작 시각
    val opens: String = "", // 누르면 바로 여는 것의 이름. "NHK 일본어 강의"
    val apps: List<String> = emptyList(), // 폰에 깔려 있으면 link보다 먼저 여는 앱들
) {
    /** 골라야 하는데 아직 안 고른 일정 */
    val undecided: Boolean get() = starts.isNotEmpty() && !chosen

    /** 끝나는 시각. 아직 안 골랐으면 가장 늦은 쪽으로 봐요 */
    val lastEnd: Int get() = if (undecided) starts.last() + end - start else end

    /** "11:30이나 12:30" */
    val startsText: String get() = starts.joinToString("이나 ", transform = ::hhmm)

    /** 시작 시각을 옮긴 일정. 걸리는 시간은 그대로예요 */
    fun movedTo(minute: Int): Item = copy(start = minute, end = minute + end - start)

    /** 시각을 고른 일정. 둘 다 아닌 시각도 돼요. "아니면 12:30" 같은 설명은 이제 필요 없어요 */
    fun at(minute: Int): Item = if (starts.isEmpty()) this else movedTo(minute).copy(note = "", chosen = true)

    /** 아직 안 골랐으면 조용히 물어보고, 골랐으면 시작할 때와 끝나기 조금 전에 진동 */
    fun buzzes(d: LocalDate): List<AlarmEvent> {
        fun event(minute: Int, title: String, note: String) =
            AlarmEvent(d.atStartOfDay().plusMinutes(minute.toLong()), title, note, color = color, icon = icon, buzz = !undecided, ask = undecided)
        if (undecided) return listOf(event(askFrom, askText, "고르면 끝나기 ${SOON}분 전에 진동으로 알려 줘요"))
        return listOf(
            event(start, "$name 시간이에요", "${hhmm(end - SOON)}에 한 번 더 진동이 와요"),
            event(end - SOON, "$name ${SOON}분 남았어요", "${hhmm(end)}까지예요"),
        )
    }

    /** "오늘 점심은 몇 시예요?" */
    val askText: String get() = "오늘 $name${if (endsClosed(name)) "은" else "는"} 몇 시예요?"

    fun fallsOn(d: LocalDate): Boolean = when {
        d in skip -> false
        on != null -> d == on
        else -> d.dayOfWeek in days && d >= from && d <= until
    }

    /** 그날 시작하는 때 */
    fun startsAt(d: LocalDate): LocalDateTime = d.atStartOfDay().plusMinutes(start.toLong())

    /** 이 알람을 껐다고 기억할 때 쓰는 이름표. 시각이나 색을 바꿔도 꺼진 채로 있어요 */
    val key: String get() = "$name|" + (on ?: days.sorted().joinToString("") { "${it.value}" })

    /** 이름 아래에 작게 적는 말 */
    val memo: String get() = note.ifEmpty {
        when (ring) {
            Ring.LOUD -> "끌 때까지 울려요"
            Ring.SOFT -> ""
            Ring.NONE, Ring.BUZZ -> "${hhmm(end)}까지"
        }
    }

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

/** 앱에서 바꾼 시작 시각. day가 없으면 앞으로 계속. 시간표 파일에서 원래 시각(from)이 바뀌면 파일을 따라요 */
data class Move(val key: String, val day: LocalDate?, val from: Int, val to: Int) {
    fun fits(it: Item): Boolean = key == it.key && from == it.base
}

data class AlarmEvent(
    val at: LocalDateTime,
    val title: String,
    val note: String = "",
    val loud: Boolean = false,
    val button: String = "끄기",
    val key: String = "", // 어느 일정인지. 알림을 누르면 그 일정의 강의나 앱이 열려요
    val color: Int = DAWN,
    val icon: String = "종",
    val buzz: Boolean = false, // 소리 없이 진동만
    val ask: Boolean = false, // 소리도 진동도 없이 물어보기만
)

/** 통째로 끈 알람이 저절로 켜지는 때. 다음 저녁 6시라서, 낮에 꺼 두고 잊어도 다음 날 아침에는 울려요 */
fun evening(now: LocalDateTime): LocalDateTime = now.toLocalDate().atTime(18, 0).let { if (now < it) it else it.plusDays(1) }

/**
 * 알람을 켜고 끈 상태. 통째로 끄면 offUntil에 저절로 켜져요. 하나씩 켜고 끈 것은 그동안에도 그대로 기억해요.
 * ring이 none인 일정은 처음에 안 울리고, 켜면 extra에 들어가서 알림이 한 번 와요.
 * kept는 통째로 꺼 둔 동안에도 켜 둔 것. all은 알람 목록에 있는 것 전부의 이름표, at은 언제의 상태를 묻는지예요.
 */
data class Switches(
    val offUntil: LocalDateTime? = null,
    val muted: Set<String> = emptySet(),
    val extra: Set<String> = emptySet(),
    val kept: Set<String> = emptySet(),
) {
    /** 그때 통째로 꺼져 있는지 */
    fun allOff(at: LocalDateTime): Boolean = offUntil != null && at < offUntil

    fun on(it: Item, at: LocalDateTime): Boolean =
        if (allOff(at)) it.key in kept else it.key !in muted && (it.ring != Ring.NONE || it.key in extra)

    /** 꺼 뒀다고 보여 줄지. 하나씩 꺼서 남은 게 없어도 꺼진 거예요 */
    fun isOff(all: Set<String>, at: LocalDateTime): Boolean =
        all.isNotEmpty() && (allOff(at) && !kept.containsAll(all) || muted.containsAll(all))

    /** 통째로 켜고 끄기. 하나씩 다 꺼 둔 상태에서 켜면 다 켜요 */
    fun flipAll(all: Set<String>, now: LocalDateTime): Switches =
        if (!isOff(all, now)) copy(offUntil = evening(now), kept = emptySet())
        else copy(offUntil = null, kept = emptySet(), muted = if (muted.containsAll(all)) emptySet() else muted)

    /** 하나만 켜고 끄기. 통째로 꺼 둔 동안 켜면 그것만 먼저 켜지고, 나머지는 저녁에 켜져요 */
    fun flip(it: Item, at: LocalDateTime): Switches = when {
        !on(it, at) -> copy(
            muted = muted - it.key,
            extra = if (it.ring == Ring.NONE) extra + it.key else extra,
            kept = if (allOff(at)) kept + it.key else kept,
        )
        // 켰다가 다시 끄면 처음처럼 저녁에 같이 켜져요. 기상을 만져 보다가 다음 날 못 일어나지 않게요
        allOff(at) -> copy(kept = kept - it.key, muted = if (it.ring == Ring.NONE) muted + it.key else muted)
        else -> copy(muted = muted + it.key)
    }
}

const val DAWN = 0xFFF8CF9C.toInt()
const val SKY = 0xFFDBE8F0.toInt()
const val INK = 0xFF191F28.toInt()
const val WHITE = 0xFFFFFFFF.toInt()

/** 색 위의 글자와 아이콘 색. 흰색이 잘 보이면 흰색, 아니면 검정 */
fun inkOn(color: Int): Int {
    fun part(shift: Int): Double {
        val v = (color shr shift and 0xFF) / 255.0
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }
    val light = 0.2126 * part(16) + 0.7152 * part(8) + 0.0722 * part(0)
    return if (1.05 / (light + 0.05) >= 4.5) WHITE else INK
}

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
    private val picks: Map<LocalDate, Int> = emptyMap(),
    private val moves: List<Move> = emptyList(),
    val quick: List<Pair<String, Item>> = emptyList(), // 첫 화면에 늘 있는 바로 여는 단추. 이름과, 무엇을 여는지 적힌 일정
) {
    /** 이 폰에서 고른 점심 시각과 바꾼 시작 시각을 넣은 시간표 */
    fun with(picks: Map<LocalDate, Int>, moves: List<Move> = emptyList()) = Schedule(updated, until, holidays, items.map { one ->
        moves.lastOrNull { it.day == null && it.fits(one) }?.let { one.movedTo(it.to) } ?: one
    }, picks, moves, quick)

    private val lastDay: LocalDate = items.fold(until) { a, it ->
        val b = it.on ?: it.until
        if (b > a) b else a
    }

    fun holiday(d: LocalDate): String? = holidays[d]

    fun find(key: String): Item? = items.firstOrNull { it.key == key }

    /** 원래 출근하는 날인지 (쉬는 날로 바꿀 수 있는 날) */
    fun worksOn(d: LocalDate): Boolean = d !in holidays && items.any { it.work && it.fallsOn(d) }

    fun itemsOn(d: LocalDate, daysOff: Set<LocalDate> = emptySet()): List<Item> {
        val off = d in holidays || d in daysOff
        val tomorrow = d.plusDays(1)
        val worksTomorrow = tomorrow !in daysOff && worksOn(tomorrow)
        return items.filter { it.fallsOn(d) && !(off && it.work) && (worksTomorrow || !it.eve) }
            .map { one -> picks[d]?.let(one::at) ?: one }
            .map { one -> moves.lastOrNull { it.day == d && it.fits(one) }?.let { one.movedTo(it.to) } ?: one }
            .sortedBy { it.start }
    }

    /** 지금 시각을 골라야 하는 일정. 11시부터 점심이 끝날 무렵까지 */
    fun toPick(now: LocalDateTime, daysOff: Set<LocalDate> = emptySet()): Item? {
        val minute = now.hour * 60 + now.minute
        return itemsOn(now.toLocalDate(), daysOff).firstOrNull { it.undecided && minute >= it.askFrom && minute < it.lastEnd - SOON }
    }

    /** 지금 하는 일정. 겹치면 나중에 시작한 것 */
    fun live(now: LocalDateTime, daysOff: Set<LocalDate> = emptySet()): Item? {
        val minute = now.hour * 60 + now.minute
        return itemsOn(now.toLocalDate(), daysOff).lastOrNull { minute >= it.start && minute < it.end && !it.undecided }
    }

    /** 오늘 남은 일정 */
    fun later(now: LocalDateTime, daysOff: Set<LocalDate> = emptySet()): List<Item> =
        itemsOn(now.toLocalDate(), daysOff).filter { it.startsAt(now.toLocalDate()) > now }

    /** 이 일정이 다음에 시작하는 날. 「알람」 탭에서 눌렀을 때 어느 날 것을 보여 줄지 */
    fun nextDay(one: Item, now: LocalDateTime, daysOff: Set<LocalDate> = emptySet()): LocalDate =
        generateSequence(now.toLocalDate()) { it.plusDays(1) }.takeWhile { it <= lastDay }
            .firstOrNull { d -> itemsOn(d, daysOff).any { it.key == one.key && it.startsAt(d) > now } } ?: now.toLocalDate()

    /** 지금 할 일이 다음에 바뀌는 때. 일정이 시작하거나 끝날 때, 점심을 묻거나 그만 물을 때, 날이 바뀔 때 */
    fun nextChange(now: LocalDateTime, daysOff: Set<LocalDate> = emptySet()): LocalDateTime {
        val midnight = now.toLocalDate().atStartOfDay()
        val minutes = itemsOn(now.toLocalDate(), daysOff).flatMap { one ->
            val asks = if (one.undecided) one.starts + one.askFrom + (one.lastEnd - SOON) else emptyList<Int>()
            asks + one.start + one.end
        }
        return (minutes + 24 * 60).map { midnight.plusMinutes(it.toLong()) }.filter { it > now }.sorted().first()
    }

    /** 알람 목록: 원래 울리는 것과 따로 켠 것(extra). 이미 끝난 일정은 빼요 */
    fun alarms(today: LocalDate, extra: Set<String> = emptySet()): List<Item> = items
        .filter { (it.ring != Ring.NONE || it.key in extra) && (it.on ?: it.until) >= today }
        .distinctBy { it.key }
        .sortedBy { it.start }

    fun keys(today: LocalDate, extra: Set<String> = emptySet()): Set<String> = alarms(today, extra).map { it.key }.toSet()

    /** 첫 화면 맨 위에 적는 말: 지금 뭐 할 시간인지, 다음은 뭔지 */
    fun nowAndNext(now: LocalDateTime, daysOff: Set<LocalDate> = emptySet()): Pair<String, String> {
        val today = now.toLocalDate()
        val minute = now.hour * 60 + now.minute
        val items = itemsOn(today, daysOff)
        val live = this.live(now, daysOff)
        val next = items.firstOrNull { it.start > minute }
        if (next != null && next === items.first()) return "오늘은 ${hhmm(next.start)}에 시작해요" to "첫 일정은 ${isA(next.name)}"
        val title = when {
            live != null -> "${live.name} 시간이에요"
            items.isEmpty() -> holiday(today)?.let(::isA) ?: "오늘은 쉬는 날이에요"
            next == null -> "오늘 일정이 끝났어요"
            else -> "쉬는 시간이에요"
        }
        if (next != null) return title to if (next.undecided) "다음은 ${next.name}, ${next.startsText}" else "다음은 ${hhmm(next.start)} ${next.name}"
        val later = generateSequence(today.plusDays(1)) { it.plusDays(1) }.takeWhile { it <= lastDay }
            .firstNotNullOfOrNull { d -> itemsOn(d, daysOff).firstOrNull()?.let { "${nearDay(d, today)}${hhmm(it.start)} ${it.name}" } }
        return title to (later ?: "새 시간표가 필요해요")
    }

    /** now 뒤에 울릴 것들을 가까운 순서로 */
    fun eventsAfter(now: LocalDateTime, daysOff: Set<LocalDate> = emptySet(), limit: Int = 1, switches: Switches = Switches()): List<AlarmEvent> =
        events(now, daysOff, switches).take(limit).toList()

    /** 첫 화면에 적는 다음 알람. 소리가 나는 것만 */
    fun nextRing(now: LocalDateTime, daysOff: Set<LocalDate>, switches: Switches): AlarmEvent? =
        events(now, daysOff, switches).firstOrNull { !it.buzz && !it.ask }

    /** 다 꺼 뒀을 때 적는 말. 저절로 켜지기 전에 그냥 지나가는 알람이 있으면 그것부터 알려요 */
    fun offNote(now: LocalDateTime, daysOff: Set<LocalDate>, switches: Switches): Pair<String, String> {
        val until = switches.offUntil?.takeIf { now < it } ?: return "알람을 모두 꺼 뒀어요" to "켤 때까지 안 울려요"
        fun near(at: LocalDateTime) = nearDay(at.toLocalDate(), now.toLocalDate()) + hhmm(at)
        val coming = generateSequence(now.toLocalDate()) { it.plusDays(1) }.takeWhile { it <= until.toLocalDate() }.toList().flatMap { d ->
            itemsOn(d, daysOff).filter { it.key !in switches.muted && (it.ring != Ring.NONE || it.key in switches.extra) }.flatMap { one ->
                val times = if (one.ring == Ring.BUZZ) one.buzzes(d).filter { !it.ask }.map { it.at } else listOf(one.startsAt(d))
                times.filter { it > now && it < until }.map { one to it }
            }
        }
        val kept = coming.filter { (one, _) -> one.key in switches.kept }.map { (one, _) -> one.name + if (one.ring == Ring.BUZZ) " 진동" else "" }.distinct()
        val missed = coming.firstOrNull { (one, _) -> one.key !in switches.kept && one.ring != Ring.BUZZ }?.let { (one, at) -> "${near(at)} ${one.name}도 안 울려요" }
        val back = "${near(until)}에 저절로 켜져요"
        return if (kept.isEmpty()) "알람을 모두 꺼 뒀어요" to listOfNotNull(missed, back).joinToString("\n")
        else kept.joinToString(", ") + "만 켜 뒀어요" to listOfNotNull(missed, "나머지는 $back").joinToString("\n")
    }

    private fun events(now: LocalDateTime, daysOff: Set<LocalDate>, switches: Switches): Sequence<AlarmEvent> =
        generateSequence(now.toLocalDate()) { it.plusDays(1) }
            .takeWhile { it <= lastDay }
            .flatMap { eventsOn(it, daysOff, switches).asSequence() }
            .filter { it.at > now }

    /** 하루에 울릴 것들. 같은 시각이면 소리 나는 것만 남겨요 */
    private fun eventsOn(d: LocalDate, daysOff: Set<LocalDate>, switches: Switches): List<AlarmEvent> {
        val (buzz, ring) = itemsOn(d, daysOff).partition { it.ring == Ring.BUZZ }
        val rings = rings(d, ring.filter { switches.on(it, it.startsAt(d)) })
        // 점심 시각을 묻는 건 소리도 진동도 없어서, 다 꺼 둔 동안에도 물어봐요
        val buzzes = buzz.flatMap { one -> one.buzzes(d).filter { if (it.ask) one.key !in switches.muted else switches.on(one, it.at) } }
        return (rings + buzzes).distinctBy { it.at }.sortedBy { it.at }
    }

    /** 같은 시각에 시작하는 일정은 알람 하나로 합쳐요 */
    private fun rings(d: LocalDate, items: List<Item>): List<AlarmEvent> =
        items.groupBy { it.start }.map { (minute, same) ->
            val main = same.firstOrNull { it.ring == Ring.LOUD } ?: same.first()
            AlarmEvent(
                at = d.atStartOfDay().plusMinutes(minute.toLong()),
                title = same.joinToString(", ") { it.name },
                note = same.map { it.note }.filter { it.isNotEmpty() }.joinToString(", "),
                loud = main.ring == Ring.LOUD,
                button = main.button,
                key = main.key,
                color = main.color,
                icon = main.icon,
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
            val colors = o.optJSONObject("colors")
            val list = o.getJSONArray("items")
            val items = List(list.length()) { item(list.getJSONObject(it), from, until, colors) }
            require(items.isNotEmpty()) { "일정이 비어 있어요" }
            val quick = o.optJSONArray("quick")?.let { q -> List(q.length()) { q.optJSONObject(it) } }.orEmpty().filterNotNull()
                .mapNotNull { one -> items.firstOrNull { it.name == one.optString("item") }?.let { one.optString("name") to it } } // 없는 일정이면 그 단추만 빼요
            return Schedule(o.optString("updated"), until, holidays, items, quick = quick)
        }

        private fun item(o: JSONObject, from: LocalDate, until: LocalDate, colors: JSONObject?): Item {
            val on = date(o, "on")
            val days = o.optString("days").map { DayOfWeek.of(KO.indexOf(it) + 1) }.toSet()
            require(on != null || days.isNotEmpty()) { "요일이나 날짜가 없어요: $o" }
            val skip = o.optJSONArray("skip")
            val apps = o.optJSONArray("apps")
            val start = minutes(o.getString("start"))
            val other = o.optString("or").ifEmpty { null }?.let(::minutes) // 다른 시각일 수도 있는 일정
            return Item(
                name = o.getString("name"),
                note = o.optString("note"),
                start = start,
                end = minutes(o.getString("end")),
                ring = if (other != null) Ring.BUZZ else when (val r = o.optString("ring", "soft")) {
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
                icon = o.optString("icon"),
                starts = if (other == null) emptyList() else listOf(start, other).sorted(),
                askFrom = if (other == null) 0 else minutes(o.optString("ask", "00:00")),
                opens = o.optString("open"),
                apps = if (apps == null) emptyList() else List(apps.length()) { apps.getString(it) },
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

fun weekday(d: LocalDate, style: TextStyle = TextStyle.FULL): String = d.dayOfWeek.getDisplayName(style, Locale.KOREAN)
fun shortDate(d: LocalDate) = "${d.monthValue}월 ${d.dayOfMonth}일"
fun longDate(d: LocalDate) = "${shortDate(d)} ${weekday(d)}"

/** 오늘이면 비우고, "내일 ", "수요일 " */
fun nearDay(d: LocalDate, today: LocalDate): String = when (d) {
    today -> ""
    today.plusDays(1) -> "내일 "
    else -> weekday(d) + " "
}

/** 받침으로 끝나는지 */
private fun endsClosed(word: String): Boolean = (word.last() - '가') % 28 != 0

/** "새해 첫날이에요", "설 연휴예요". 받침이 있으면 이에요 */
fun isA(word: String): String = word + if (endsClosed(word)) "이에요" else "예요"

fun hhmm(minute: Int): String = "%02d:%02d".format(minute / 60 % 24, minute % 60)
fun hhmm(t: LocalDateTime): String = hhmm(t.hour * 60 + t.minute)
