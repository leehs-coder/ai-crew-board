package com.example.aitaskwidget

import java.time.*
import java.time.format.DateTimeFormatter

object BoardTabs {
    val pages = listOf("home","review","today","limits","stats")
    val kst = ZoneId.of("Asia/Seoul")
    fun time(raw:String?) = runCatching { OffsetDateTime.parse(raw).toInstant() }.getOrNull()
    fun clock(at:Instant) = at.atZone(kst).format(DateTimeFormatter.ofPattern("HH:mm"))
    fun span(seconds:Long):String {
        val m = seconds / 60
        return when {
            m < 1 -> "1분 미만"
            m < 60 -> "${m}분"
            else -> "${m/60}시간 ${m%60}분"
        }
    }
    fun entries(page:String,rows:List<Task>,tasks:List<Task>,now:Instant):List<Task> {
        if (page != "review" && page != "today") return rows
        val cards = rows.flatMap { row ->
            TaskPresentation.workFor(tasks,row.key ?: return@flatMap emptyList()).map {
                it.copy(agent=row.agent,key=row.key,activity=row.activity)
            }
        }
        if (page == "review") return cards.filter { it.status == "검토 대기" }
        val date = now.atZone(kst).toLocalDate()
        return cards.filter { it.status != "보류" && time(it.scheduledAt)?.atZone(kst)?.toLocalDate() == date }
            .sortedBy { time(it.scheduledAt) }
    }
}
