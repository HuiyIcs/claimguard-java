// Local MySQL workspace. Adds four synthetic claims per fresh batch, including a matched control.
// Three of the four claims invoke the configured model. Use only with demo data.
import assert from 'node:assert/strict'
import { chromium } from 'playwright-core'
const base='http://127.0.0.1:5173'
const batch=process.argv[2]
assert.match(batch||'',/^\d{6,12}$/)
const date=new Date().toLocaleDateString('sv-SE')
async function request(url,token,body,extra={},expected) {
  const r=await fetch(base+'/api'+url,{method:body?'POST':'GET',
    headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{}),...extra},body:JSON.stringify(body)})
  if(expected){assert.equal(r.status,expected);return}
  assert.ok(r.ok,url+' HTTP '+r.status)
  return r.json()
}
const emp=(await request('/login',null,{username:'employee',password:'Claim-2026'})).token
const fin=(await request('/login',null,{username:'finance',password:'Review-2026'})).token
const admin=(await request('/login',null,{username:'admin',password:'Admin-2026'})).token
await request('/admin/coverage',fin,undefined,{},403)
assert.ok(Array.isArray(await request('/admin/coverage',admin)))
console.log('PASS finance denied admin coverage HTTP 403, admin allowed')
const list=await request('/claims',emp)
const records=[
  ['EDIT','培训讲义印刷','培训资料打印','用于研发中心技术培训',88],
  ['SEM','办公设备采购','办公椅垫，全部配发至广州办公室','仅供北京办公室使用',120],
  ['MATCH','办公设备采购','办公椅垫，全部配发至北京办公室','仅供北京办公室使用',120],
  ['BILL','研讨会物料采购','研讨会用打印纸及笔记本','用于研发中心年度研讨会',148],
]
for(const [code,notes,description,business_purpose,amount] of records){
  const id=code+'-'+batch
  const path='/claims/'+id
  const existing=list.find(r=>r.claim.claim_id===id)
  const claim={claim_id:id,employee_id:'EMP-001',department:'研发部',submitted_date:date,notes,
    items:[{item_id:'01',category:'office_supply',amount,expense_date:date,vendor:'合成办公用品店',
    description,business_purpose,receipt_id:code==='BILL'?null:'SIM-'+id}]}
  if(!existing)await request('/claims',emp,claim,{'Idempotency-Key':'demo-'+id})
  if(!existing && code==='EDIT'){
    await request(path+'/withdraw',emp,{expected_version:0})
    claim.items[0].description='培训资料打印及装订'
    await request(path+'/resubmit',emp,{claim,expected_version:1,files:[]})
    await request(path+'/withdraw',emp,{expected_version:2})
    const notices=(await request('/notices',emp)).filter(n=>n.claim_id===id)
    assert.equal(notices.length,4)
    await request('/notices/'+notices[1].id+'/read',emp,{})
    assert.equal((await request('/notices',emp)).find(n=>n.id===notices[1].id).unread,false)
    assert.ok(!(await request('/notices',fin)).some(n=>n.claim_id===id))
    assert.equal((await request(path,emp)).status,'withdrawn')
    console.log('PASS MySQL withdraw, resubmit, withdraw, 4 notices, read receipt and queue removal')
  }else if(!existing){
    const result=await request(path+'/review',fin,{})
    console.log(id,JSON.stringify({route:result.decision.action,model:result.decision.model_action,reason:result.decision.reason,
      policies:result.decision.policy_ids,codes:result.decision.findings.map(f=>f.code)}))
    const mismatch=result.decision.findings.some(f=>f.code==='recipient_scope_mismatch')
    if(code==='SEM') {
      assert.equal(result.decision.action,'human_review')
      assert.equal(mismatch,true)
    }
    if(code==='MATCH')assert.equal(mismatch,false)
    if(code==='BILL')assert.notEqual(result.decision.action,'auto_approve')
    assert.ok(!result.decision.policy_ids.includes('POL-ENT-001'))
  }
  const check=await request(path+'/audit/verify',fin)
  assert.equal(check.ok,true)
  console.log(id,'verified',check.checked_events)
}
const browser=await chromium.launch({channel:'msedge',headless:true})
try {
  const p=await browser.newPage({locale:'zh-CN',viewport:{width:1440,height:960}})
  p.setDefaultTimeout(12000)
  await p.goto(base+'/#employee')
  await p.getByRole('button',{name:'进入工作台'}).click()
  await p.locator('nav button').filter({hasText:'消息中心'}).click()
  await p.locator('.mail-row').first().waitFor()
  await p.screenshot({path:'../target/live-inbox.png'})
  await p.getByPlaceholder('搜索单号或消息').fill('EDIT-'+batch)
  await p.setViewportSize({width:390,height:844})
  await p.waitForTimeout(400)
  await p.screenshot({path:'../target/live-inbox-mobile.png',fullPage:true})
  assert.equal(await p.evaluate(()=>document.documentElement.scrollWidth-window.innerWidth),0)
  await p.locator('.mail-row').first().click()
  await p.getByRole('button',{name:'修改并重新提交'}).waitFor()
  await p.waitForTimeout(500)
  await p.screenshot({path:'../target/live-withdraw.png'})
  console.log('PASS mobile notices search, latest status and edit entry')
}finally{ await browser.close() }
