package com.example.aitaskwidget

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class InsightsTest {
    private val now = Instant.parse("2026-12-27T15:01:00Z")
    private val card = Task("Dot","sample","실행 대기",null,id="a",dueAt="2026-12-28T00:00+09:00")
    private val old = TaskSnapshot(listOf(card),now.minusSeconds(120).toEpochMilli(),listOf("Dot"),
        listOf(AgentLimit("Dot",true,21.0)),done=emptyList())
    @Test fun weekBoundary() {
        val s = old.copy(done=listOf(Done("b","Dot","2026-12-27"),Done("c","Dot","2026-12-27T15:00Z"),
            Done("d","Dot",null),Done("e","Muse","2026-12-28")))
        assertEquals("오늘 1 · 주 1 (0) · 월 2",Insights.stats(s,"Dot",now).first)
        assertTrue(Insights.stats(s,"Dot",now).second.endsWith("지연 1"))
    }
    @Test fun transitionsOnly() {
        val s = old.copy(fetchedAt=now.toEpochMilli(),tasks=listOf(card.copy(status="검토 대기")),
            agentLimits=listOf(AgentLimit("Dot",false,20.0)))
        assertEquals(listOf("검토 1건","마감 초과 1건","한도 휴식 해제","한도 20%"),Insights.events(old,s,"Dot"))
        assertTrue(Insights.events(s,s.copy(fetchedAt=s.fetchedAt+1),"Dot").isEmpty())
        assertTrue(Insights.events(old.copy(done=null),s,"Dot").isEmpty())
    }
    @Test fun explicitCompletionOnly() {
        val gone = old.copy(fetchedAt=now.toEpochMilli(),tasks=emptyList())
        assertTrue(Insights.events(old,gone,"Dot").isEmpty())
        assertEquals(listOf("완료 1건"),Insights.events(old,gone.copy(done=listOf(Done("a","Dot",null))),"Dot"))
    }
}
