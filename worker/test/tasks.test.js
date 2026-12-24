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
