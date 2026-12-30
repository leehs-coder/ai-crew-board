package com.example.aitaskwidget

data class Task(val agent: String?, val title: String, val status: String?, val url: String?,
    val kind: String? = null, val priority: String? = null, val requested: String = "",
    val counts: String = "", val quota: AgentLimit? = null, val activity: AgentActivity? = null, val key: String? = null, val scheduledAt: String? = null, val id:String="", val dueAt:String?=null)

data class AgentLimit(val agent: String, val resting: Boolean, val remaining: Double?,
    val basis: String? = null, val checkedAt: String? = null, val resetAt: String? = null, val url: String? = null)

object TaskPresentation {
    const val ACTIVE = "노션상 진행중"
    const val PLAN = "예약·정기 대기"
    const val REST = "휴식중"
    private val limitKeys = mapOf("DOT" to "Dot", "MUSE" to "Muse", "PICKLE" to "Pickle",
        "MAKDUNGI" to "막둥이", "KEYRING" to "Keyring", "CUE" to "Cue", "VOOY" to "Vooy")
    private val limitPrefix = Regex("^\\[AGENT-LIMIT-(" + limitKeys.keys.joinToString("|") + ")\\]")
    fun isLimitCard(t: Task) = limitPrefix.containsMatchIn(t.title)
    private fun matchingLimitCard(t: Task) = limitPrefix.find(t.title)?.let { limitKeys[it.groupValues[1]] == t.agent } == true
    fun percent(limit: AgentLimit?) = limit?.remaining?.takeIf { it.isFinite() && it in 0.0..100.0 }?.let {
        if (it == it.toInt().toDouble()) "${it.toInt()}%" else "$it%"
    } ?: "미확인"
    private fun displayTime(raw: String?): String = raw?.let {
        try { java.time.OffsetDateTime.parse(it).atZoneSameInstant(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm")) }
        catch (_: Exception) { it }
    } ?: "미확인"
    fun quotaDetail(limit: AgentLimit?) = "잔여 ${percent(limit)}" +
        (limit?.basis?.let { " · $it" } ?: "") +
        "\n확인: ${displayTime(limit?.checkedAt)} · 초기화 예정: ${displayTime(limit?.resetAt)}"
    val labels = linkedMapOf("Dot" to "닷","Muse" to "뮤즈","Pickle" to "피클",
        "막둥이" to "막둥이","Keyring" to "키링","Cue" to "큐","Vooy" to "부이")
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

    private val identifier = Regex("""^\[(?:MEET-|[A-Z]+-MAIL-|AGENT-LIMIT-SETUP-)[^\]]+\]\s*""")
    fun clean(value: String) = value.trim().replaceFirst(identifier,"").replaceFirst(Regex("""^MEET-[A-Za-z0-9-]+\s+"""),"").ifBlank { value.trim() }
    fun lines(task: Task, activity: ActivityView): Pair<String,String> {
        val idle = task.status == "업무 없음"
        val summary = clean(activity.summary)
        val primary = if (idle) summary.ifBlank { "업무 없음" } else clean(task.title)
        val secondary = if (activity.status == "확인 불가") "활동 확인 불가"
            else listOfNotNull(activity.status, activity.path.takeUnless { it == "경로 미확인" },
                summary.takeIf { !idle && it.isNotBlank() && it != primary }).joinToString(" · ")
        return primary to secondary
    }

    fun workFor(tasks: List<Task>, key: String) = tasks.filter {
        it.agent?.trim() == key && !isLimitCard(it)
    }.mapNotNull { task -> classify(task)?.let { task.copy(status=it) } }
        .sortedBy { order.indexOf(it.status) }

    fun totals(rows: List<Task>, now: java.time.Instant = java.time.Instant.now()): String {
        val n = rows.groupingBy { ActivityStatus.present(it.activity,now).status }.eachCount()
        return listOf("작업 중" to "작업","채팅 중" to "채팅","응답 대기" to "응답 대기",
            "휴식 중" to "휴식","확인 불가" to "미확인").joinToString("   ·   ") { (s,label) -> "$label ${n[s] ?: 0}" }
    }

    fun dashboard(tasks: List<Task>, agents: List<String> = defaults, limits: List<AgentLimit> = emptyList(), activities: List<AgentActivity> = emptyList()): Dashboard {
        val roster = agents.map { it.trim() }.filter { it.isNotEmpty() &&
            it.lowercase() !in setOf("gpt","gemini","제미나이") }.distinctBy { it.lowercase() }
            .sortedBy { defaults.indexOf(it).takeIf { i -> i >= 0 } ?: Int.MAX_VALUE }
        val display = roster.associateWith { labels[it] ?: it }
        val quotaByAgent = limits.associateBy { it.agent }
        val activityByAgent = activities.groupBy { it.agent }.filterValues { it.size == 1 }.mapValues { it.value.single() }
        // Older Worker snapshots may still contain dedicated records. Exclude from work counts.
        val fallbackLimits = tasks.filter { matchingLimitCard(it) && it.status == "쉬는중" }.associateBy { it.agent }
        val groups = tasks.filterNot(::isLimitCard).map { it.copy(agent=it.agent?.trim()) }.filter { it.agent in display.keys }.mapNotNull { t ->
            classify(t)?.let { t.copy(status=it) }
        }.groupBy { it.agent }
        val rows = display.map { (agent,label) ->
            val cards = groups[agent].orEmpty()
            val representative = cards.minWithOrNull(compareBy<Task> {
                if (it.status == PLAN || it.status == "분류 미확인") 1 else 0
            }.thenBy { when(it.priority) { "긴급" -> 0; "높음" -> 1; "낮음" -> 3; else -> 2 } }
                .thenBy { order.indexOf(it.status) }.thenByDescending { it.requested })
            val quota = quotaByAgent[agent] ?: fallbackLimits[agent]?.let { AgentLimit(agent,true,null,url=it.url) }
            val counts = order.mapNotNull { status ->
                    val n = cards.count { it.status == status }
                    if (n > 0) "$status ${n}건" else null
                }
                (when {
                representative == null -> Task(label,"—","업무 없음",null,quota=quota)
                else -> representative.copy(agent=label,counts=counts.joinToString(" · "),quota=quota)
            }).copy(key=agent,activity=activityByAgent[agent])
        }
        fun people(status:String) = groups.values.count { list -> list.any { it.status == status } }
        val reviews = groups.values.sumOf { list -> list.count { it.status == "검토 대기" } }
        val rest = rows.count { it.quota?.resting == true }
        return Dashboard(rows,"전체 ${rows.size}명 · 노션상 진행중 ${people(ACTIVE)}명 · 검토 대기 ${reviews}건 · 정기/예약 대기 ${people(PLAN)}명" + if (rest > 0) " · 휴식중 ${rest}명" else "")
    }

    fun statusColor(status: String?): Int = when (status) {
        REST -> 0xFFB1A7FF.toInt()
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
