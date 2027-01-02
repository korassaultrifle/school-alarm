package io.github.korassaultrifle.schoolalarm

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import java.text.Collator
import java.time.LocalDate
import java.util.Locale

/** 체중 재기의 link. 예전 앱은 이걸로 끝나는 웹 주소를 열었고, 지금은 앱 안에서 바로 넣어요 */
const val WEIGHT = "#weight"

/** 일정을 누르면 바로 여는 것. 앱에서 고른 앱, 폰에 깔려 있는 앱(apps), 주소(link) 차례로 봐요 */
object Open {
    private const val APP = "app:"
    private const val CHROME = "com.android.chrome"

    /** 이름, 큰 단추에 적는 말, 여는 곳 */
    class Target(val name: String, val button: String, val link: String)

    fun of(ctx: Context, item: Item): Target? {
        if (item.link.endsWith(WEIGHT)) return Target("체중", "체중 넣기", WEIGHT)
        for (app in listOfNotNull(Store.opens(ctx)[item.name]) + item.apps) {
            val name = find(ctx, app)?.loadLabel(ctx.packageManager) ?: continue
            return Target("$name", "$name 열기", APP + app)
        }
        if (item.link.isEmpty()) return null
        val name = item.opens.ifEmpty { "링크" }
        return Target(name, "$name 열기", item.link)
    }

    /** 지금 할 일을 바로 시작하는 단추. 오늘 체중을 이미 넣었으면 없어요 */
    fun now(ctx: Context, live: Item?): Target? =
        live?.let { of(ctx, it) }?.takeIf { it.link != WEIGHT || LocalDate.now() !in Store.weights(ctx).all }

    /** 열었으면 true */
    fun go(ctx: Context, link: String): Boolean {
        if (!link.startsWith(APP)) return owner(ctx, link)?.let { start(ctx, view(link).setComponent(it)) } == true || browse(ctx, link)
        val at = find(ctx, link.removePrefix(APP))?.activityInfo ?: return false
        return start(ctx, launcher().setComponent(ComponentName(at.packageName, at.name)).addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
    }

    /** 크롬으로 먼저 열어요. 그동안 적은 기록이 크롬에 있어서요 */
    fun browse(ctx: Context, link: String): Boolean = start(ctx, view(link).setPackage(CHROME)) || start(ctx, view(link))

    /** 폰에 깔린 앱의 이름과 시작 화면. 가나다순 */
    fun apps(ctx: Context): List<Pair<String, ResolveInfo>> {
        val pm = ctx.packageManager
        val order = Collator.getInstance(Locale.KOREAN)
        return pm.queryIntentActivities(launcher(), 0)
            .filter { it.activityInfo.packageName != ctx.packageName }
            .map { it.loadLabel(pm).toString() to it }
            .sortedWith { a, b -> order.compare(a.first, b.first) }
    }

    private fun launcher() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    private fun view(link: String) = Intent(Intent.ACTION_VIEW, Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE)

    /** 깔려 있는 앱의 시작 화면. app은 "꾸러미"나, 앱에서 고른 "꾸러미/화면" */
    private fun find(ctx: Context, app: String): ResolveInfo? {
        val pm = ctx.packageManager
        val exact = ComponentName.unflattenFromString(app)?.let { pm.queryIntentActivities(launcher().setComponent(it), 0).firstOrNull() }
        return exact ?: pm.queryIntentActivities(launcher().setPackage(app.substringBefore('/')), 0).firstOrNull()
    }

    /** 이 주소만 맡는 앱. 홈 화면에 추가한 「루틴」 같은 웹앱이나 유튜브예요. 아무 주소나 여는 브라우저는 빼요 */
    private fun owner(ctx: Context, link: String): ComponentName? {
        fun can(url: String) = ctx.packageManager.queryIntentActivities(view(url), PackageManager.MATCH_ALL).map { it.activityInfo }
        val browsers = can("https://example.com/").map { it.packageName }.toSet()
        return can(link).firstOrNull { it.exported && it.packageName !in browsers && it.packageName != ctx.packageName }
            ?.let { ComponentName(it.packageName, it.name) }
    }

    private fun start(ctx: Context, intent: Intent): Boolean = try {
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

/** 일정을 누르면 열 앱을 고르는 창. 폰에 깔린 앱이 다 나와요 */
class AppSheet(app: MainActivity, private val item: Item, private val day: LocalDate) : Sheet(app) {
    private var all = emptyList<Pair<String, ResolveInfo>>()

    private val rows = object : BaseAdapter() {
        override fun getCount() = all.size
        override fun getItem(at: Int) = all[at]
        override fun getItemId(at: Int) = at.toLong()

        override fun getView(at: Int, old: View?, parent: ViewGroup): View {
            val (name, one) = all[at]
            val icon = ImageView(app).apply {
                setImageDrawable(one.loadIcon(app.packageManager))
                layoutParams = LinearLayout.LayoutParams(app.dp(38), app.dp(38))
            }
            return app.row(icon, app.name(name)).apply {
                minimumHeight = app.dp(56)
                pressRow { choose(ComponentName(one.activityInfo.packageName, one.activityInfo.name).flattenToShortString()) }
            }
        }
    }

    init {
        body.addView(app.label("무엇을 열까요?", 22f, weight = 700).apply { letterSpacing = -0.02f }, app.wide(top = 4, side = 12))
        body.addView(app.label("${item.name} 시간에 한 번에 열려요", 15f, app.getColor(R.color.muted)), app.wide(top = 5, side = 12).apply { bottomMargin = app.dp(8) })
        body.addView(ListView(app).apply {
            adapter = rows
            divider = null
            selector = ColorDrawable(0)
            isVerticalScrollBarEnabled = false
        }, LinearLayout.LayoutParams(MATCH_PARENT, app.resources.displayMetrics.heightPixels / 2))
        if (item.name in Store.opens(app)) body.addView(
            app.cta("처음 것으로 되돌리기", 0, app.getColor(R.color.muted), size = 15f, height = 44) { choose(null) },
            app.wide(top = 6, side = 8),
        )
        Thread { // 앱이 많으면 이름을 읽는 데 조금 걸려요
            val found = Open.apps(app)
            app.runOnUiThread { all = found; rows.notifyDataSetChanged() }
        }.start()
    }

    private fun choose(to: String?) {
        Store.setOpen(app, item, to)
        Alarms.reschedule(app) // 위젯의 단추도 바꿔요
        app.redraw()
        app.openItem(item, day)
    }
}
