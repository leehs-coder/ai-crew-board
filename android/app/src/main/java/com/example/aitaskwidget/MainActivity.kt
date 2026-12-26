package com.example.aitaskwidget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.*
import android.net.Uri
import android.os.Bundle
import android.widget.*
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.util.concurrent.Executors

private val queue = Executors.newSingleThreadExecutor()
private fun Context.settings() = getSharedPreferences("task_snapshot", Context.MODE_PRIVATE)

private fun Context.drawWidgets() {
    val manager = AppWidgetManager.getInstance(this)
    TaskWidgetProvider().render(this, manager,
        manager.getAppWidgetIds(ComponentName(this, TaskWidgetProvider::class.java)))
}

private fun Context.request(start: Boolean): String {
    val prefs = settings()
    val base = prefs.getString("base", "")!!
    val conn = URL(base + if (start) "/start" else "/tasks").openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 3000
        conn.readTimeout = 5500
        conn.requestMethod = if (start) "POST" else "GET"
        conn.setRequestProperty("Authorization","Bearer " + prefs.getString("key",""))
        when (conn.responseCode) {
            200 -> return conn.inputStream.bufferedReader().use { it.readText() }
            401 -> error("Notion 연결 필요")
            403 -> error("연결 키 확인 필요")
            503 -> error("서버 설정 필요")
            else -> error("Notion 접근 권한 확인 필요")
        }
    } finally { conn.disconnect() }
}

private fun Context.sync(): String {
    settings().edit().putLong("lastAttempt",System.currentTimeMillis()).apply()
    val manager = AppWidgetManager.getInstance(this)
    val ids = manager.getAppWidgetIds(ComponentName(this,TaskWidgetProvider::class.java))
    manager.partiallyUpdateAppWidget(ids,RemoteViews(packageName,R.layout.task_widget).apply {
        setViewVisibility(R.id.refresh,android.view.View.GONE)
        setViewVisibility(R.id.spinner,android.view.View.VISIBLE)
    })
    val failure = try {
        val store = TaskSnapshotStore(this)
        val old = (store.read() as? SnapshotRead.Ready)?.snapshot
        check(store.saveCompleteJson(request(false))) { "응답 형식 오류" }
        runCatching {
            val fresh = (store.read() as SnapshotRead.Ready).snapshot
            if (old != null) notifyChanges(old,fresh)
        }
        null
    } catch (e: Exception) { if (e is IllegalStateException) e.message ?: "조회 실패" else "네트워크 오류" }
    settings().edit().putString("error",failure).apply()
    drawWidgets()
    return failure ?: "갱신 완료"
}

internal fun Context.shouldRefresh(): Boolean {
    val power = getSystemService(android.os.PowerManager::class.java) ?: return false
    val lock = getSystemService(android.app.KeyguardManager::class.java) ?: return false
    val prefs = settings()
    return power.isInteractive && !power.isPowerSaveMode && !lock.isKeyguardLocked &&
        prefs.contains("json") && System.currentTimeMillis() - prefs.getLong("lastAttempt",0) >= 300_000L &&
        AppWidgetManager.getInstance(this).getAppWidgetIds(ComponentName(this, TaskWidgetProvider::class.java)).isNotEmpty()
}

internal fun runRefresh(context: Context, pending: BroadcastReceiver.PendingResult, automatic: Boolean) {
    val app = context.applicationContext
    queue.execute {
        try {
            if (!automatic || app.shouldRefresh()) app.sync()
        } finally { pending.finish() }
    }
}

class Refresh : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        runRefresh(context, goAsync(), automatic = false)
    }
}

private fun Context.launchers() = packageManager.queryIntentActivities(
    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0
).filter { it.activityInfo.packageName != packageName }

fun Context.dotsIntent(): Intent? {
    val saved = getSharedPreferences("shortcuts",0).getString("dots",null)
    val app = launchers().let { apps ->
        apps.find { it.activityInfo.packageName == saved } ?:
            apps.singleOrNull { it.loadLabel(packageManager).toString().equals("Dots",true) }
    } ?: return null
    return packageManager.getLaunchIntentForPackage(app.activityInfo.packageName)
}

class MainActivity : Activity() {
    @Deprecated("Android activity result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == UpdateManager.INSTALL_SETTINGS) UpdateManager.onInstallSettingsReturn(this)
    }

