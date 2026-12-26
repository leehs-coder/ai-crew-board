import {fetchAllTasks} from "./tasks.js"
import {fetchActivity} from "./activity.js"

function reply(data, status = 200) {
  const headers = {"Cache-Control":"no-store","Referrer-Policy":"no-referrer"}
  return typeof data === "string" ? new Response(data,{status,headers}) :
    Response.json(data,{status,headers})
}

export default {
  async fetch(request, env) {
    const path = new URL(request.url).pathname
    if (!env.DEVICE_KEY || env.DEVICE_KEY.length < 32 || !env.NOTION_CLIENT_ID ||
        !env.NOTION_CLIENT_SECRET || !env.DATA_SOURCE_ID) return reply("Setup required",503)
    if (path !== "/callback") {
      const key = request.headers.get("Authorization")
      if (key !== "Bearer " + env.DEVICE_KEY) return reply("Unauthorized",403)
    }
    const account = env.ACCOUNT.get(env.ACCOUNT.idFromName("owner"))
    return account.fetch(request)
  }
}

export class Account {
  constructor(ctx,env) {
    this.db = ctx.storage
    this.env = env
  }

  async exchange(params) {
    const env = this.env
    const response = await fetch("https://api.notion.com/v1/oauth/token",{
      method:"POST",headers:{
        Authorization:"Basic "+btoa(env.NOTION_CLIENT_ID+":"+env.NOTION_CLIENT_SECRET),
        "Content-Type":"application/json","Notion-Version":"2025-09-03"
      },body:JSON.stringify(params)
    })
    if (!response.ok) throw Error("OAuth")
    const token = await response.json()
    if (!token.access_token) throw Error("Missing token")
    return {access:token.access_token,refresh:token.refresh_token || null}
  }

  async fetch(req) {
    const url = new URL(req.url)
    const redirect_uri = url.origin+"/callback"
    try {
      if (url.pathname === "/start" && req.method === "POST") {
        const state = crypto.randomUUID()
        await this.db.put("pending",{state,redirect_uri,until:Date.now()+600000})
        const query = new URLSearchParams({client_id:this.env.NOTION_CLIENT_ID,
          response_type:"code",owner:"user",redirect_uri,state})
        return reply({url:"https://api.notion.com/v1/oauth/authorize?"+query})
      }
      if (url.pathname === "/callback" && req.method === "GET") {
        const pending = await this.db.get("pending")
        const code = url.searchParams.get("code")
        if (!pending || pending.until <= Date.now() || pending.redirect_uri !== redirect_uri ||
            pending.state !== url.searchParams.get("state") || !code ||
            !await this.db.delete("pending")) return reply("Invalid or expired login",400)
        const token = await this.exchange({grant_type:"authorization_code",code,redirect_uri})
        await this.read(token)
        await this.db.put("token",token)
        return reply("연결 완료. AI 업무 위젯 앱으로 돌아가 갱신을 눌러 주세요.")
      }
      if (url.pathname !== "/tasks" || req.method !== "GET") return reply("Not found",404)
      let token = await this.db.get("token")
      if (!token) return reply("Connect Notion",401)
      let data
      try { data = await this.read(token) }
      catch (e) {
        if (!e.message.includes("(401)")) throw e
        if (!token.refresh) return reply("Reconnect",401)
        this.renew ??= this.exchange({grant_type:"refresh_token",refresh_token:token.refresh})
          .then(async next=>{
            if ((await this.db.get("token"))?.access === token.access) await this.db.put("token",next)
            return next
          }).finally(()=>{this.renew=null})
        token = await this.renew
        data = await this.read(token)
      }
      return reply({...data,complete:true,fetchedAt:Date.now()})
    } catch {
      return reply("Notion 조회 실패. Agent Tasks 접근 권한과 연결 설정을 확인하세요.",502)
    }
  }

  async read(token) {
    const dataSourceId = this.env.DATA_SOURCE_ID
    const response = await fetch("https://api.notion.com/v1/data_sources/"+encodeURIComponent(dataSourceId), {
      headers:{Authorization:"Bearer "+token.access,"Notion-Version":"2025-09-03"}
    })
    if (!response.ok) throw Error("Schema ("+response.status+")")
    const options = (await response.json()).properties?.["담당 AI"]?.select?.options
    if (!Array.isArray(options)) throw Error("Missing agent options")
    const agents = options.map(o=>o.name).filter(name=>!/^(gemini|제미나이|gpt)$/i.test(name.trim()))
    const {tasks, agentLimits, completions} = await fetchAllTasks({token:token.access,dataSourceId})
    let activities = [], activityError = null
    try { activities = await fetchActivity(token.access) }
    catch { activityError = "활동 DB 조회 실패 · Notion 연결 및 공유 권한 확인" }
    return {agents,completions:completions.filter(c=>agents.includes(c.agent)),tasks:tasks.filter(task=>agents.includes(task.agent)),agentLimits:agentLimits.filter(limit=>agents.includes(limit.agent)),activities,activityError}
  }
}
