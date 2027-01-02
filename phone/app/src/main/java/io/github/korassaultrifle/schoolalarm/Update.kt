package io.github.korassaultrifle.schoolalarm

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.View
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * 앱이 스스로 새 버전으로 바뀌어요. 폰 설정에서 한 번 허용해 두면 다시 깔지 않아도 돼요.
 * 앱을 안 보고 있고 곧 울릴 알람도 없을 때 조용히 바꿔요. 서명이 다른 앱은 폰이 막아요.
 */
object Update {
    private const val RELEASES = "https://github.com/korassaultrifle/school-alarm/releases/download"
    private const val APK = "school-alarm-phone.apk"

    private class Version(text: String) {
        private val o = JSONObject(text)
        val code = o.getLong("code")
        val size = o.getLong("size")
        val sha256: String = o.getString("sha256")
    }

    /** 앱을 보고 있는 동안 화면을 다시 그리는 일 */
    @Volatile
    var onChange: (() -> Unit)? = null

    /**
     * 바꾸기 시작한 때. 구글 보안 검사(Play 프로텍트)가 처음 보는 앱이면 「앱 스캔」과 「설치」를 누를 때까지 기다려요.
     * 5분이 지나도 소식이 없으면 멈춘 걸로 봐요
     */
    @Volatile
    private var startedAt: Long? = null
    val busy: Boolean get() = startedAt?.let { SystemClock.elapsedRealtime() - it < 5 * 60_000 } == true

    /** 새 앱을 몇 % 받았는지 */
    @Volatile
    private var got = 0

    /** 시험할 때만 쓰는 값. adb shell settings put global haru_channel phone-test면 다른 자리에서 받고, haru_ask 1이면 폰이 물어보고 깔아요 */
    private fun trial(ctx: Context, name: String): String? = runCatching { Settings.Global.getString(ctx.contentResolver, "haru_$name") }.getOrNull()

    private fun url(ctx: Context, file: String): String = "$RELEASES/${trial(ctx, "channel") ?: "phone-latest"}/$file"

    /** 지금 앱의 번호. 만든 시각(1970년부터 분)이라 나중에 만든 게 더 커요 */
    fun mine(ctx: Context): Long = ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode

    private fun newer(ctx: Context): Version? = Store.prefs(ctx).getString("newest", null)
        ?.let { runCatching { Version(it) }.getOrNull() }
        ?.takeIf { it.code > mine(ctx) }

    fun isOut(ctx: Context): Boolean = newer(ctx) != null

    /** 이 앱이 앱을 깔아도 된다고 폰에서 허용했는지 */
    fun allowed(ctx: Context): Boolean = ctx.packageManager.canRequestPackageInstalls()

    /** 새 앱이 나왔는지 봐요. 와이파이면 미리 받아 두고요. 인터넷이 안 되면 false */
    @Synchronized
    fun look(ctx: Context): Boolean = try {
        val text = Store.web(url(ctx, "version.json")) { it.reader().readText() }
        Version(text)
        Store.prefs(ctx).edit().putString("newest", text).apply()
        val v = newer(ctx)
        if (v == null) file(ctx).delete() else if (allowed(ctx) && !metered(ctx)) fetch(ctx, v)
        true
    } catch (e: Exception) {
        Log.w(TAG, "새 앱이 나왔는지 못 봄: $e")
        false
    }

    private fun metered(ctx: Context) = ctx.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
    private fun file(ctx: Context) = File(ctx.cacheDir, "new.apk")

    /** 받아 둔 것이 맞으면 그대로 쓰고, 아니면 받아요 */
    @Synchronized
    private fun fetch(ctx: Context, v: Version): File {
        val f = file(ctx)
        if (f.length() == v.size && sha256(f) == v.sha256) return f.also { got = 100 }
        got = 0
        Store.web(url(ctx, APK)) { from -> f.outputStream().use { to ->
            val part = ByteArray(1 shl 16)
            var sum = 0L
            while (true) {
                val n = from.read(part).takeIf { it > 0 } ?: break
                to.write(part, 0, n)
                sum += n
                val now = (sum * 10 / v.size).toInt() * 10
                if (now > got) { got = now; if (busy) onChange?.invoke() }
            }
        } }
        check(f.length() == v.size && sha256(f) == v.sha256) { "받은 파일이 달라요" }
        Log.i(TAG, "새 앱을 받음: ${v.code}")
        return f
    }

    private fun sha256(f: File): String {
        val sum = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { from ->
            val part = ByteArray(1 shl 16)
            while (true) sum.update(part, 0, from.read(part).takeIf { it > 0 } ?: break)
        }
        return sum.digest().joinToString("") { "%02x".format(it) }
    }

    /** 앱을 안 보고 있을 때 조용히 바꿔요 */
    fun quietly(ctx: Context) {
        val v = newer(ctx) ?: return
        val handOnly = Store.prefs(ctx).getLong("handOnly", 0) == v.code
        if (Build.VERSION.SDK_INT < 31 || handOnly || busy || Screen.front || !allowed(ctx) || !Alarms.calm(ctx)) return
        if (metered(ctx) && file(ctx).length() != v.size) return
        install(ctx, tapped = false)
    }

