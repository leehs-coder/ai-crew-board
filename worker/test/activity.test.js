import {test} from 'node:test';
import assert from 'node:assert/strict';
import {fetchActivity,effectiveActivity} from '../src/activity.js';
const ids=['441b2deb-569c-8178-9277-c35ce269e14b','441b2deb-569c-819b-915f-f26074d11e88','441b2deb-569c-8116-85e3-e06f012129a5','441b2deb-569c-819d-8215-cc232a0b69a9','441b2deb-569c-81bc-b5ac-ef52d0ed657a','441b2deb-569c-813a-b0b7-cf0ff2d95a49'];
const names=['Dot','Muse','Pickle','막둥이','Keyring','Cue'];
const page=(id,name)=>({id,properties:{'에이전트명':{title:[{plain_text:name}]},'활동 상태':{select:{name:'채팅 중'}},'현재 활동 요약':{rich_text:[{plain_text:'[개별 채팅] 대화'}]},'마지막 확인 시각':{date:{start:'2026-12-25T01:00:00Z'}},'상태 출처':{select:{name:'연동 이벤트'}}}});
const response=rows=>async()=>Response.json({results:rows,has_more:false});
test('six fixed rows are matched by ID and name',async()=>{
 const list=await fetchActivity('test',response(ids.map((id,i)=>page(id,names[i]))));
 assert.deepEqual(list.map(x=>x.agent),names); assert.ok(list.every(x=>x.status==='채팅 중'));
});
test('duplicates, swapped IDs and missing rows are unknown',async()=>{
 const list=await fetchActivity('test',response([page(ids[0],'Dot'),page(ids[0],'Dot'),page(ids[1],'Pickle')]));
 assert.ok(list.every(x=>x.status==='확인 불가'));
});
test('HTTP failure and broken pagination are rejected',async()=>{
 await assert.rejects(fetchActivity('test',async()=>new Response('',{status:403})));
 await assert.rejects(fetchActivity('test',async()=>Response.json({results:[],has_more:true})));
});
test('status expiry and malformed, future, or missing evidence fail closed',()=>{
 const now=Date.parse('2026-12-25T12:00:00Z');
 for (const [status,ttl] of Object.entries({'채팅 중':300000,'작업 중':1800000,'응답 대기':86400000,'휴식 중':43200000})) {
   const row={status,checkedAt:new Date(now-ttl).toISOString(),source:'연동 이벤트',summary:''};
   assert.equal(effectiveActivity(row,now).effectiveStatus,'확인 불가');
   assert.equal(effectiveActivity(row,now-1).effectiveStatus,status);
 }
 for (const checkedAt of [null,'bad',new Date(now+1).toISOString()]) assert.equal(effectiveActivity({status:'작업 중',checkedAt,source:'연동 이벤트'},now).effectiveStatus,'확인 불가');
 assert.equal(effectiveActivity({status:'작업 중',checkedAt:new Date(now).toISOString()},now).effectiveStatus,'확인 불가');
 assert.equal(effectiveActivity({status:'휴식 중',checkedAt:new Date(now-10000).toISOString(),source:'사용자 지정',summary:'복귀 2026-12-25T11:59:59Z'},now).effectiveStatus,'확인 불가');
});
