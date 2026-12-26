package com.example.aitaskwidget

import java.time.*

data class Done(val id:String,val agent:String,val at:String?)

object Insights {
    fun day(raw:String?) = BoardTabs.time(raw)?.atZone(BoardTabs.kst)?.toLocalDate()
        ?: runCatching { LocalDate.parse(raw) }.getOrNull()

    fun stats(s:TaskSnapshot,key:String,now:Instant):Pair<String,String> {
        val today = now.atZone(BoardTabs.kst).toLocalDate()
        val monday = today.with(DayOfWeek.MONDAY)
        val dates = s.done?.filter { it.agent == key && (BoardTabs.time(it.at) ?: now) <= now }
            ?.mapNotNull { day(it.at) }?.filter { it <= today }.orEmpty()
        val week = dates.count { it >= monday }
        val delta = week - dates.count { it >= monday.minusWeeks(1) && it < monday }
        val work = TaskPresentation.workFor(s.tasks,key)
        val late = work.count { it.status != TaskPresentation.PLAN &&
            (BoardTabs.time(it.dueAt)?.let { due -> due <= now }
                ?: (day(it.requested)?.let { d -> d <= today.minusDays(7) } == true)) }
        val title = if (s.done == null) "성과 동기화 필요" else
            "오늘 ${dates.count { it == today }} · 주 $week (${if(delta>0) "+" else ""}$delta) · 월 ${dates.count { it >= today.withDayOfMonth(1) }}"
        return title to "노션 진행 ${work.count { it.status == TaskPresentation.ACTIVE }} · 검토 ${work.count { it.status == "검토 대기" }} · 장기/지연 $late"
    }

    fun events(old:TaskSnapshot,s:TaskSnapshot,key:String):List<String> = buildList {
        if (old.done == null || s.done == null || s.fetchedAt <= old.fetchedAt || key !in old.agents) return@buildList
        val previous = TaskPresentation.workFor(old.tasks,key).associateBy { it.id }
        val work = TaskPresentation.workFor(s.tasks,key)
        val review = work.count { it.id.isNotBlank() && it.status == "검토 대기" && previous[it.id]?.status != it.status }
        val known = old.done.map { it.id }.toSet()
        val count = s.done.count { it.agent == key && it.id !in known &&
            (it.id in previous || (BoardTabs.time(it.at)?.toEpochMilli() ?: 0) in (old.fetchedAt+1)..s.fetchedAt) }
        if (review > 0) add("검토 $review"+"건")
        if (count > 0) add("완료 $count"+"건")
        val late = work.count {
            val due = BoardTabs.time(it.dueAt)?.toEpochMilli() ?: return@count false
            it.status != TaskPresentation.PLAN && due <= s.fetchedAt &&
                (due > old.fetchedAt || previous[it.id]?.dueAt != it.dueAt)
        }
        if (late > 0) add("마감 초과 ${late}건")
        val a = old.agentLimits.singleOrNull { it.agent == key }
        val b = s.agentLimits.singleOrNull { it.agent == key }
        if (a?.resting == true && b?.resting == false) add("한도 휴식 해제")
        if (a?.remaining != null && a.remaining > 20 && b?.remaining != null && b.remaining <= 20)
            add("한도 ${TaskPresentation.percent(b)}")
    }
}
