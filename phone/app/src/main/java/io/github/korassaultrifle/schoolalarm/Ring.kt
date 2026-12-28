package io.github.korassaultrifle.schoolalarm

import android.animation.ObjectAnimator
import android.app.KeyguardManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
import android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.graphics.ColorUtils
import java.lang.ref.WeakReference

/** 끌 때까지 소리와 진동을 내요. 5분 동안 안 끄면 멈췄다가 5분 뒤에 다시, 모두 세 번 */
class RingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var round = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            STOP -> stopRinging()
            AGAIN -> {
                current?.let { Alarms.ringLater(this, it, Alarms.SNOOZE_MIN * 60) }
                stopRinging()
            }
            else -> {
                val ev = intent?.event()
                if (ev == null) stopSelf() else ring(ev, intent.getIntExtra("round", 0))
            }
        }
        return START_NOT_STICKY
    }

    private fun ring(ev: AlarmEvent, round: Int) {
        current = ev
        this.round = round
        Alarms.cancelLater(this)
        Alarms.channels(this)
        Alarms.clearOthers(this)
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else 0
        val watching = watching()
        ServiceCompat.startForeground(this, 10, notification(ev, quiet = watching), type)
        if (watching) startActivity(Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        play()
        vibrate(longArrayOf(0, 700, 500), repeat = 0)
        AlarmActivity.refresh()
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed(::giveUp, RING_MS)
    }

    /** 이 앱을 보고 있는 중인지. 화면이 꺼졌거나 잠겨 있으면 아니에요. 그때는 알림이 화면을 켜요 */
    private fun watching(): Boolean {
        val lit = getSystemService(PowerManager::class.java).isInteractive
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        Log.i(TAG, "앱이 앞에: ${Screen.front}, 화면 켜짐: $lit, 잠김: $locked")
        return Screen.front && lit && !locked
    }

    private fun giveUp() {
        val ev = current ?: return
        if (round < 2) Alarms.ringLater(this, ev, Alarms.SNOOZE_MIN * 60, round + 1)
        else Alarms.soft(this, ev.copy(note = "${hhmm(ev.at)} 알람을 놓쳤어요"))
        stopRinging()
    }

    private fun stopRinging() {
        silence()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun silence() {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        vibrator().cancel()
        current = null
        AlarmActivity.close()
        lock?.release()
        lock = null
    }

    override fun onDestroy() {
        silence()
        super.onDestroy()
    }

    private fun act(action: String, code: Int): PendingIntent =
        PendingIntent.getService(this, code, intent(this, action), PendingIntent.FLAG_IMMUTABLE)

    private fun notification(ev: AlarmEvent, quiet: Boolean) = PendingIntent.getActivity(
        this, 4,
        Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
        PendingIntent.FLAG_IMMUTABLE,
    ).let { screen ->
        NotificationCompat.Builder(this, Alarms.RINGING)
            .setSmallIcon(R.drawable.ic_alarm)
            .setColor(getColor(R.color.blue))
            .setContentTitle(ev.title)
            .setContentText(ev.note.ifEmpty { hhmm(ev.at) })
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setSilent(quiet) // 알람 화면이 바로 뜰 때는 위에 겹쳐 뜨지 않게
            .setContentIntent(screen)
            .setFullScreenIntent(screen, true)
            .setDeleteIntent(act(AGAIN, 7)) // 잠결에 밀어서 지우면 5분 뒤에 다시
            .addAction(0, ev.button, act(STOP, 5))
            .addAction(0, "5분 뒤 다시", act(AGAIN, 6))
            .build()
    }

    private fun play() {
        player?.release()
        val alarm = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        fun start(source: (MediaPlayer) -> Unit): MediaPlayer? {
            val p = MediaPlayer()
            return try {
                p.setAudioAttributes(alarm)
                source(p)
                p.isLooping = true
                p.prepare()
                p.start()
                p
            } catch (e: Exception) {
                Log.w(TAG, "소리를 못 틂: $e")
                p.release()
                null
            }
        }
        // 폰에 정해 둔 기본 알람 소리. 없으면 앱에 든 소리
        player = start { it.setDataSource(this, Settings.System.DEFAULT_ALARM_ALERT_URI) }
            ?: start { p -> resources.openRawResourceFd(R.raw.alarm).use { p.setDataSource(it.fileDescriptor, it.startOffset, it.length) } }
    }

    companion object {
        const val STOP = "stop"
        const val AGAIN = "again"
        private const val RING_MS = 5 * 60_000L

        /** 지금 울리는 알람. 없으면 null */
        @Volatile
        var current: AlarmEvent? = null
            private set

        private var lock: PowerManager.WakeLock? = null

        fun intent(ctx: Context, action: String): Intent = Intent(ctx, RingService::class.java).setAction(action)

        fun start(ctx: Context, ev: AlarmEvent, round: Int) {
            Log.i(TAG, "울림: ${ev.title} ${ev.at}")
            // 서비스가 뜨기 전에 폰이 다시 잠들지 않게
            lock?.release()
            lock = ctx.applicationContext.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "haru:alarm").apply {
                    setReferenceCounted(false)
                    acquire(RING_MS + 60_000L)
                }
            try {
                ctx.startForegroundService(Intent(ctx, RingService::class.java).putEvent(ev).putExtra("round", round))
            } catch (e: Exception) {
                Log.e(TAG, "알람 서비스를 못 띄움, 예비 알림으로", e)
                Alarms.backup(ctx, ev)
            }
        }
    }
}

