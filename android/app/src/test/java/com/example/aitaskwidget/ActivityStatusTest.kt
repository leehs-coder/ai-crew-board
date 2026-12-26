package com.example.aitaskwidget

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class ActivityStatusTest {
    private val now=Instant.parse("2026-12-25T00:30:00Z")
    private fun activity(status:String,time:String="2026-12-25T00:29:00Z",summary:String="[개별 채팅] 질문") =
        AgentActivity("Dot",status,summary,time,"에이전트 직접 보고")
    @Test fun statesAndPaths() {
        for (s in listOf("작업 중","채팅 중","응답 대기","휴식 중")) assertEquals(s,ActivityStatus.present(activity(s),now).status)
        for (p in listOf("개별 채팅","노션 태스크","정기 보고","경로 미확인")) assertEquals(p,ActivityStatus.present(activity("작업 중",summary="[$p] 업무"),now).path)
        assertEquals("경로 미확인",ActivityStatus.present(activity("작업 중",summary="업무"),now).path)
        assertEquals("확인 불가",ActivityStatus.present(activity("확인 불가"),now).status)
    }
    @Test fun boundariesAndInvalidData() {
        for ((s,seconds) in mapOf("채팅 중" to 300L,"작업 중" to 1800L,"응답 대기" to 86400L,"휴식 중" to 43200L)) {
            val a=activity(s,now.minusSeconds(seconds).toString())
            assertEquals("확인 불가",ActivityStatus.present(a,now).status)
            assertEquals(s,ActivityStatus.present(a,now.minusSeconds(1)).status)
        }
        assertEquals("확인 불가",ActivityStatus.present(activity("작업 중",now.plusSeconds(1).toString()),now).status)
        assertEquals("확인 불가",ActivityStatus.present(activity("작업 중","bad"),now).status)
        assertEquals("확인 불가",ActivityStatus.present(activity("작업 중").copy(source=null),now).status)
        assertEquals("확인 불가",ActivityStatus.present(activity("휴식 중",summary="복귀 2026-12-25T00:29:30Z"),now).status)
    }
    @Test fun workAndActivityRemainIndependent() {
        val a=activity("채팅 중")
        val task=Task("Dot","업무","진행중",null,"individual")
        val d=TaskPresentation.dashboard(listOf(task),listOf("Dot"),listOf(AgentLimit("Dot",true,20.0)),listOf(a))
        assertEquals(TaskPresentation.ACTIVE,d.rows.single().status)
        assertEquals(true,d.rows.single().quota?.resting)
        assertEquals("채팅 중",ActivityStatus.present(d.rows.single().activity,now).status)
        val empty=TaskPresentation.dashboard(emptyList(),listOf("Dot"),activities=listOf(a)).rows.single()
        assertEquals("업무 없음",empty.status)
        assertEquals("채팅 중",ActivityStatus.present(empty.activity,now).status)
    }
    @Test fun activityTransitionsAndExpiredCachedWork() {
        for (status in listOf("채팅 중","작업 중","응답 대기"))
            assertEquals(status,ActivityStatus.present(activity(status),now).status)
        val old = activity("작업 중",now.minusSeconds(1800).toString())
        val work = Task("Dot","진행중 카드","진행중",null,"individual")
        val row = TaskPresentation.dashboard(listOf(work),listOf("Dot"),activities=listOf(old)).rows.single()
        assertEquals(TaskPresentation.ACTIVE,row.status)
        assertEquals("확인 불가",ActivityStatus.present(row.activity,now).status)
        val complete = TaskPresentation.dashboard(listOf(work.copy(status="완료")),listOf("Dot")).rows.single()
        assertEquals("업무 없음",complete.status)
        assertEquals("확인 불가",ActivityStatus.present(complete.activity,now).status)
    }
    @Test fun compactLabels() {
        val idle = Task("Dot","—","업무 없음",null)
        val waiting = ActivityView("응답 대기","노션 태스크","[MEET-123] 검수 요청","")
        assertEquals("검수 요청" to "응답 대기 · 노션 태스크",TaskPresentation.lines(idle,waiting))
        assertEquals("업무 없음" to "활동 확인 불가",TaskPresentation.lines(idle,ActivityStatus.present(null)))
        assertEquals("한도 설정",TaskPresentation.clean("[AGENT-LIMIT-SETUP-CUE] 한도 설정"))
        assertEquals("[아침 보고] 조사",TaskPresentation.clean("[아침 보고] 조사"))
    }
    @Test fun selectedAgentOnly() {
        val cards = listOf(Task("Nova","MEET-123-R2 자료 검수","검토 대기",null),
            Task("Dot","다른 업무","검토 대기",null), Task("Nova","완료 카드","완료",null))
        val rows = TaskPresentation.dashboard(cards,listOf("Dot","Nova"),activities=listOf(activity("채팅 중"))).rows
        assertEquals("자료 검수", TaskPresentation.clean(TaskPresentation.workFor(cards,rows.last().key!!).single().title))
        assertTrue(TaskPresentation.totals(rows,now).contains("채팅 1"))
        assertTrue(TaskPresentation.totals(rows,now.plusSeconds(300)).contains("미확인 2"))
    }
    @Test fun tabsFilterAndSortByKoreanDay() {
        val a = Task("Dot","a","검토 대기",null,scheduledAt="2026-12-24T15:00:00Z")
        val tasks = listOf(a.copy(title="b",status="예약 대기",scheduledAt="2026-12-25T14:59:00Z"),
            a,a.copy(status="완료"),a.copy(status="보류"),a.copy(agent="GPT"),
            a.copy(status="예약 대기",scheduledAt="2026-12-25T15:00:00Z"))
        val rows = TaskPresentation.dashboard(tasks).rows
        assertEquals(listOf("a"),BoardTabs.entries("review",rows,tasks,now).map { it.title })
        assertEquals(listOf("a","b"),BoardTabs.entries("today",rows,tasks,now).map { it.title })
        assertEquals("1시간 22분",BoardTabs.span(4920))
        assertEquals(6,BoardTabs.entries("limits",rows,tasks,now).size)
    }
}