    private fun chooseDots() {
        val apps = launchers().sortedBy { it.loadLabel(packageManager).toString().lowercase() }
        val names = apps.map { it.loadLabel(packageManager) }.toTypedArray()
        android.app.AlertDialog.Builder(this).setTitle("Dots로 열 앱 선택")
            .setItems(names) { _, index ->
                getSharedPreferences("shortcuts",0).edit()
                    .putString("dots",apps[index].activityInfo.packageName).apply()
                drawWidgets()
                dotsIntent()?.let { startActivity(it) }
            }.show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == "openTask") {
            val uri = intent.getStringExtra("url")?.let(Uri::parse)
            if (uri?.scheme == "https" && uri.host in listOf("www.notion.so","notion.so","app.notion.com","www.notion.com","notion.com")) {
                startActivity(Intent(Intent.ACTION_VIEW,uri))
                finish()
                return
            }
        }
        val prefs = settings()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44,140,44,100)
        }
        fun label(value:String, size:Float) = TextView(this).apply {
            text = value
            textSize = size
            setPadding(0,20,0,20)
            layout.addView(this)
        }
        label("AI 업무 현황",26f)
        label("개인 Worker 주소와 연결 키를 입력하세요. Notion에서 Agent Tasks 접근을 허용한 뒤 돌아와 새로고침하세요.",15f)
        val host = EditText(this).apply {
            hint = "https://ai-task-widget.…workers.dev"
            setText(prefs.getString("base",""))
            setSingleLine()
            layout.addView(this)
        }
        val secret = EditText(this).apply {
            hint = "연결 키 (저장된 키는 생략 가능)"
            inputType = 129
            isSaveEnabled = false
            layout.addView(this)
        }
        val message = label(prefs.getString("error",null) ?: "",15f)
        fun agentStatus(): String {
            val snapshot = (TaskSnapshotStore(this).read() as? SnapshotRead.Ready)?.snapshot
                ?: return "에이전트 한도 · 아직 확인된 정보 없음"
            val failure = settings().getString("error",null)?.let { "조회 실패 · 마지막 확인 정보\n" }.orEmpty()
            val rows = TaskPresentation.dashboard(snapshot.tasks,snapshot.agents,snapshot.agentLimits,
                if (prefs.getString("error",null) == null && snapshot.activityError == null) snapshot.activities else emptyList()).rows
            return failure + rows.joinToString("\n\n") {
                val activity = ActivityStatus.present(it.activity)
                "${it.agent} · 업무 ${it.status}\n${if (it.quota?.resting == true) "한도 휴식 · " else ""}${TaskPresentation.quotaDetail(it.quota)}\n활동 ${activity.status} · ${activity.path} · ${activity.summary}\n${activity.detail}"
            }
        }
        val limitStatus = label(agentStatus(),14f)
        fun action(name:String, block:()->Unit) {
            layout.addView(Button(this).apply { text=name; setOnClickListener { block() } })
        }
        action("Notion 연결") {
            val base = host.text.toString().trim().trimEnd('/')
            val same = base == prefs.getString("base","")
            val key = secret.text.toString().trim().ifEmpty { if (same) prefs.getString("key","")!! else "" }
            if (!Regex("https://[a-z0-9-]+[.][a-z0-9-]+[.]workers[.]dev").matches(base) || key.length < 32) {
                message.text="workers.dev 주소와 32자 이상 키를 확인하세요"
                return@action
            }
            secret.text.clear()
            message.text="연결 중…"
            queue.execute {
                val changes = prefs.edit()
                if (!same || key != prefs.getString("key","")) changes.clear()
                changes.putString("base",base).putString("key",key).apply()
                drawWidgets()
                try {
                    val uri = Uri.parse(JSONObject(request(true)).getString("url"))
                    require(uri.scheme=="https" && uri.host=="api.notion.com")
                    runOnUiThread {
                        message.text="승인 후 업무 새로고침을 눌러 주세요"
                        limitStatus.text=agentStatus()
                        startActivity(Intent(Intent.ACTION_VIEW,uri))
                    }
                } catch (e:Exception) {
                    runOnUiThread { message.text=if(e is IllegalStateException) e.message else "연결 실패 · 주소와 네트워크 확인" }
                }
            }
        }
        action("업무 새로고침") {
            message.text="조회 중…"
            queue.execute {
                val result=if(prefs.contains("base")) sync() else "먼저 Notion을 연결하세요"
                runOnUiThread { message.text=result; limitStatus.text=agentStatus() }
            }
        }
        action("기기에서 연결 정보 지우기") {
            queue.execute {
                prefs.edit().clear().apply()
                drawWidgets()
                runOnUiThread { host.text.clear(); secret.text.clear(); message.text="기기 데이터 삭제 완료"; limitStatus.text=agentStatus() }
            }
        }
        action("Dots 바로가기 앱 선택") { chooseDots() }
        val updateStatus = label("앱 업데이트",15f)
        action("앱 업데이트 확인") { UpdateManager.checkForeground(this, updateStatus, true) }
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            action("알림 권한 허용") { requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 4781) }
        }
        layout.addView(TextView(this).apply { text="업무 알림 · 동기화 시 감지 · 22~08시(KST) 무음" })
        TaskPresentation.labels.forEach { (key,label) ->
            layout.addView(CheckBox(this).apply {
                text = label
                isChecked = settings().getBoolean("notify$key",false)
                setOnCheckedChangeListener { _,on -> settings().edit().putBoolean("notify$key",on).apply() }
            })
        }
        setContentView(ScrollView(this).apply { addView(layout) })
        UpdateManager.schedule(this)
        if (intent.action == "chooseDots") chooseDots()
        else UpdateManager.checkForeground(this, updateStatus, false)
    }
}
