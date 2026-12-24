package com.example.aitaskwidget

data class Task(val agent: String?, val title: String, val status: String?, val url: String?,
    val kind: String? = null, val priority: String? = null, val requested: String = "",
    val counts: String = "")

object TaskPresentation {
    const val ACTIVE = "노션상 진행중"
    const val PLAN = "예약·정기 대기"
    private val labels = linkedMapOf("Dot" to "닷","Muse" to "뮤즈","Pickle" to "피클",
        "막둥이" to "막둥이","Keyring" to "키링","Cue" to "큐")
    private val order = listOf(ACTIVE,"검토 대기","실행 대기","보류",PLAN,"분류 미확인")
    private fun classify(t: Task): String? = when {
        t.status == "완료" || t.kind == "guide" -> null
        t.status == "보류" -> "보류"
        t.kind == "scheduled" || t.status in listOf(PLAN,"예약 대기","정기 대기") -> PLAN
        t.status == "진행중" && t.kind == "individual" -> ACTIVE
        t.status == "검토 대기" || t.status == "실행 대기" -> t.status
        else -> "분류 미확인"
    }

    data class Dashboard(val rows: List<Task>,val summary: String)

    val defaults get() = labels.keys.toList()
    fun rowHeight(count: Int, available: Int): Int =
        (available / count.coerceIn(1,8)).coerceIn(32,when(count) {
            in 1..4 -> 84
            5,6 -> 60
            else -> 44
        })

    fun dashboard(tasks: List<Task>, agents: List<String> = defaults): Dashboard {
        val roster = agents.map { it.trim() }.filter { it.isNotEmpty() &&
            it.lowercase() !in setOf("gpt","gemini","제미나이") }.distinctBy { it.lowercase() }
            .sortedBy { defaults.indexOf(it).takeIf { i -> i >= 0 } ?: Int.MAX_VALUE }
        val display = roster.associateWith { labels[it] ?: it }
        val groups = tasks.map { it.copy(agent=it.agent?.trim()) }.filter { it.agent in display.keys }.mapNotNull { t ->
            classify(t)?.let { t.copy(status=it) }
        }.groupBy { it.agent }
        val rows = display.map { (agent,label) ->
            val cards = groups[agent].orEmpty()
            val representative = cards.minWithOrNull(compareBy<Task> {
                if (it.status == PLAN || it.status == "분류 미확인") 1 else 0
            }.thenBy { when(it.priority) { "긴급" -> 0; "높음" -> 1; "낮음" -> 3; else -> 2 } }
                .thenBy { order.indexOf(it.status) }.thenByDescending { it.requested })
            if (representative == null) Task(label,"—","업무 없음",null)
            else {
                val counts = order.mapNotNull { status ->
                    val n = cards.count { it.status == status }
                    if (n > 0) "$status ${n}건" else null
                }
                representative.copy(agent=label,counts=counts.joinToString(" · "))
            }
        }
        fun people(status:String) = groups.values.count { list -> list.any { it.status == status } }
        val reviews = groups.values.sumOf { list -> list.count { it.status == "검토 대기" } }
        return Dashboard(rows,"전체 ${rows.size}명 · 노션상 진행중 ${people(ACTIVE)}명 · 검토 대기 ${reviews}건 · 정기/예약 대기 ${people(PLAN)}명")
    }

    fun statusColor(status: String?): Int = when (status) {
        PLAN -> 0xFF65F1CA.toInt()
        ACTIVE -> 0xFF8CB7FF.toInt()
        "검토 대기" -> 0xFFD3A6FF.toInt()
        "완료" -> 0xFF8BDFB0.toInt()
        "보류" -> 0xFFFFC77E.toInt()
        "분류 미확인" -> 0xFFFF8899.toInt()
        "실행 대기" -> 0xFFFFE477.toInt()
        else -> 0xFFBDC5D5.toInt()
    }
}
