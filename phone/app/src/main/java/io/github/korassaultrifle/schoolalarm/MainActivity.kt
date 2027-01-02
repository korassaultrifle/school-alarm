package io.github.korassaultrifle.schoolalarm

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import java.time.LocalDate

/** 앱의 첫 화면. 아래 탭으로 「오늘」, 「알람」, 「체중」, 「전체」를 오가요 */
class MainActivity : Screen() {
    private val tick = Handler(Looper.getMainLooper())
    private lateinit var today: Today
    private lateinit var pages: List<Page>
    private lateinit var tabs: TabBar
    private var at = 0 // 보고 있는 탭
    private var drawnMinute = -1L
    private var leftAt = 0L
    private var sheet: Sheet? = null

    val setup = Setup(this)
    lateinit var schedule: Schedule
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Alarms.channels(this)
        schedule = Store.load(this)
        today = Today(this)
        pages = listOf(today, AlarmList(this), WeightPage(this), More(this))
        tabs = TabBar(this, ::pick)
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(getColor(R.color.back))
            pages.forEach { addView(it.view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) }
            addView(tabs, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
            fillBottom(this)
        })
        go(savedInstanceState?.getInt("tab") ?: 0)
        if (savedInstanceState == null) {
            if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) setup.askNotifications()
            openFrom(intent)
        }
    }

    /** 목록이 폰 맨 아래 손잡이 뒤까지 이어지게 */
    private fun fillBottom(root: View) {
        window.setDecorFitsSystemWindows(false)
        window.navigationBarColor = Color.TRANSPARENT
        window.isNavigationBarContrastEnforced = false
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            root.setPadding(bars.left, bars.top, bars.right, 0)
            pages.forEach { it.lift(bars.bottom) }
            tabs.layoutParams = (tabs.layoutParams as FrameLayout.LayoutParams).apply { bottomMargin = bars.bottom + dp(10) }
            WindowInsets.CONSUMED
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", at)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** 다시 열면 오늘부터 보여요. 폰 설정에 잠깐 다녀온 거면 보던 탭 그대로 */
    override fun onRestart() {
        super.onRestart()
        today.reset()
        if (SystemClock.elapsedRealtime() - leftAt > 5 * 60_000) {
            sheet?.dismiss()
            go(0)
        }
    }

    override fun onResume() {
        super.onResume()
        keepAlarms()
        if (RingService.current != null) startActivity(Intent(this, AlarmActivity::class.java))
        redraw()
        tick.post(object : Runnable {
            override fun run() {
                if (System.currentTimeMillis() / 60_000 != drawnMinute) redraw()
                tick.postDelayed(this, 1000)
            }
        })
        Update.onChange = { runOnUiThread(::redraw) }
        Thread { freshen() }.start()
    }

    /** 새 시간표와 새 앱이 있는지 봐요. 인터넷이 안 되면 false */
    private fun freshen(): Boolean {
        if (Store.refresh(applicationContext)) Alarms.reschedule(applicationContext)
        val online = Update.look(applicationContext)
        runOnUiThread(::redraw)
        return online
    }

    /** 「전체」의 새로고침. 새 앱이 있으면 바로 바꿔요 */
    fun refresh() {
        say("확인하고 있어요")
        Thread {
            val online = freshen()
            runOnUiThread {
                when {
                    !online -> say("인터넷이 되는지 확인해 주세요")
                    Update.isOut(this) -> Update.go(this)
                    else -> say("가장 새 앱과 시간표예요")
                }
            }
        }.start()
    }

    fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    override fun onPause() {
        Update.onChange = null
        tick.removeCallbacksAndMessages(null)
        keepAlarms()
        super.onPause()
    }

    override fun onStop() {
        leftAt = SystemClock.elapsedRealtime()
        Thread { Update.quietly(applicationContext) }.start()
        super.onStop()
    }

    override fun onDestroy() {
        sheet?.dismiss()
        super.onDestroy()
    }

    /** 앱을 강제 중지하면 폰이 걸어 둔 알람을 다 지워요. 그래서 열 때와 나갈 때마다 다시 걸어요 */
    private fun keepAlarms() {
        RefreshJob.ensure(this)
        Alarms.reschedule(this)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) = redraw()

    /** 알람 목록에 있는 것들의 이름표 */
    fun keys(): Set<String> = schedule.keys(LocalDate.now(), Store.switches(this).extra)

    fun redraw() {
        drawnMinute = System.currentTimeMillis() / 60_000
        schedule = Store.load(this) // 새로 받은 시간표, 알림에서 고른 점심 시각
        pages[at].draw()
    }

    /** 탭을 눌렀을 때. 보고 있던 탭이면 맨 위로 올라가요 */
    private fun pick(to: Int) {
        if (to == at) return pages[at].view.smoothScrollTo(0, 0)
        go(to)
        pages[at].view.apply {
            alpha = 0f
            animate().alpha(1f).setDuration(140).start()
        }
    }

    /** 「체중」 탭으로 */
    fun showWeight() = go(pages.indexOfFirst { it is WeightPage })

    private fun go(to: Int) {
        at = to
        pages.forEachIndexed { i, page -> page.view.visibility = if (i == to) View.VISIBLE else View.GONE }
        tabs.show(to)
        pages[to].view.scrollTo(0, 0)
        redraw()
    }

    @Deprecated("다른 탭에서 뒤로 가면 「오늘」로 와요")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (at == 0) super.onBackPressed() else pick(0)
    }

    fun openItem(item: Item, day: LocalDate) = open(ItemSheet(this, item, day))

    /** 아래에서 올라오는 창은 한 번에 하나만 */
    fun open(next: Sheet) {
        sheet?.dismiss()
        sheet = next
        next.show()
    }

    /** 알림이나 위젯의 단추를 눌러서 열었을 때, 크롬에서 체중 기록을 넘겨줬을 때 */
    private fun openFrom(intent: Intent) {
        val item = schedule.find(intent.getStringExtra("key").orEmpty())
        val data = intent.data
        intent.removeExtra("key")
        intent.data = null
        if (item != null || data != null) sheet?.dismiss()
        when {
            item != null -> Open.of(this, item)?.let { openLink(it.link) }
            data != null && data.isHierarchical && data.scheme == "haru" -> bring(Weights.read(data.getQueryParameter("d").orEmpty()))
        }
    }

    private fun bring(more: Weights) {
        if (more.days.isNotEmpty()) return open(MoveSheet(this, more))
        Store.setMoved(this)
        showWeight()
        say("크롬에는 기록이 없어요")
    }

    /** 첫 화면에 늘 있는 바로 여는 단추. 열 앱이 폰에 없으면 고르게 해요 */
    fun openNow(item: Item) {
        val target = Open.of(this, item)
        if (target != null) openLink(target.link) else open(AppSheet(this, item, LocalDate.now()))
    }

    /** 일정의 강의나 앱을 바로 열어요. 체중은 앱 안에서 넣어요 */
    fun openLink(link: String) {
        if (link == WEIGHT) open(WeightSheet(this))
        else if (!Open.go(this, link)) say("열 수 있는 앱이 없어요")
    }
}

