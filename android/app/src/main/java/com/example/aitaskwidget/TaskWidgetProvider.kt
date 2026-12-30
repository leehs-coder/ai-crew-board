package com.example.aitaskwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import java.text.DateFormat
import java.util.Date
import android.widget.RemoteViews

private fun legend() = android.text.SpannableStringBuilder().apply {
    listOf(TaskPresentation.ACTIVE to "진행", "실행 대기" to "실행 대기",
        "검토 대기" to "검토", TaskPresentation.PLAN to "예약·정기",
        "보류" to "보류", "업무 없음" to "없음", "분류 미확인" to "미확인").forEach { (status, label) ->
        if (isNotEmpty()) append("  ")
        append("●", android.text.style.ForegroundColorSpan(TaskPresentation.statusColor(status)), 33)
        append(" $label")
    }
}

class TaskWidgetProvider : AppWidgetProvider() {
    override fun onDeleted(context:Context, ids:IntArray) {
        context.getSharedPreferences("widget_pages",0).edit().apply {
            ids.forEach { remove(it.toString()); remove("tab$it") }
        }.apply()
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context,manager,ids)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: android.os.Bundle) {
        render(context,manager,intArrayOf(id))
    }

    fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val setup = PendingIntent.getActivity(
                context, id, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val views = RemoteViews(context.packageName, R.layout.task_widget).apply {
                setViewVisibility(R.id.spinner, android.view.View.GONE)
                setViewVisibility(R.id.refresh, android.view.View.VISIBLE)
                val prefs = context.getSharedPreferences("task_snapshot", Context.MODE_PRIVATE)
                val failure = prefs.getString("error",null)
                val refresh = PendingIntent.getBroadcast(context,id,Intent(context,Refresh::class.java),PendingIntent.FLAG_IMMUTABLE)
                setOnClickPendingIntent(R.id.refresh, if (prefs.contains("json")) refresh else setup)
                val dots = context.dotsIntent() ?: Intent(context,MainActivity::class.java).setAction("chooseDots")
                setOnClickPendingIntent(R.id.dots, PendingIntent.getActivity(context,id,dots,PendingIntent.FLAG_IMMUTABLE))
                setOnClickPendingIntent(R.id.message, setup)
                setTextViewText(R.id.legend,legend())
                val snapshot = (TaskSnapshotStore(context).read() as? SnapshotRead.Ready)?.snapshot
                val message = if (snapshot == null) {
                    navigation(context,id,emptyList(),"")
                    failure ?: context.getString(R.string.not_connected)
                }
                else {
                    val dashboard = TaskPresentation.dashboard(snapshot.tasks,snapshot.agents,snapshot.agentLimits,snapshot.activities)
                    val rows = if (failure == null && snapshot.activityError == null) dashboard.rows
                        else dashboard.rows.map { it.copy(activity=null) }
                    navigation(context,id,rows,dashboard.summary,snapshot.tasks)
                    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(snapshot.fetchedAt))
                    val error = (failure ?: snapshot.activityError)?.let { "실패 · $it · " }.orEmpty()
                    "${error}$time 기준"
                }
                setTextViewText(R.id.message, message)
            }
            manager.updateAppWidget(id, views)
            manager.notifyAppWidgetViewDataChanged(id,R.id.task_list)
            manager.notifyAppWidgetViewDataChanged(id,R.id.work_list)
        }
        val snapshot = (TaskSnapshotStore(context).read() as? SnapshotRead.Ready)?.snapshot
        val alarm = context.getSystemService(android.app.AlarmManager::class.java)
        val pending = PendingIntent.getBroadcast(context,0,Intent(context,ActivityExpiry::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        alarm.cancel(pending)
        val now = java.time.Instant.now()
        val deadlines = snapshot?.activities.orEmpty().mapNotNull { ActivityStatus.nextTransition(it,now) }.toMutableList()
        val pages = context.getSharedPreferences("widget_pages",0)
        val tabs = manager.getAppWidgetIds(android.content.ComponentName(context,TaskWidgetProvider::class.java))
            .map { pages.getString("tab$it","home") }
        if ("today" in tabs) {
            snapshot?.tasks?.mapNotNull { BoardTabs.time(it.scheduledAt) }?.filter { it > now }?.let { deadlines.addAll(it) }
        }
        if ("limits" in tabs) snapshot?.agentLimits?.mapNotNull { BoardTabs.time(it.resetAt) }
            ?.filter { it > now }?.let { deadlines.addAll(it) }
        snapshot?.done?.mapNotNull { BoardTabs.time(it.at)?.plusSeconds(300) }
            ?.filter { it > now && it <= now.plusSeconds(300) }?.let { deadlines.addAll(it) }
        if (deadlines.isNotEmpty()) deadlines.add(now.plusSeconds(300))
        if ("stats" in tabs || "today" in tabs) deadlines.add(now.atZone(BoardTabs.kst).toLocalDate().plusDays(1).atStartOfDay(BoardTabs.kst).toInstant())
        deadlines.minOrNull()?.let {
            if (ids.isNotEmpty()) alarm.set(android.app.AlarmManager.RTC, it.toEpochMilli(), pending)
        }
    }
}

