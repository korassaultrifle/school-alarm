package io.github.korassaultrifle.schoolalarm

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import androidx.core.app.NotificationManagerCompat

/** 알람이 제대로 울리는 데 필요한 폰 설정 */
class Setup(private val app: MainActivity) {

    /** 덜 된 설정을 모은 카드. 다 됐으면 null */
    fun card(): View? {
        val todo = missing()
        if (todo.isEmpty()) return null
        return app.card(top = 22).apply {
            addView(app.label("알람이 제대로 울리게 켜 주세요", 19f, weight = 700), app.wide(side = 12).apply { bottomMargin = app.dp(6) })
            todo.forEach { (text, fix) ->
                addView(app.row(null, app.name(text), null, app.chip("켜기", strong = true)).apply {
                    contentDescription = "$text 켜기"
                    pressRow(fix)
                })
            }
        }
    }

    @SuppressLint("BatteryLife")
    private fun missing(): List<Pair<String, () -> Unit>> {
        val me = Uri.parse("package:${app.packageName}")
        fun go(action: String) = { app.startActivity(Intent(action, me)) }
        val out = ArrayList<Pair<String, () -> Unit>>()
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) out += "알림 받기" to ::askNotifications
        if (!Alarms.canExact(app) && Build.VERSION.SDK_INT >= 31) out += "정해진 시각에 울리기" to go(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
        if (Build.VERSION.SDK_INT >= 34 && !app.getSystemService(NotificationManager::class.java).canUseFullScreenIntent())
            out += "잠금 화면에 띄우기" to go(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
        if (!app.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(app.packageName))
            out += "배터리 절약에서 빼기" to go(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
        val am = app.getSystemService(AudioManager::class.java)
        if (am.getStreamVolume(AudioManager.STREAM_ALARM) * 3 < am.getStreamMaxVolume(AudioManager.STREAM_ALARM))
            out += "알람 음량 키우기" to { app.startActivity(Intent(Settings.Panel.ACTION_VOLUME)) }
        return out
    }

    /** 처음엔 권한 창을 띄우고, 이미 거절했으면 폰 설정을 열어요 */
    fun askNotifications() {
        val p = Store.prefs(app)
        if (Build.VERSION.SDK_INT >= 33 && (!p.getBoolean("asked", false) || app.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            p.edit().putBoolean("asked", true).apply()
            app.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        } else {
            app.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName))
        }
    }
}
