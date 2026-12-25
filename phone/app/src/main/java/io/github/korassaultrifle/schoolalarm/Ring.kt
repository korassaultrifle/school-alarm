package io.github.korassaultrifle.schoolalarm

import android.app.KeyguardManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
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
import android.util.TypedValue.COMPLEX_UNIT_DIP
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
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
        Alarms.clearSoft(this)
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else 0
        val watching = watching()
        ServiceCompat.startForeground(this, 10, notification(ev, quiet = watching), type)
        if (watching) startActivity(Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        play()
        vibrate()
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
            .setColor(getColor(R.color.accent))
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

    private fun vibrate() {
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 700, 500), 0)
        if (Build.VERSION.SDK_INT >= 33) {
            vibrator().vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            vibrator().vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
    }

    private fun vibrator(): Vibrator =
        if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java).defaultVibrator
        else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)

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

/** 울리는 동안 잠금 화면 위에 뜨는 화면 */
class AlarmActivity : Screen() {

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

    /** 화면 전체가 그 일정의 색. 시각과 이름을 폭에 꽉 차게 쓰고, 아래쪽은 통째로 끄는 버튼이에요 */
    private fun draw() {
        val ev = RingService.current ?: return finish() // 이미 끈 알람
        val ink = inkOn(ev.color)
        val paper = getColor(R.color.paper)
        val words = ev.title.split(" ")

        val top = column().apply { setPadding(dp(20), dp(16), dp(20), dp(20)) }
        top.addView(TextClock(this).apply {
            format24Hour = "HH:mm"
            format12Hour = "HH:mm"
            typeface = Type.semi(context)
            fontFeatureSettings = "tnum"
            letterSpacing = -0.06f
            includeFontPadding = false
            maxLines = 1
            setTextColor(ink)
            fit("00:00", wide = resources.displayMetrics.widthPixels - dp(40), max = 400)
        })
        top.addView(label(words.joinToString("\n"), 40f, ink, semi = true).apply {
            letterSpacing = -0.05f
            setLineSpacing(0f, 0.9f)
            maxLines = words.size
            setAutoSizeTextTypeUniformWithConfiguration(32, 240, 2, COMPLEX_UNIT_DIP)
        }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        if (ev.note.isNotEmpty()) top.addView(label(ev.note, 24f, ink), params(top = 8))

        val root = column().apply { setBackgroundColor(ev.color) }
        root.addView(top, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        root.addView(block(ev.button, 36f, getColor(R.color.ink), 168) {
            startService(RingService.intent(this, RingService.STOP))
        }, params(width = MATCH_PARENT))
        root.addView(block("5분 뒤 다시 울리기", 21f, paper, 104) {
            startService(RingService.intent(this, RingService.AGAIN))
        }, params(width = MATCH_PARENT))
        setContentView(root)

        window.statusBarColor = ev.color
        window.navigationBarColor = paper
        window.insetsController?.setSystemBarsAppearance(
            if (ink == Color.WHITE) 0 else APPEARANCE_LIGHT_STATUS_BARS, APPEARANCE_LIGHT_STATUS_BARS,
        )
    }

    @Deprecated("뒤로 가기로는 안 꺼져요. 버튼을 눌러야 꺼져요")
    override fun onBackPressed() = Unit

    override fun onDestroy() {
        if (shown?.get() === this) shown = null
        super.onDestroy()
    }

    companion object {
        private var shown: WeakReference<AlarmActivity>? = null
        fun close() { shown?.get()?.finish() }
        fun refresh() { shown?.get()?.draw() }
    }
}