class ActivityExpiry : android.content.BroadcastReceiver() {
    override fun onReceive(context:Context, intent:Intent) {
        val manager = AppWidgetManager.getInstance(context)
        TaskWidgetProvider().render(context,manager,manager.getAppWidgetIds(android.content.ComponentName(context,TaskWidgetProvider::class.java)))
    }
}

class Sprites(private val resources: android.content.res.Resources) {
    private val party = listOf("뮤즈","닷","키링","큐","피클","막둥이")
    private val sheet by lazy {
        // Key out only the dark violet backdrop, retaining black sprite outlines.
        val bitmap = BitmapFactory.decodeResource(resources,R.drawable.party,
            BitmapFactory.Options().apply { inMutable = true })
        val line = IntArray(bitmap.width)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(line,0,line.size,0,y,line.size,1)
            for (x in line.indices) {
                val c = line[x]
                if (android.graphics.Color.red(c) < 30 && android.graphics.Color.green(c) < 14 &&
                    android.graphics.Color.blue(c) in 32..70) line[x] = 0
            }
            bitmap.setPixels(line,0,line.size,0,y,line.size,1)
        }
        bitmap
    }

    fun frames(task: Task, status: String, celebrate:Boolean=false): List<Bitmap> {
        val index = party.indexOf(task.agent)

        val sprite = if (index >= 0) index else task.agent.hashCode().mod(party.size)
        val source = Rect(0,0,512,424).apply { offset(sprite%3*512, if(sprite<3) 0 else 494) }
        val low = (task.quota?.remaining ?: 100.0) <= 20
        val frames = if (status == "확인 불가" && !celebrate && !low) 1 else 4
        return List(frames) { step ->
            val bitmap = Bitmap.createBitmap(108,108,Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            val sleeping = status == "휴식 중"
            val beat = listOf(0,1,2,1)[step]
            val lift = if (celebrate && !sleeping) beat*6 else when(status) {
                "작업 중" -> if (step % 2 == 0) 0 else 5
                "채팅 중" -> listOf(0,4,7,4)[step]
                "응답 대기" -> if (step < 2) 0 else 2
                "휴식 중" -> if (step < 2) 0 else 2
                else -> 0
            }
            canvas.save()
            if (sleeping) canvas.rotate(-22f,48f,60f)
            val direction = if (sprite%2 == 0) 1 else -1
            if (status == "채팅 중") canvas.rotate(direction*(beat-1)*7f,54f,80f)
            if (status == "응답 대기") canvas.scale(1f,1f+beat*.035f,54f,96f)
            if (task.key == "Vooy" || task.agent == "부이") {
                // A distinct pixel-art robot; the shared overlays below convey actual activity.
                fun pixel(x:Int,y:Int,w:Int,h:Int,color:Long) {
                    paint.color = color.toInt()
                    canvas.drawRect(x.toFloat(), (y-lift).toFloat(), (x+w).toFloat(), (y+h-lift).toFloat(), paint)
                }
                pixel(48,12,12,12,0xff26304b); pixel(51,6,6,8,0xffffd277)
                pixel(18,28,72,56,0xff26304b); pixel(24,22,60,62,0xff26304b)
                pixel(24,30,60,46,0xff69d9c7); pixel(30,24,48,54,0xff69d9c7)
                pixel(32,40,44,22,0xff334566); pixel(38,46,8,8,0xfff8f2db); pixel(62,46,8,8,0xfff8f2db)
                pixel(35,78,38,16,0xfff2bb6f); pixel(28,92,20,7,0xff26304b); pixel(60,92,20,7,0xff26304b)
                paint.color = android.graphics.Color.WHITE
            } else canvas.drawBitmap(sheet,source,Rect(0,12-lift,108,102-lift),paint)
            canvas.restore()
            fun box(x:Int,y:Int,w:Int,h:Int,color:Long) {
                paint.color = color.toInt()
                canvas.drawRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),paint)
            }
            val ink = 0xff212841
            val mint = 0xff70fadc
            val paper = 0xfff5f1df
            when(status) {
                "작업 중" -> {
                    box(49,65,51,33,ink)
                    box(53,69,43,23,0xff416592)
                    box(57,74,10+beat*9,4,mint)
                    box(57,82,20,4,paper)
                    box(41,97,64,6,paper)
                    box(37,85+step%2*6,11,8,0xffffc578)
                }
                "채팅 중" -> {
                    box(60,4,45,24,paper)
                    box(65,25,9,9,paper)
                    repeat(3) { box(66+12*it,if(it==step) 9 else 15,6,6,ink) }
                    box(4+beat*5,51-beat*4,13,15,0xffffc578)
                }
                "응답 대기" -> {
                    val y = 64-beat*3
                    box(67,y,33,40,paper)
                    repeat(3) { box(72+step%2*3,y+7+it*9,20,4,0xff7464bf) }
                }
                "휴식 중" -> {
                    box(9,78-beat,90,25,0xff6053ae)
                    box(9,75-beat,90,7,0xffc4bcff)
                    repeat(4) { box(19+it*20,87-beat,7,7,paper) }
                    paint.textSize = 28f
                    canvas.drawText("z",74f,36f-step*5,paint)
                }
            }
            if (low) {
                box(10,18+step*5,5,7,0xff64dfff)
                box(7,24+step*5,11,8,0xff64dfff)
            }
            if (celebrate) for(x in listOf(22,87)) {
                box(x-8,42-beat*8,20,4,0xffffdf66)
                box(x,34-beat*8,4,20,0xffffdf66)
            }
            bitmap
        }
    }
}

