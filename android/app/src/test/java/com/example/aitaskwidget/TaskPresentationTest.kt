package com.example.aitaskwidget

import org.junit.Assert.assertEquals
import org.junit.Test

class TaskPresentationTest {
    @Test fun dynamicRoster() {
        val roster=listOf("Muse","Nova","GPT","Gemini","제미나이","nova"," gPt ")
        val d=TaskPresentation.dashboard(roster.map { card(it,"검토 대기") }+card("Dot","검토 대기"),roster)
        assertEquals(listOf("뮤즈","Nova"),d.rows.map { it.agent })
        assertEquals("전체 2명 · 노션상 진행중 0명 · 검토 대기 2건 · 정기/예약 대기 0명",d.summary)
        assertEquals(0,TaskPresentation.dashboard(emptyList(),emptyList()).rows.size)
        assertEquals("업무 없음",TaskPresentation.dashboard(emptyList(),listOf("Nova")).rows.single().status)
    }
    @Test fun responsiveSizes() {
        assertEquals(listOf(84,60,40,32,32),listOf(1,4,6,8,10).map { TaskPresentation.rowHeight(it,240) })
    }
    private fun card(a:String,s:String,k:String?=null) = Task(a,a,s,null,k)
    @Test fun completedInboxAndExcludedAgents() {
        val d=TaskPresentation.dashboard(listOf(card("Dot","완료"),card("GPT","검토 대기"),card("Gemini","실행 대기"),card("Dot","진행중","guide")))
        assertEquals(7,d.rows.size)
        assertEquals(true,d.rows.all { it.status=="업무 없음" })
    }
    @Test fun schedulesAndMeetingReviews() {
        val d=TaskPresentation.dashboard(listOf("Muse","Keyring","Cue","Cue").map { card(it,"진행중","scheduled") }+
            listOf("Pickle","막둥이","Pickle").map { card(it,"검토 대기") })
        assertEquals("전체 7명 · 노션상 진행중 0명 · 검토 대기 3건 · 정기/예약 대기 3명",d.summary)
        assertEquals("검토 대기 2건",d.rows[2].counts)
        assertEquals("검토 대기",d.rows[3].status)
        assertEquals(3,d.rows.count { it.status==TaskPresentation.PLAN })
    }
    @Test fun evidenceAndPriority() {
        val active=card("Dot","진행중","individual")
        val high=card("Dot","실행 대기").copy(title="priority",priority="긴급")
        val d=TaskPresentation.dashboard(listOf(active,active,high,card("Cue","진행중"),card("Dot","보류")))
        assertEquals("priority",d.rows.first().title)
        assertEquals("노션상 진행중 2건 · 실행 대기 1건 · 보류 1건",d.rows.first().counts)
        assertEquals("분류 미확인",d.rows.single { it.key == "Cue" }.status)
        assertEquals(true,d.summary.contains("노션상 진행중 1명"))
        assertEquals("업무 없음",TaskPresentation.dashboard(listOf(active.copy(status="완료"))).rows.first().status)
    }

    @Test fun vooyWorkAndUnknownQuota() {
        val work = card("Vooy","진행중","individual")
        val limit = card("Vooy","쉬는중").copy(title="[AGENT-LIMIT-VOOY] 한도")
        val row = TaskPresentation.dashboard(listOf(work,limit)).rows.single { it.key == "Vooy" }
        assertEquals("부이",row.agent)
        assertEquals(TaskPresentation.ACTIVE,row.status)
        assertEquals("미확인",TaskPresentation.percent(row.quota))
        assertEquals(1,TaskPresentation.workFor(listOf(work,limit),"Vooy").size)
    }
    @Test fun restPreservesWork() {
        val work = card("Dot","검토 대기").copy(title="업무")
        val setup = card("Dot","실행 대기").copy(title="[AGENT-LIMIT-SETUP-DOT] 준비")
        val record = card("Dot","쉬는중").copy(title="[AGENT-LIMIT-DOT] 한도")
        val resting = AgentLimit("Dot",true,0.0,resetAt="2000-01-01")
        val d = TaskPresentation.dashboard(listOf(work,setup,record),listOf("Dot"),listOf(resting))
        assertEquals("검토 대기",d.rows.single().status)
        assertEquals(true,d.rows.single().quota?.resting)
        assertEquals("0%",TaskPresentation.percent(d.rows.single().quota))
        assertEquals("검토 대기 1건 · 실행 대기 1건",d.rows.single().counts)
        assertEquals("검토 대기",TaskPresentation.dashboard(listOf(work,record),listOf("Dot"),listOf(resting.copy(resting=false,remaining=null))).rows.single().status)
        assertEquals("업무 없음",TaskPresentation.dashboard(listOf(record),listOf("Dot"),listOf(resting.copy(resting=false))).rows.single().status)
        assertEquals("미확인",TaskPresentation.percent(null))
        assertEquals("업무 없음",TaskPresentation.dashboard(listOf(record),listOf("Dot")).rows.single().status)
    }
}