/** 화면 아래에 떠 있는 탭 */
class TabBar(ctx: Context, onPick: (Int) -> Unit) : LinearLayout(ctx) {
    private class Tab(val box: View, val icon: ImageView, val name: TextView)

    private val tabs = listOf(R.drawable.ic_calendar to "오늘", R.drawable.ic_bell to "알람", R.drawable.ic_scale to "체중", R.drawable.ic_menu to "전체").mapIndexed { i, (picture, text) ->
        val icon = ImageView(ctx).apply { setImageResource(picture) }
        val name = ctx.fixed(text, 11f, INK, 600)
        val box = ctx.column().apply {
            gravity = Gravity.CENTER
            addView(icon, LayoutParams(ctx.dp(24), ctx.dp(24)))
            addView(name, ctx.params(top = 3))
            press(0.92f) { onPick(i) }
        }
        Tab(box, icon, name)
    }

    init {
        background = ctx.rounded(WHITE, 30)
        elevation = ctx.dp(12).toFloat()
        outlineAmbientShadowColor = INK
        outlineSpotShadowColor = INK
        setPadding(ctx.dp(10), 0, ctx.dp(10), 0)
        tabs.forEach { addView(it.box, LayoutParams(ctx.dp(74), ctx.dp(60))) }
    }

    fun show(at: Int) = tabs.forEachIndexed { i, tab ->
        val color = context.getColor(if (i == at) R.color.ink else R.color.faint)
        tab.box.isSelected = i == at
        tab.icon.imageTintList = ColorStateList.valueOf(color)
        tab.name.setTextColor(color)
    }
}
