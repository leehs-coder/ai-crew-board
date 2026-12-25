package com.example.aitaskwidget

import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.ZoneId

data class AgentActivity(val agent:String, val status:String?, val summary:String?, val checkedAt:String?, val source:String?, val url:String? = null)
data class ActivityView(val status:String, val path:String, val summary:String, val detail:String)

object ActivityStatus {
    private val durations = mapOf("채팅 중" to 300L, "작업 중" to 1800L, "응답 대기" to 86400L, "휴식 중" to 43200L)
    private val sources = setOf("에이전트 직접 보고", "연동 이벤트", "사용자 지정")
    private val prefix = Regex("^\\[(개별 채팅|노션 태스크|정기 보고|경로 미확인)]\\s*")
    private val iso = Regex("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(?::\\d{2}(?:\\.\\d+)?)?(?:Z|[+-]\\d{2}:\\d{2})")
    private fun parse(s:String?): Instant? = try { Instant.parse(s) } catch (_: Exception) { null }
    fun nextTransition(a:AgentActivity?, now:Instant = Instant.now()): Instant? {
        if (a == null) return null
        val checked = parse(a.checkedAt) ?: return null
        val max = durations[a.status] ?: return null
        if (checked.isAfter(now) || a.source !in sources) return null
        val wake = if (a.status == "휴식 중") iso.findAll(a.summary.orEmpty()).mapNotNull { parse(it.value) }.firstOrNull() else null
        return listOfNotNull(checked.plusSeconds(max),wake).minOrNull()?.takeIf { it.isAfter(now) }
    }
    fun present(a:AgentActivity?, now:Instant = Instant.now()): ActivityView {
        val raw = a?.summary.orEmpty().trim()
        val match = prefix.find(raw)
        val path = match?.groupValues?.get(1) ?: "경로 미확인"
        val summary = raw.removePrefix(match?.value.orEmpty()).trim()
        val checked = parse(a?.checkedAt)
        val valid = nextTransition(a,now) != null
        val state = if (valid) a?.status ?: "확인 불가" else "확인 불가"
        val time = checked?.atZone(ZoneId.of("Asia/Seoul"))?.format(DateTimeFormatter.ofPattern("MM-dd HH:mm 'KST'")) ?: "시간 미확인"
        val age = checked?.takeIf { !it.isAfter(now) }?.let { " · ${(now.epochSecond-it.epochSecond)/60}분 전" }.orEmpty()
        val detail = if (valid) "확인 $time$age" else "마지막 보고 $time$age"
        return ActivityView(state,if(valid) path else "경로 미확인",if(valid) summary else "",detail)
    }
}
