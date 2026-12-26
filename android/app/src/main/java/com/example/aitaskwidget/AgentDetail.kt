package com.example.aitaskwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.*
import android.widget.RemoteViews

private const val ALL = "overview"
private const val BACK = "back"

class WidgetNavigation : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra("widget",0)
        val manager = AppWidgetManager.getInstance(context)
        if (manager.getAppWidgetInfo(id)?.provider != ComponentName(context,TaskWidgetProvider::class.java)) return
        val prefs = context.getSharedPreferences("widget_pages",0)
        if (intent.action in BoardTabs.pages) prefs.edit().putString("tab$id",intent.action).apply()
        val selection = when (intent.action) {
            in BoardTabs.pages -> null
            BACK -> null
            ALL -> ""
            else -> intent.getStringExtra("agentKey") ?: return
        }
        context.getSharedPreferences("widget_pages",0).edit().putString(id.toString(),selection).apply()
        TaskWidgetProvider().render(context,manager,intArrayOf(id))
    }
}

fun RemoteViews.navigation(context: Context,id: Int,rows: List<Task>,summary: String, tasks:List<Task> = emptyList()) {
    val prefs = context.getSharedPreferences("widget_pages",0)
    val tab = prefs.getString("tab$id",null) ?: "home"
    val now = java.time.Instant.now()
    val review = BoardTabs.entries("review",rows,tasks,now)
    val page = prefs.getString(id.toString(),null)
    val agent = rows.singleOrNull { it.key == page && page != null }
    val overview = page == "" && rows.isNotEmpty()
    val nested = overview || agent != null
    if (!nested && page != null) prefs.edit().remove(id.toString()).apply()
    fun action(name:String, flags:Int = PendingIntent.FLAG_IMMUTABLE) =
        PendingIntent.getBroadcast(context,id,Intent(context,WidgetNavigation::class.java)
            .setAction(name).putExtra("widget",id),flags or PendingIntent.FLAG_UPDATE_CURRENT)
    val labels = listOf("전체","검토 ${review.size}","오늘","한도","성과")
    listOf(R.id.home,R.id.review,R.id.today,R.id.limits,R.id.stats).forEachIndexed { i,view ->
        val active = tab == BoardTabs.pages[i]
        setTextViewText(view,labels[i])
        setTextColor(view,if(active) 0xFF72F4CC.toInt() else 0xFFDFE4F0.toInt())
        setInt(view,"setBackgroundColor",if(active) 0x262AEAC0 else 0)
        setOnClickPendingIntent(view,action(BoardTabs.pages[i]))
    }
    setViewVisibility(R.id.tabs,if(nested) android.view.View.GONE else android.view.View.VISIBLE)
    setViewVisibility(R.id.live,if(nested) android.view.View.VISIBLE else android.view.View.GONE)
    if (!nested) setTextViewText(R.id.legend,when(tab) {
        "stats" -> "완료일 기준 · 월요일 시작 · 지난주 전체 대비 · KST"
        "limits" -> "잔여 한도 · 초기화까지 남은 시간"
        "review" -> "검토 대기 ${review.size}건 · 담당자를 눌러 상세 보기"
        "today" -> {
            val slots = BoardTabs.entries(tab,rows,tasks,now)
            val next = slots.mapNotNull { BoardTabs.time(it.scheduledAt) }.firstOrNull { it > now }
            if (next == null) "오늘 일정 ${slots.size}건 · KST" else "다음 일정까지 "+BoardTabs.span(next.epochSecond-now.epochSecond)
        }
        else -> TaskPresentation.totals(rows,now)
    })
    setTextViewText(R.id.heading,if (nested) "‹  목록" else context.getString(R.string.widget_title))
    setOnClickPendingIntent(R.id.heading,action(if (nested) BACK else ALL))
    setOnClickPendingIntent(R.id.live,action(if (nested) BACK else ALL))
    setPendingIntentTemplate(R.id.task_list,action("select",PendingIntent.FLAG_MUTABLE))
    setViewVisibility(R.id.task_list,if (agent == null) android.view.View.VISIBLE else android.view.View.GONE)
    setViewVisibility(R.id.work_list,if (agent == null) android.view.View.GONE else android.view.View.VISIBLE)
    val service = Intent(context,Rows::class.java)
    service.data = android.net.Uri.Builder().scheme("aitasks").authority(if (overview) "overview" else tab)
        .appendPath(id.toString()).build()
    setRemoteAdapter(R.id.task_list,Intent(service))
    setTextViewText(R.id.live,when {
        agent != null -> "${agent.agent}  ·  ${ActivityStatus.present(agent.activity).status}"
        overview -> "전체 업무 현황 · 이름을 눌러 상세 보기"
        else -> TaskPresentation.totals(rows)
    })
    if (overview) setTextViewText(R.id.legend,summary)
    if (agent != null) {
        service.data = service.data!!.buildUpon().authority("work").appendQueryParameter("key",agent.key).build()
        setRemoteAdapter(R.id.work_list,Intent(service))
        setPendingIntentTemplate(R.id.work_list,PendingIntent.getActivity(context,id,
            Intent(context,MainActivity::class.java).setAction("openTask"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE))
        setTextViewText(R.id.legend,agent.counts.ifBlank { "업무 없음" })
    }
}