    /** 받아서 깔아요. 다 되면 폰이 이 앱을 닫고 새 앱으로 바꿔요. 못 받았으면 false. 화면 스레드에서 부르지 마세요 */
    private fun install(ctx: Context, tapped: Boolean): Boolean {
        val v = newer(ctx) ?: return true
        if (busy) return true
        startedAt = SystemClock.elapsedRealtime()
        onChange?.invoke()
        val apk = try {
            fetch(ctx, v)
        } catch (e: Exception) {
            Log.w(TAG, "새 앱을 못 받음: $e")
            stop(ctx, failed = false)
            return false
        }
        try {
            Store.prefs(ctx).edit().putBoolean("tapped", tapped).commit()
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(ctx.packageName)
            params.setSize(v.size)
            if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(
                if (trial(ctx, "ask") == null) PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED else PackageInstaller.SessionParams.USER_ACTION_REQUIRED
            )
            val installer = ctx.packageManager.packageInstaller
            installer.openSession(installer.createSession(params)).use { session ->
                session.openWrite("app", 0, v.size).use { to ->
                    apk.inputStream().use { it.copyTo(to) }
                    session.fsync(to)
                }
                val answer = PendingIntent.getBroadcast(
                    ctx, 8, Intent(ctx, UpdateReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                Log.i(TAG, "새 앱으로 바꾸기: ${mine(ctx)}에서 ${v.code}(으)로")
                session.commit(answer.intentSender)
            }
        } catch (e: Exception) {
            Log.w(TAG, "새 앱으로 못 바꿈", e)
            stop(ctx, failed = true)
        }
        return true
    }

    private fun stop(ctx: Context, failed: Boolean) {
        startedAt = null
        if (failed) newer(ctx)?.let { Store.prefs(ctx).edit().putLong("failed", it.code).apply() }
        onChange?.invoke()
    }

    /** 폰이 앱을 까는 동안 알려 주는 것 */
    fun answered(ctx: Context, status: Int, session: Int, confirm: Intent?) = when (status) {
        PackageInstaller.STATUS_SUCCESS -> Unit
        PackageInstaller.STATUS_PENDING_USER_ACTION -> {
            if (Screen.front && confirm != null) ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            else { // 조용히는 못 바꾸는 폰. 앱을 열었을 때 단추로 바꿔요
                newer(ctx)?.let { Store.prefs(ctx).edit().putLong("handOnly", it.code).apply() }
                runCatching { ctx.packageManager.packageInstaller.abandonSession(session) }
                stop(ctx, failed = false)
            }
        }
        PackageInstaller.STATUS_FAILURE_ABORTED -> { // 사용자나 보안 검사가 멈췄을 때. 앱에서 나갈 때마다 또 묻지 않게, 이 버전은 단추로만 바꿔요
            newer(ctx)?.let { Store.prefs(ctx).edit().putLong("handOnly", it.code).apply() }
            stop(ctx, failed = false)
        }
        else -> stop(ctx, failed = true)
    }

    /** 새 앱으로 바뀐 뒤. 눌러서 바꿨으면 다 됐다고 알려요 */
    fun done(ctx: Context) {
        val p = Store.prefs(ctx)
        if (p.getBoolean("tapped", false)) Alarms.peek(ctx, "새 앱으로 바뀌었어요", "눌러서 열어 보세요")
        p.edit().remove("tapped").remove("failed").remove("handOnly").apply()
    }

    /** 첫 화면에 띄우는 카드. 할 일이 없으면 null */
    fun card(app: MainActivity): View? {
        val failed = newer(app)?.code == Store.prefs(app).getLong("failed", 0)
        val asked = newer(app)?.code == Store.prefs(app).getLong("handOnly", 0) // 조용히 바꾸려다 폰이 물어봐서 멈췄는지
        val scan = "폰이 물으면 「앱 스캔」을 누르고 「설치」를 눌러요"
        val (title, text, button) = when {
            !allowed(app) -> Triple("앱이 스스로 새로워지게", "켜 두면 다시 안 깔아도 돼요", "켜기")
            !isOut(app) -> return null
            busy -> Triple("새 앱으로 바꾸는 중이에요", if (got < 100) "받고 있어요, $got%" else scan, null)
            failed -> Triple("새 앱을 직접 받아 주세요", "받은 파일을 눌러 설치하면 돼요", "받기")
            else -> Triple("새 앱이 나왔어요", if (asked) scan else "앱이 닫혔다가 새로 바뀌어요", "바꾸기")
        }
        val tile = app.tile(R.drawable.ic_refresh, app.getColor(R.color.blueSoft), app.getColor(R.color.blue))
        val row = app.row(tile, app.name(title), app.memo(text), button?.let { app.chip(it, strong = true) })
        if (button != null) row.pressRow { if (failed && allowed(app)) Open.browse(app, url(app, APK)) else go(app) }
        return app.card().apply { addView(row) }
    }

    /** 허용 전이면 폰 설정으로, 허용했으면 바로 바꿔요 */
    fun go(app: MainActivity) {
        if (allowed(app)) Thread {
            if (!install(app.applicationContext, tapped = true)) app.runOnUiThread { app.say("인터넷이 되는지 확인해 주세요") }
        }.start()
        else app.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}")))
    }
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        Log.i(TAG, "앱 바꾸기 소식: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()}")
        val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
        Update.answered(ctx, status, intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1), confirm)
    }
}