private fun Context.vibrator(): Vibrator =
    if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java).defaultVibrator
    else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)

/** 알람 자격의 진동이라 폰이 무음이어도 와요. pattern은 쉬고 울리는 시간(밀리초), repeat이 0이면 계속 */
fun Context.vibrate(pattern: LongArray, repeat: Int = -1) {
    val effect = VibrationEffect.createWaveform(pattern, repeat)
    if (Build.VERSION.SDK_INT >= 33) {
        vibrator().vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
    } else {
        @Suppress("DEPRECATION")
        vibrator().vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
    }
}

/** 울리는 동안 잠금 화면 위에 뜨는 화면 */
class AlarmActivity : Screen() {
    private var shake: ObjectAnimator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        shown = WeakReference(this)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        volumeControlStream = AudioManager.STREAM_ALARM
        draw()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        draw()
    }

    /** 화면 전체가 그 일정의 색. 가운데에 시각과 이름, 아래에 끄는 버튼이에요 */
    private fun draw() {
        val ev = RingService.current ?: return finish() // 이미 끈 알람
        val ink = inkOn(ev.color)
        val dark = ink == WHITE
        val soft = ColorUtils.setAlphaComponent(ink, if (dark) 46 else 20)

        val icon = ImageView(this).apply {
            setImageResource(Icons.of(ev.icon))
            imageTintList = ColorStateList.valueOf(ink)
        }
        val badge = FrameLayout(this).apply {
            background = rounded(ColorUtils.setAlphaComponent(WHITE, if (dark) 46 else 140), 26)
            addView(icon, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER))
        }
        val clock = TextClock(this).apply {
            format24Hour = "HH:mm"
            format12Hour = "HH:mm"
            typeface = Type.of(context, 700)
            fontFeatureSettings = "tnum"
            letterSpacing = -0.04f
            includeFontPadding = false
            maxLines = 1
            gravity = Gravity.CENTER_HORIZONTAL
            setTextColor(ink)
            fit("00:00", wide = resources.displayMetrics.widthPixels - dp(56), max = 92)
        }

        val root = column().apply {
            setBackgroundColor(ev.color)
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), 0, dp(20), dp(20))
        }
        root.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))
        root.addView(badge, LinearLayout.LayoutParams(dp(76), dp(76)))
        root.addView(clock, wide(top = 20))
        root.addView(label(ev.title, 30f, ink, 700).apply { gravity = Gravity.CENTER; letterSpacing = -0.02f }, wide(top = 8))
        if (ev.note.isNotEmpty()) root.addView(label(ev.note, 18f, ink).apply { gravity = Gravity.CENTER }, wide(top = 8))
        root.addView(View(this), LinearLayout.LayoutParams(0, 0, 1.3f))
        root.addView(cta(ev.button, back = if (dark) WHITE else INK, ink = if (dark) INK else WHITE, size = 22f, height = 72, radius = 22) {
            startService(RingService.intent(this, RingService.STOP))
        }, wide())
        root.addView(cta("5분 뒤 다시 울리기", back = soft, ink = ink, height = 60, radius = 20) {
            startService(RingService.intent(this, RingService.AGAIN))
        }, wide(top = 10))
        setContentView(root)

        // 종처럼 흔들리다가 잠깐 쉬어요
        shake?.cancel()
        shake = ObjectAnimator.ofFloat(icon, View.ROTATION, 0f, -16f, 14f, -12f, 8f, 0f, 0f, 0f, 0f, 0f, 0f).apply {
            duration = 1500
            repeatCount = ObjectAnimator.INFINITE
            start()
        }

        window.statusBarColor = ev.color
        window.navigationBarColor = ev.color
        val light = APPEARANCE_LIGHT_STATUS_BARS or APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (dark) 0 else light, light)
    }

    @Deprecated("뒤로 가기로는 안 꺼져요. 버튼을 눌러야 꺼져요")
    override fun onBackPressed() = Unit

    override fun onDestroy() {
        shake?.cancel()
        if (shown?.get() === this) shown = null
        super.onDestroy()
    }

    companion object {
        private var shown: WeakReference<AlarmActivity>? = null
        fun close() { shown?.get()?.finish() }
        fun refresh() { shown?.get()?.draw() }
    }
}
