package io.github.korassaultrifle.schoolalarm

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime

const val TAG = "HaruAlarm"

/** 시간표와 쉬는 날. 폰이 밤에 재부팅돼도 잠금을 풀기 전에 읽을 수 있는 자리에 둬요. 체중만 잠금을 풀어야 읽히는 자리에 있어요 */
object Store {
    private const val SCHEDULE_URL = "https://korassaultrifle.github.io/school-alarm/data/schedule.json"
    private const val FILE = "schedule.json"

    private fun early(ctx: Context): Context = ctx.createDeviceProtectedStorageContext()
    private fun file(ctx: Context) = File(early(ctx).filesDir, FILE)
    fun prefs(ctx: Context): SharedPreferences = early(ctx).getSharedPreferences("state", Context.MODE_PRIVATE)

    /** 받아 둔 것과 앱에 든 것 중 새것 */
    fun load(ctx: Context): Schedule {
        val bundled = Schedule.parse(ctx.assets.open(FILE).bufferedReader().use { it.readText() })
        val saved = runCatching { Schedule.parse(file(ctx).readText()) }.getOrNull()
        return (if (saved != null && saved.updated >= bundled.updated) saved else bundled).with(picks(ctx), moves(ctx))
    }

    /** 인터넷에서 시간표를 다시 받아요. 바뀌었으면 true. 못 받거나 깨졌으면 쓰던 걸 그대로 써요 */
    fun refresh(ctx: Context): Boolean {
        val text = try {
            web(SCHEDULE_URL) { it.reader().readText() }.also { Schedule.parse(it) }
        } catch (e: Exception) {
            Log.w(TAG, "시간표를 새로 받지 못함: $e")
            return false
        }
        val f = file(ctx)
        if (f.exists() && f.readText() == text) return false
        val tmp = File(f.path + ".tmp")
        tmp.writeText(text)
        Log.i(TAG, "새 시간표를 받음")
        return tmp.renameTo(f)
    }

    /** 인터넷 주소를 열어서 읽어요 */
    fun <T> web(url: String, read: (InputStream) -> T): T {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        try {
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            return c.inputStream.use(read)
        } finally {
            c.disconnect()
        }
    }

    /** 마지막으로 울린 알람의 시각. 처음이거나, 시계를 뒤로 돌려서 앞날이 됐으면 null */
    fun lastRung(ctx: Context, now: LocalDateTime): LocalDateTime? =
        prefs(ctx).getString("rung", null)?.let { LocalDateTime.parse(it) }?.takeIf { it <= now.plusMinutes(1) }

    fun setRung(ctx: Context, at: LocalDateTime) = prefs(ctx).edit().putString("rung", at.toString()).apply()

    fun daysOff(ctx: Context): Set<LocalDate> =
        prefs(ctx).getStringSet("off", emptySet())!!.map { LocalDate.parse(it) }.toSet()

    fun setDayOff(ctx: Context, d: LocalDate, off: Boolean) {
        val today = LocalDate.now()
        val kept = daysOff(ctx).filter { it >= today && it != d }.map { it.toString() }.toSet()
        prefs(ctx).edit().putStringSet("off", if (off) kept + d.toString() else kept).apply()
    }

    /** 그날 고른 점심 시각(0시부터 분) */
    private fun picks(ctx: Context): Map<LocalDate, Int> =
        prefs(ctx).getStringSet("picks", emptySet())!!.map { it.split(" ") }.associate { (d, minute) -> LocalDate.parse(d) to minute.toInt() }

    fun setPick(ctx: Context, d: LocalDate, minute: Int) {
        val today = LocalDate.now()
        val kept = picks(ctx).filterKeys { it >= today } + (d to minute)
        prefs(ctx).edit().putStringSet("picks", kept.map { (day, at) -> "$day $at" }.toSet()).apply()
    }