fun gaugeColor(percent: Double) = when {
    percent < 20 -> 0xFFFF8278.toInt()
    percent < 50 -> 0xFFFFCF65.toInt()
    else -> 0xFF65F1CA.toInt()
}

fun gauge(percent: Double): Bitmap {
    val result = Bitmap.createBitmap(120,12,Bitmap.Config.ARGB_8888)
    val canvas = Canvas(result)
    val paint = Paint()
    repeat(10) { i ->
        val x = i*12f
        paint.color = 0xFF434A60.toInt()
        canvas.drawRect(x,0f,x+10,12f,paint)
        paint.color = gaugeColor(percent)
        canvas.drawRect(x,0f,x+(percent.toFloat()-i*10).coerceIn(0f,10f),12f,paint)
    }
    return result
}

class Rows : android.widget.RemoteViewsService() {
    private val sprites by lazy { Sprites(resources) }
    private fun profile(row:Task) = RemoteViews(packageName,R.layout.profile).apply {
        val a = ActivityStatus.present(row.activity)
        removeAllViews(R.id.avatar)
        sprites.frames(row,a.status).forEach { bitmap ->
            addView(R.id.avatar,RemoteViews(packageName,R.layout.pose).apply { setImageViewBitmap(R.id.pose,bitmap) })
        }
        setTextViewText(R.id.bio,listOfNotNull(
            a.summary.takeIf { it.isNotBlank() }?.let(TaskPresentation::clean),
            a.path.takeUnless { it == "경로 미확인" },row.activity?.source,
            a.detail.substringBefore(" · "),if (row.quota?.resting == true) "한도 휴식" else null,
            TaskPresentation.quotaDetail(row.quota)
        ).joinToString("\n"))
        val remaining = row.quota?.remaining
        setViewVisibility(R.id.meter,if (remaining == null) android.view.View.GONE else android.view.View.VISIBLE)
        remaining?.let { setImageViewBitmap(R.id.meter,gauge(it)) }
    }

