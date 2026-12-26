package com.example.aitaskwidget

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.*

class AgentDetail : Activity() {
    private val sprites by lazy { Sprites(resources) }
    private fun dp(n:Int) = (resources.displayMetrics.density*n).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFinishOnTouchOutside(true)
        window.setBackgroundDrawable(GradientDrawable().apply {
            setColor(0xFF16192A.toInt())
            cornerRadius = dp(24).toFloat()
        })
    }

    private val redraw = Runnable { if (!isFinishing) showBoard() }

    override fun onPause() {
        window.decorView.removeCallbacks(redraw)
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        showBoard()
    }

    private fun showBoard() {
        val data = (TaskSnapshotStore(this).read() as? SnapshotRead.Ready)?.snapshot ?: return finish()
        val failed = data.activityError != null || getSharedPreferences("task_snapshot",0).contains("error")
        val board = TaskPresentation.dashboard(data.tasks,data.agents,data.agentLimits,
            if (failed) emptyList() else data.activities)
        val key = intent.getStringExtra("agentKey")
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18),dp(12),dp(18),dp(18))
        }
        val mint = 0xFF65F1CA.toInt()
        fun label(value:String, size:Float=14f, color:Int=-1) = TextView(this).apply {
            text = value
            textSize = size
            gravity = Gravity.CENTER
            setTextColor(color)
            setPadding(0,dp(5),0,dp(5))
            panel.addView(this,-1,-2)
        }
        fun link(title:String, url:String?) {
            if (!url.isNullOrBlank()) label(title,15f,mint).apply {
                minHeight = dp(44)
                setOnClickListener {
                    startActivity(Intent(this@AgentDetail,MainActivity::class.java)
                        .setAction("openTask").putExtra("url",url))
                }
            }
        }
        label("닫기  ×").apply {
            gravity = Gravity.END
            setOnClickListener { finish() }
        }
        if (key == null) {
            label("전체 업무 현황",21f)
            label(board.summary,15f,mint)
            board.rows.forEach { row ->
                label("${row.agent}  ·  ${row.counts.ifBlank { "업무 없음" }}").setOnClickListener {
                    startActivity(Intent(this,AgentDetail::class.java).putExtra("agentKey",row.key))
                }
            }
        } else {
            val row = board.rows.singleOrNull { it.key == key } ?: return finish()
            val a = ActivityStatus.present(row.activity)
            ActivityStatus.nextTransition(row.activity)?.let {
                window.decorView.postDelayed(redraw,(it.toEpochMilli()-System.currentTimeMillis()).coerceAtLeast(1L))
            }
            val portrait = ViewFlipper(this)
            sprites.frames(row,a.status).forEach { frame ->
                portrait.addView(ImageView(this).apply { setImageBitmap(frame) },-1,-1)
            }
            panel.addView(portrait,dp(106),dp(106))
            if (portrait.childCount > 1) {
                portrait.flipInterval = 540
                portrait.startFlipping()
            }
            label(row.agent.orEmpty(),22f)
            label("${a.status} · ${a.path}",16f,mint)
            if (a.summary.isNotBlank()) label(TaskPresentation.clean(a.summary))
            label(a.detail.substringBefore(" · "),13f,0xFFBAC6DF.toInt())
            if (a.status != "확인 불가") link("관련 업무 열기 ↗",row.activity?.url)
            row.quota?.remaining?.let {
                panel.addView(ImageView(this).apply {
                    setImageBitmap(gauge(it))
                    scaleType = ImageView.ScaleType.FIT_XY
                },dp(176),dp(10))
            }
            if (row.quota?.resting == true) label("한도 휴식",14f,mint)
            label(TaskPresentation.quotaDetail(row.quota),13f)
            label(row.counts.ifBlank { "업무 없음" },14f,mint)
            link("Notion 열기 ↗",row.url)
            val work = TaskPresentation.workFor(data.tasks,key)
            if (work.isNotEmpty()) label("업무 목록",17f)
            work.forEach {
                val title = "${it.status} · ${TaskPresentation.clean(it.title)}"
                if (it.url == null) label(title) else link("$title ↗",it.url)
            }
        }
        setContentView(ScrollView(this).apply { addView(panel) })
        window.setLayout(minOf(dp(390), (resources.displayMetrics.widthPixels*0.92).toInt()),-2)
    }
}
