import test from "node:test"
import assert from "node:assert/strict"
import worker,{Account} from "../src/index.js"

test("device authorization, OAuth state, one-time callback and complete snapshot",async()=>{
  const store=new Map()
  const env={DEVICE_KEY:"x".repeat(64),NOTION_CLIENT_ID:"client",NOTION_CLIENT_SECRET:"test",DATA_SOURCE_ID:"id"}
  const a=new Account({storage:{get:k=>store.get(k),put:(k,v)=>store.set(k,v),delete:k=>store.delete(k)}},env)
  env.ACCOUNT={idFromName:x=>x,get:()=>a}
  const call=(path,method="GET",key=env.DEVICE_KEY)=>worker.fetch(new Request("https://example.org"+path,
    {method,headers:{Authorization:"Bearer "+key}}),env)
  assert.equal((await call("/tasks","GET","wrong")).status,403)
  assert.equal((await call("/tasks")).status,401)
  const login=await (await call("/start","POST")).json()
  const state=new URL(login.url).searchParams.get("state")
  const cb="/callback?code=test&state="
  assert.equal((await call(cb+"bad")).status,400)
  a.exchange=async()=>({access:"secret"})
  a.read=async()=>({tasks:[]})
  assert.equal((await call(cb+state)).status,200)
  assert.equal((await call(cb+state)).status,400)
  const result=await (await call("/tasks")).json()
  assert.equal(result.complete,true)
  assert.equal(result.access,undefined)
  a.read=async()=>{throw Error("partial")}
  assert.equal((await call("/tasks")).status,502)
})

test("reads new and idle agents from Notion and excludes Gemini and GPT", async t=>{
  const a = new Account({storage:{}},{DATA_SOURCE_ID:"id"})
  t.mock.method(globalThis,"fetch",async url=>Response.json(url.endsWith("/query")
    ? {results:["Gemini","GPT"].map(name=>({properties:{업무명:{title:[]},상태:{status:{name:"진행중"}},"담당 AI":{select:{name}}}})),has_more:false}
    : {properties:{"담당 AI":{select:{options:["GPT","Gemini","막둥이","Pickle","New"].map(name=>({name}))}}}}))
  const data=await a.read({access:"test"})
  assert.deepEqual({agents:data.agents,tasks:data.tasks,agentLimits:data.agentLimits},{agents:["막둥이","Pickle","New"],tasks:[],agentLimits:[]})
  assert.equal(data.activities.length,6)
})

test("activity access failure retains tasks and reports activity unavailable", async t=>{
  const a = new Account({storage:{}},{DATA_SOURCE_ID:"id"})
  t.mock.method(globalThis,"fetch",async url=>{
    if (url.includes("441b2deb-569c-812c-a4be-000bad8fa098")) return new Response('',{status:403})
    return Response.json(url.endsWith('/query') ? {results:[],has_more:false} : {properties:{"담당 AI":{select:{options:[{name:'Dot'}]}}}})
  })
  const result=await a.read({access:'test'})
  assert.deepEqual(result.agents,['Dot'])
  assert.deepEqual(result.activities,[])
  assert.match(result.activityError,/조회 실패/)
})