    override fun onGetViewFactory(intent: Intent) = object : RemoteViewsFactory {
        private val widgetId = intent.data?.lastPathSegment?.toIntOrNull() ?: 0
        private val key = intent.data?.getQueryParameter("key")
        private val tab = intent.data?.authority ?: "home"
        private val overview = tab == "overview"
        private var snapshot:TaskSnapshot? = null
        private var work = emptyList<Task>()
        private var rows = emptyList<Task>()
        override fun onCreate() = onDataSetChanged()
        override fun onDestroy() { rows = emptyList() }
        override fun onDataSetChanged() {
            val state = TaskSnapshotStore(applicationContext).read() as? SnapshotRead.Ready
            val error = getSharedPreferences("task_snapshot", Context.MODE_PRIVATE).getString("error",null)
            snapshot = state?.snapshot
            rows = state?.snapshot?.let { TaskPresentation.dashboard(it.tasks,it.agents,it.agentLimits,if (error == null && it.activityError == null) it.activities else emptyList()).rows }.orEmpty()
            if (key == null) rows = BoardTabs.entries(tab,rows,state?.snapshot?.tasks.orEmpty(),java.time.Instant.now())
            if (key != null) {
                rows = rows.filter { it.key == key }
                work = if (rows.isEmpty()) emptyList() else TaskPresentation.workFor(state!!.snapshot.tasks,key)
            }
        }
        override fun getCount() = if (key == null && rows.isEmpty()) 1 else rows.size + work.size
        override fun getViewTypeCount() = 3
        override fun hasStableIds() = false
        override fun getItemId(position: Int) = position.toLong()
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewAt(position: Int): RemoteViews? {
            if (key != null) {
                val agent = rows.singleOrNull() ?: return null
                if (position == 0) return profile(agent)
                val card = work.getOrNull(position-1) ?: return null
                return RemoteViews(packageName,R.layout.work_item).apply {
                    val uri = card.url?.let(android.net.Uri::parse)
                    val linked = uri?.scheme == "https" && uri.host in setOf("notion.so","www.notion.so","app.notion.com","notion.com","www.notion.com")
                    setTextViewText(R.id.work,"${card.status}  ·  ${TaskPresentation.clean(card.title)}" + if (linked) "   Notion ↗" else "")
                    if (linked) setOnClickFillInIntent(R.id.work,Intent().putExtra("url",card.url))
                }
            }
            if (rows.isEmpty()) return RemoteViews(packageName,R.layout.work_item).apply {
                setTextViewText(R.id.work,when(tab) {
                    "review" -> "검토 대기 중인 업무가 없습니다"
                    "today" -> "오늘 날짜와 시각이 지정된 일정이 없습니다"
                    else -> "표시할 에이전트가 없습니다"
                })
            }
            val task = rows.getOrNull(position) ?: return null
            return RemoteViews(packageName,R.layout.task_row).apply {
                val opts = AppWidgetManager.getInstance(applicationContext).getAppWidgetOptions(widgetId)
                val landscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                val height = opts.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 360)
                val width = opts.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 340)
                val h = maxOf(TaskPresentation.rowHeight(rows.size,height-110-rows.size), kotlin.math.ceil(39 * resources.configuration.fontScale).toInt())
                val font = if (width < 310 || h < 38) 12f else if (rows.size <= 4) 15f else 13f
                val dp = android.util.TypedValue.COMPLEX_UNIT_DIP
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    setViewLayoutHeight(R.id.row,h.toFloat(),dp)
                    val size = minOf(h-2,if(width < 310) 42 else 64).toFloat()
                    setViewLayoutHeight(R.id.avatar,size,dp)
                    setViewLayoutWidth(R.id.avatar,size,dp)
                }
                listOf(R.id.agent,R.id.title).forEach { setTextViewTextSize(it,android.util.TypedValue.COMPLEX_UNIT_SP,font) }
                val activity = ActivityStatus.present(task.activity)
                val (primary,secondary) = TaskPresentation.lines(task,activity)
                removeAllViews(R.id.avatar)
                val recent = snapshot?.done.orEmpty().any {
                    it.agent == task.key && BoardTabs.time(it.at)?.let { t ->
                        java.time.Duration.between(t,java.time.Instant.now()).seconds in 0..299
                    } == true
                }
                sprites.frames(task,activity.status,recent).forEach { bitmap ->
                    addView(R.id.avatar,RemoteViews(packageName,R.layout.pose).apply { setImageViewBitmap(R.id.pose,bitmap) })
                }
                val detail = Intent().putExtra("agentKey",task.key)
                listOf(R.id.bar,R.id.title,R.id.avatar,R.id.agent,R.id.activity,R.id.quota,R.id.meter).forEach {
                    setOnClickFillInIntent(it,detail)
                }
                val remaining = task.quota?.remaining
                setViewVisibility(R.id.meter,if (remaining == null) android.view.View.GONE else android.view.View.VISIBLE)
                remaining?.let { setImageViewBitmap(R.id.meter,gauge(it)) }
                setTextColor(R.id.quota,gaugeColor(remaining ?: 100.0))
                setTextViewText(R.id.agent,task.agent)
                val percent = TaskPresentation.percent(task.quota).takeUnless { it == "미확인" }
                val quota = if (task.quota?.resting == true) "휴식" + (percent?.let { " $it" } ?: "") else percent
                setViewVisibility(R.id.quota,if (quota == null) android.view.View.GONE else android.view.View.VISIBLE)
                setTextViewText(R.id.quota,quota.orEmpty())
                setTextViewText(R.id.title,primary)
                val now = java.time.Instant.now()
                val age = BoardTabs.time(task.activity?.checkedAt)?.let { BoardTabs.span(now.epochSecond-it.epochSecond) }
                val line = if (age == null || activity.status == "확인 불가") secondary
                    else listOf(activity.status,activity.path,"$age 전").joinToString(" · ")
                setViewVisibility(R.id.activity,android.view.View.VISIBLE)
                setTextViewText(R.id.activity,line)
                setViewVisibility(R.id.bar,android.view.View.GONE)
                setViewVisibility(R.id.status,android.view.View.VISIBLE)
                setTextColor(R.id.title,-1)
                when(tab) {
                    "limits" -> {
                        setViewVisibility(R.id.meter,android.view.View.GONE)
                        if (remaining != null) {
                            setViewVisibility(R.id.bar,android.view.View.VISIBLE)
                            setImageViewBitmap(R.id.bar,gauge(remaining))
                        }
                        val reset = BoardTabs.time(task.quota?.resetAt)
                        val countdown = when {
                            reset == null -> "초기화 시각 미확인"
                            reset <= now -> "초기화 시각 경과 · 새로고침 필요"
                            else -> "초기화까지 "+BoardTabs.span(reset.epochSecond-now.epochSecond)
                        }
                        setTextViewText(R.id.title,if (remaining == null) "한도 미확인" else countdown)
                        setTextViewText(R.id.activity,if (remaining == null) countdown else "")
                        setViewVisibility(R.id.activity,if (remaining == null) android.view.View.VISIBLE else android.view.View.GONE)
                        setTextViewText(R.id.quota,percent ?: "미확인")
                        setViewVisibility(R.id.quota,android.view.View.VISIBLE)
                    }
                    "review" -> setTextViewText(R.id.activity,"검토 대기 · 상세 보기 ›")
                    "today" -> {
                        val at = BoardTabs.time(task.scheduledAt)!!
                        val next = rows.firstOrNull { (BoardTabs.time(it.scheduledAt) ?: now) > now }
                        setTextViewText(R.id.activity,BoardTabs.clock(at)+if(at > now) " · 예정" else " · 예정 시각 경과")
                        setTextColor(R.id.title,if (task === next) 0xFF65F1CA.toInt() else -1)
                    }
                }
                if (tab != "limits") setViewVisibility(R.id.quota,android.view.View.GONE)
                if (tab != "limits") setViewVisibility(R.id.meter,android.view.View.GONE)
                setContentDescription(R.id.activity, "${activity.status} · ${activity.path} · ${activity.summary} · ${activity.detail}")
                setContentDescription(R.id.title, "$primary · ${TaskPresentation.quotaDetail(task.quota)}")
                setTextViewText(R.id.status,"●")
                setContentDescription(R.id.status,task.counts.ifEmpty { task.status ?: "미확인" })
                setTextColor(R.id.status,TaskPresentation.statusColor(task.status))
                if (tab == "limits") setViewVisibility(R.id.status,android.view.View.GONE)
                if (tab == "stats") snapshot?.let {
                    val (main,sub) = Insights.stats(it,task.key.orEmpty(),now)
                    setTextViewText(R.id.title,main)
                    setTextViewText(R.id.activity,sub)
                    setContentDescription(R.id.title,main)
                    setContentDescription(R.id.activity,sub)
                    setViewVisibility(R.id.status,android.view.View.GONE)
                }
                if (overview) setTextViewText(R.id.activity,task.counts.ifBlank { "업무 없음" })
            }
        }
    }
}
