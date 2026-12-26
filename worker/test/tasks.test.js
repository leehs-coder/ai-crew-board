import test from "node:test";
import assert from "node:assert/strict";
import { fetchAllTasks, mapPage } from "../src/tasks.js";

function page(id, agent, status) {
  return { id, url: `https://www.notion.so/${id}`, properties: {
    업무명: { title: [{ plain_text: "업무 " }, { plain_text: id }] },
    "담당 AI": { select: { name: agent } },
    상태: { status: { name: status } },
    요청일: { date: { start: "2026-12-24" } },
  } };
}

test("exclude operational completions without dropping limits or ordinary work", async () => {
  const cards = ["[AGENT-OPS-V014-MUSE] 점검","[AGENT-OPS-V014] 점검","운영 (관리용·성과 제외)",
    "관리","점검","보고","[AGENT-LIMIT-MUSE] (성과 제외)","성과 제외 규칙 개발","[AGENT-OPS-V0140] 일반"]
    .map((title,i) => {
      const c = page(String(i),"Muse","완료");
      c.properties.업무명.title = [{plain_text:title}];
      c.properties.완료일 = {date:{start:"2026-12-26"}};
      return c;
    });
  cards[3].properties["성과 제외"] = {checkbox:true};
  cards[4].properties["카드 유형"] = {select:{name:"관리용·성과 제외"}};
  cards[5].properties["결과 요약"] = {rich_text:[{plain_text:"관리용·일반 성과 제외."}]};
  cards[6].properties.상태.status.name = "쉬는중";
  cards[6].properties["잔여 한도(%)"] = {number:18};
  const result = await fetchAllTasks({token:"test",dataSourceId:"x",
    fetchImpl:async()=>Response.json({results:cards,has_more:false})});
  assert.deepEqual(result.completions.map(c=>c.id),["7","8"]);
  assert.equal(result.agentLimits[0].remaining,18);
  assert.equal(result.agentLimits[0].resting,true);
});

test("completion records are unique and deadlines are not schedule slots", async()=>{
  const done=page("a","Muse","완료"), open=page("b","Dot","실행 대기");
  done.properties.완료일={date:{start:"2026-12-26"}};
  open.properties["다음 행동"]={rich_text:[{plain_text:"마감: 2026-12-27 12:00 KST"}]};
  const result=await fetchAllTasks({token:"test",dataSourceId:"x",fetchImpl:async()=>Response.json({results:[done,done,open],has_more:false})});
  assert.deepEqual(result.completions,[{id:"a",agent:"Muse",at:"2026-12-26"}]);
  assert.equal(result.tasks[0].dueAt,"2026-12-27T12:00+09:00");
  assert.equal(result.tasks[0].scheduledAt,undefined);
});

test("timeline requires an explicitly labeled timestamp with timezone", () => {
  const card=page("a","Muse","예약 대기");
  const next = plain_text => {
    card.properties["다음 행동"]={rich_text:[{plain_text}]};
    return mapPage(card).scheduledAt;
  };
  assert.equal(next("내일 08:00"),undefined);
  assert.equal(next("공개 예약: 2026-12-26 20:00 KST"),"2026-12-26T20:00+09:00");
  assert.equal(next("다음 실행 시각: 2026-12-26T11:00:00Z"),"2026-12-26T11:00:00Z");
});

test("extracts the existing Notion properties without inventing values", () => {
  assert.deepEqual(mapPage(page("one", "Muse", "진행중")), {
    id: "one", title: "업무 one", agent: "Muse", status: "진행중",
    requestedAt: "2026-12-24", url: "https://www.notion.so/one",
  });
  assert.equal(mapPage({ id: "x", properties: {} }).status, null);
});

test("retrieves every page before deciding who has no in-progress tasks", async () => {
  const requests = [];
  const fakeFetch = async (_url, options) => {
    requests.push(JSON.parse(options.body));
    return { ok: true, json: async () => requests.length === 1
      ? { results: [], has_more: true, next_cursor: "next" }
      : { results: [page("1", "Gemini", "진행중")], has_more: false, next_cursor: null } };
  };
  const result = await fetchAllTasks({ token: "test", dataSourceId: "source", fetchImpl: fakeFetch });
  assert.equal(requests[1].start_cursor, "next");
  assert.equal(result.tasks[0].agent, "Gemini");
});

test("rejects incomplete pagination and HTTP errors", async () => {
  await assert.rejects(fetchAllTasks({ token: "x", dataSourceId: "y", fetchImpl: async () => ({
    ok: true, json: async () => ({ results: [], has_more: true, next_cursor: null }),
  }) }), /pagination/);
  await assert.rejects(fetchAllTasks({ token: "x", dataSourceId: "y", fetchImpl: async () => ({
    ok: false, status: 401,
  }) }), /401/);
});

test("scheduled evidence, explicit types, guide exclusion and completed inbox", async () => {
  const cards = ["Muse","Keyring","Cue","Dot","Dot","Dot"].map((agent,i)=>page(String(i),agent,i===3?"완료":"진행중"))
  const field = raw => ({rich_text:[{plain_text:raw}]})
  cards[0].properties["결과 요약"]=field("20:00 공개 예약 완료")
  cards[1].properties["업무명"].title[0].plain_text="[Keyring 반복 조사] 위스키"
  cards[1].properties["다음 행동"]=field("변경분만 확인")
  cards[2].properties["다음 행동"]=field("일일 게시 시작 예약")
  cards[3].properties["업무명"].title[0].plain_text="6편 승인함"
  cards[4].properties["카드 유형"]={select:{name:"공용 운영 가이드"}}
  cards[5].properties["카드 유형"]={select:{name:"개별 업무"}}
  const {tasks}=await fetchAllTasks({token:"test",dataSourceId:"x",fetchImpl:async()=>Response.json({results:cards,has_more:false})})
  assert.deepEqual(tasks.map(t=>t.kind),["scheduled","scheduled","scheduled","individual"])
})

test("dedicated limit records never count as tasks and zero is known", async () => {
  const limit = (id, agent, status, key, value) => {
    const p = page(id, agent, status);
    p.properties.업무명.title = [{plain_text:"[AGENT-LIMIT-"+key+"] 상태"}];
    p.properties["잔여 한도(%)"]={number:value};
    p.properties["한도 기준"]={rich_text:[{plain_text:"synthetic"}]};
    p.properties["한도 확인 시각"]={date:{start:"2026-01-01T10:00:00+09:00"}};
    p.properties["한도 초기화 예정"]={date:{start:"2026-01-01T11:00:00+09:00"}};
    return p;
  };
  const setup = page("setup","Dot","실행 대기");
  setup.properties.업무명.title=[{plain_text:"[AGENT-LIMIT-SETUP-DOT] 준비"}];
  const cards=[limit("dot","Dot","쉬는중","DOT",0),limit("muse","Muse","완료","MUSE",null),
      limit("wrong","Cue","쉬는중","PICKLE",10),setup,page("task","Dot","진행중")];
  const {tasks,agentLimits}=await fetchAllTasks({token:"test",dataSourceId:"x",fetchImpl:async()=>Response.json({results:cards,has_more:false})});
  assert.deepEqual(tasks.map(t=>t.id),["setup","task"]);
  assert.equal(agentLimits.length,2);
  assert.equal(agentLimits[0].remaining,0);
  assert.equal(agentLimits[0].resting,true);
  assert.equal(agentLimits[0].basis,"synthetic");
  assert.equal(agentLimits[1].remaining,null);
  assert.equal(agentLimits[1].resting,false);
});