    /** 앱에서 바꾼 시작 시각들. 혹시 잘못 저장됐어도 알람은 울려야 하니 원래 시각으로 */
    private fun moves(ctx: Context): List<Move> = runCatching {
        val all = JSONArray(prefs(ctx).getString("moves", null) ?: "[]")
        List(all.length()) { i ->
            val o = all.getJSONObject(i)
            Move(o.getString("key"), o.optString("day").ifEmpty { null }?.let { LocalDate.parse(it) }, o.getInt("from"), o.getInt("to"))
        }
    }.getOrDefault(emptyList())

    /** day가 없으면 앞으로 계속, to가 없으면 원래대로. 앞으로 계속 바꾸면 하루만 바꿔 둔 것도 지워요 */
    fun setMove(ctx: Context, item: Item, day: LocalDate?, to: Int?) {
        val today = LocalDate.now()
        val kept = moves(ctx).filter { (it.day == null || it.day >= today) && (it.key != item.key || day != null && it.day != day) }
        val all = if (to == null || day == null && to == item.base) kept else kept + Move(item.key, day, item.base, to)
        val text = JSONArray(all.map { JSONObject().put("key", it.key).put("day", it.day?.toString()).put("from", it.from).put("to", it.to) })
        prefs(ctx).edit().putString("moves", text.toString()).apply()
    }

    /** 일정을 누르면 열 앱. 앱에서 직접 고른 것만, 일정 이름으로 기억해요 */
    fun opens(ctx: Context): Map<String, String> = runCatching {
        val all = JSONObject(prefs(ctx).getString("opens", null) ?: "{}")
        all.keys().asSequence().associateWith { all.getString(it) }
    }.getOrDefault(emptyMap())

    fun setOpen(ctx: Context, item: Item, app: String?) {
        val all = opens(ctx).toMutableMap()
        if (app == null) all.remove(item.name) else all[item.name] = app
        prefs(ctx).edit().putString("opens", JSONObject(all.toMap()).toString()).apply()
    }

    private fun body(ctx: Context) = ctx.getSharedPreferences("body", Context.MODE_PRIVATE)
    fun weights(ctx: Context): Weights = runCatching { Weights.parse(body(ctx).getString("weights", null) ?: "{}") }.getOrDefault(Weights())
    fun setWeights(ctx: Context, w: Weights) = body(ctx).edit().putString("weights", w.toJson()).apply()

    /** 크롬에 적어 둔 체중 기록을 가져왔는지 */
    fun moved(ctx: Context): Boolean = body(ctx).getBoolean("moved", false)
    fun setMoved(ctx: Context) = body(ctx).edit().putBoolean("moved", true).apply()

    fun switches(ctx: Context): Switches = prefs(ctx).run {
        if (getBoolean("allOff", false)) { // 예전 앱은 직접 켤 때까지 꺼 뒀어요. 낮이면 저녁까지만 꺼 두고, 아니면 바로 켜요
            val now = LocalDateTime.now()
            edit().remove("allOff").putString("offUntil", if (now.hour in 9..17) evening(now).toString() else null).apply()
        }
        fun set(key: String) = getStringSet(key, emptySet())!!.toSet()
        Switches(getString("offUntil", null)?.let { LocalDateTime.parse(it) }, set("muted"), set("extra"), set("kept"))
    }

    fun setSwitches(ctx: Context, s: Switches) = prefs(ctx).edit().putString("offUntil", s.offUntil?.toString())
        .putStringSet("muted", s.muted).putStringSet("extra", s.extra).putStringSet("kept", s.kept).apply()
}

/** 앱을 안 열어도 하루 두 번쯤 시간표와 새 앱을 확인하고 알람을 다시 걸어요 */
class RefreshJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            Store.refresh(this)
            Alarms.reschedule(this)
            Update.look(this)
            Update.quietly(this)
            jobFinished(params, false)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters) = true

    companion object {
        fun ensure(ctx: Context) {
            val js = ctx.getSystemService(JobScheduler::class.java)
            if (js.getPendingJob(1) != null) return
            js.schedule(
                JobInfo.Builder(1, ComponentName(ctx, RefreshJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(12 * 60 * 60_000L)
                    .setPersisted(true)
                    .build()
            )
        }
    }
}
