const SOURCE = "441b2deb-569c-812c-a4be-000bad8fa098";
const IDS = {
  Dot:"441b2deb-569c-8178-9277-c35ce269e14b", Muse:"441b2deb-569c-819b-915f-f26074d11e88",
  Pickle:"441b2deb-569c-8116-85e3-e06f012129a5", "막둥이":"441b2deb-569c-819d-8215-cc232a0b69a9",
  Keyring:"441b2deb-569c-81bc-b5ac-ef52d0ed657a", Cue:"441b2deb-569c-813a-b0b7-cf0ff2d95a49"
};
const text = p => (p?.title ?? p?.rich_text ?? []).map(x=>x.plain_text ?? "").join("");
const unknown = agent => ({agent,status:"확인 불가",source:null,checkedAt:null,summary:"",url:null});
export function effectiveActivity(row, now=Date.now()) {
  const durations={"채팅 중":300000,"작업 중":1800000,"응답 대기":86400000,"휴식 중":43200000};
  const validTime=typeof row.checkedAt === "string" && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}.*(?:Z|[+-]\d{2}:\d{2})$/.test(row.checkedAt);
  const checked=validTime ? Date.parse(row.checkedAt) : NaN;
  let expiry=checked+durations[row.status];
  if (row.status === "휴식 중") {
    const reset=row.summary?.match(/\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:Z|[+-]\d{2}:\d{2})/);
    if (reset && Number.isFinite(Date.parse(reset[0]))) expiry=Math.min(expiry,Date.parse(reset[0]));
  }
  const valid=["에이전트 직접 보고","연동 이벤트","사용자 지정"].includes(row.source) && Number.isFinite(expiry) && checked<=now && now<expiry;
  return {...row, effectiveStatus:valid ? row.status : "확인 불가"};
}

export async function fetchActivity(token, fetchImpl=fetch) {
  const rows = new Map(), invalid = new Set(), cursors = new Set();
  let cursor;
  do {
    const response = await fetchImpl(`https://api.notion.com/v1/data_sources/${SOURCE}/query`, {
      method:"POST", headers:{Authorization:`Bearer ${token}`,"Notion-Version":"2025-09-03","Content-Type":"application/json"},
      body:JSON.stringify({page_size:100,...(cursor ? {start_cursor:cursor} : {})})
    });
    if (!response.ok) throw Error(`Activity (${response.status})`);
    const body=await response.json();
    if (!Array.isArray(body.results) || typeof body.has_more !== "boolean") throw Error("Activity response invalid");
    for (const page of body.results) {
      const p=page.properties ?? {}, name=text(p["에이전트명"]);
      const agent=Object.keys(IDS).find(a=>IDS[a]===page.id);
      if (!agent) { if (Object.hasOwn(IDS,name)) invalid.add(name); continue; }
      if (name!==agent || rows.has(agent)) { invalid.add(agent); continue; }
      rows.set(agent,{agent,status:p["활동 상태"]?.select?.name ?? null,
        summary:text(p["현재 활동 요약"]),checkedAt:p["마지막 확인 시각"]?.date?.start ?? null,
        source:p["상태 출처"]?.select?.name ?? null,url:p["관련 업무 링크"]?.url ?? null});
    }
    if (!body.has_more) break;
    if (!body.next_cursor || cursors.has(body.next_cursor)) throw Error("Activity pagination incomplete");
    cursors.add(body.next_cursor); cursor=body.next_cursor;
  } while (true);
  return Object.keys(IDS).map(a=>effectiveActivity(invalid.has(a) ? unknown(a) : rows.get(a) ?? unknown(a)));
}
