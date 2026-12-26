

const NOTION_VERSION = "2025-09-03";
const NOTION_API = "https://api.notion.com/v1";

function textOf(property) {
  const segments = property?.title ?? property?.rich_text ?? [];
  return segments.map((segment) => segment.plain_text ?? "").join("");
}

// Apply only to completion events; limit records and open work retain their own paths.
function excludedFromPerformance(title, p) {
  if (/^\s*\[?AGENT-OPS-V014(?=[-\]\s]|$)/i.test(title) ||
      p["성과 제외"]?.checkbox === true) return true;
  const marker = /(?:^|[\s([·,;:])(?:일반\s*)?성과\s*제외(?=$|[)\].,;!\n]|\s*$)/m;
  return marker.test(title) || ["카드 유형","업무 유형","결과 요약","다음 행동"].some(name => {
    const field = p[name];
    return marker.test(field?.select?.name ?? field?.status?.name ?? textOf(field));
  });
}

function classification(p) {
  const type = p["카드 유형"] ?? p["업무 유형"];
  const kind = type?.select?.name ?? type?.status?.name ?? textOf(type);
  const next = textOf(p["다음 행동"]);
  const result = textOf(p["결과 요약"]);
  const title = textOf(p["업무명"]);
  if (/공용|운영 가이드|승인함/.test(kind) || /공용 운영 가이드|공개 승인함/.test(title)) return "guide";
  if (/예약|정기|반복/.test(kind)) return "scheduled";
  if (p["상태"]?.status?.name === "진행중") {
    if (/공개 예약 완료|예약 게시 완료/.test(result) ||
        /일일 게시 시작 예약|다음 실행 시각|공개 확인 후 완료/.test(next) ||
        (/반복 조사|정기 조사/.test(title) && /변경분만 확인|진행중 유지/.test(next))) return "scheduled";
    if (/반복|정기|예약|승인함|운영 가이드/.test(title)) return "unknown";
  }
  if (/^(개별|단발|일회성)( 업무)?$/.test(kind)) return "individual";
  return kind ? "unknown" : null;
}

const limitAgents = { DOT:"Dot", MUSE:"Muse", PICKLE:"Pickle", MAKDUNGI:"막둥이", KEYRING:"Keyring", CUE:"Cue" };
function limitKey(title) {
  return /^\[AGENT-LIMIT-(DOT|MUSE|PICKLE|MAKDUNGI|KEYRING|CUE)\]/.exec(title)?.[1];
}
function mapLimit(page, task, key) {
  if (task.agent !== limitAgents[key]) return null;
  const p = page.properties;
  const value = p["잔여 한도(%)"]?.number;
  return {
    agent: task.agent, resting: task.status === "쉬는중",
    remaining: typeof value === "number" && Number.isFinite(value) && value >= 0 && value <= 100 ? value : null,
    basis: textOf(p["한도 기준"]) || null,
    checkedAt: p["한도 확인 시각"]?.date?.start ?? null,
    resetAt: p["한도 초기화 예정"]?.date?.start ?? null,
    url: task.url ?? null,
  };
}
export function mapPage(page) {
  const properties = page.properties ?? {};
  const kind = classification(properties);
  const priority = properties["우선순위"]?.select?.name;
  // Only explicit scheduled times, never the request date or a clock alone.
  const slot = textOf(properties["다음 행동"]).match(
    /(?:^|[;\n])\s*(?:다음 실행(?: 시각)?|공개 예약|예약 게시|예약 시각|정기 보고)\s*[:：]\s*(\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?)(Z|[+-]\d{2}:\d{2}| KST)(?=$|[;\s])/
  );
  const deadline = textOf(properties["다음 행동"]).match(/(?:^|[;\n])\s*마감[:：]\s*(\d{4}-\d\d-\d\d \d\d:\d\d) KST(?=$|[;\s])/);
  const scheduledAt = slot && slot[1].replace(" ","T") + (slot[2] === " KST" ? "+09:00" : slot[2]);
  return {
    ...(deadline ? {dueAt: deadline[1].replace(" ","T")+"+09:00"} : {}),
    ...(scheduledAt && Number.isFinite(Date.parse(scheduledAt)) ? {scheduledAt} : {}),
    ...(kind ? {kind} : {}),
    ...(priority ? {priority} : {}),
    id: page.id,
    title: textOf(properties["업무명"]),
    agent: properties["담당 AI"]?.select?.name ?? null,
    status: properties["상태"]?.status?.name ?? null,
    requestedAt: properties["요청일"]?.date?.start ?? null,
    url: page.url,
  };
}

// Throws on incomplete or unsuccessful retrieval; callers must not report an
// agent as idle from a partial result.
export async function fetchAllTasks({ token, dataSourceId, fetchImpl = fetch }) {
  const tasks = [];
  const completions = new Map();
  const limits = new Map();
  const seenCursors = new Set();
  let cursor;
  do {
    const response = await fetchImpl(`${NOTION_API}/data_sources/${encodeURIComponent(dataSourceId)}/query`, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${token}`,
        "Notion-Version": NOTION_VERSION,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ page_size: 100, ...(cursor ? { start_cursor: cursor } : {}) }),
    });
    if (!response.ok) throw new Error(`Notion query failed (${response.status})`);
    const body = await response.json();
    if (!Array.isArray(body.results) || typeof body.has_more !== "boolean") {
      throw new Error("Invalid Notion query response");
    }
    for (const page of body.results) {
      const p = page.properties;
      if (!p?.["업무명"]?.title || !p["상태"] || !p["담당 AI"]) throw Error("Invalid task schema");
      const task = mapPage(page);
      const key = limitKey(task.title);
      if (key) {
        const value = mapLimit(page, task, key);
        if (value) {
          const previous = limits.get(key);
          // Duplicate dedicated records are resolved by latest observation/edit, not reset time.
          const timestamp = Date.parse(page.last_edited_time ?? value.checkedAt ?? "") || 0;
          if (!previous || timestamp > previous.timestamp ||
              (timestamp === previous.timestamp && value.resting && !previous.value.resting)) {
            limits.set(key, {value, timestamp});
          }
        }
      } else if (task.kind !== "guide") {
        if (task.status !== "완료") tasks.push(task);
        else if (task.id && !/^\[AGENT-LIMIT-/.test(task.title) && !excludedFromPerformance(task.title,p)) {
          completions.set(task.id, {id:task.id,agent:task.agent,at:p["완료일"]?.date?.start ?? null});
        }
      }
    }
    if (!body.has_more) break;
    if (!body.next_cursor || seenCursors.has(body.next_cursor)) {
      throw new Error("Incomplete Notion pagination");
    }
    seenCursors.add(body.next_cursor);
    cursor = body.next_cursor;
  } while (true);
  return {tasks, completions:[...completions.values()], agentLimits: Array.from(limits.values(), x => x.value)};
}
