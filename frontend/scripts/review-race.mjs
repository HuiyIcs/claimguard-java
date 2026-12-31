// Local demo only. Run once per fresh batch number. Creates one synthetic claim and calls the configured model.
import assert from 'node:assert/strict'
import { chromium } from 'playwright-core'
import { setTimeout as delay } from 'node:timers/promises'
const batch = process.argv[2]
assert.match(batch || '', /^\d{6,12}$/)
const base = 'http://127.0.0.1:5173'
const id = 'RACE-'+batch
const path = '/claims/'+id
const date = new Date().toLocaleDateString('sv-SE')
async function request(url, token, body, extra={}) {
  const res = await fetch(base+'/api'+url, {
    method:body?'POST':'GET',
    headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{}),...extra},
    body:JSON.stringify(body)
  })
  const data = await res.json()
  assert.ok(res.ok,url+' HTTP '+res.status+' '+(data.message||''))
  return data
}
const employee = (await request('/login',null,{username:'employee',password:'Claim-2026'})).token
const finance = (await request('/login',null,{username:'finance',password:'Review-2026'})).token
const existing = (await request('/claims',employee)).find(row=>row.claim.claim_id===id)
if (existing) throw Error('Choose an unused batch number')
await request('/claims',employee,{
  claim_id:id,employee_id:'EMP-001',department:'研发部',submitted_date:date,notes:'并发审核演示 · 研发培训教材印刷',
  items:[{item_id:'01',category:'office_supply',amount:175,expense_date:date,
    vendor:'合成印刷店',description:'培训材料装订与打印',business_purpose:'用于研发团队培训',receipt_id:'SIM-'+id}]
},{'Idempotency-Key':'demo-'+id})
const browser=await chromium.launch({channel:'msedge',headless:true})
const p=await browser.newPage({locale:'zh-CN',viewport:{width:1440,height:960}})
p.setDefaultTimeout(12000)
const errors=[]
p.on('pageerror',e=>errors.push(e.message))
const button=name=>p.getByRole('button',{name,exact:true}).first()
try {
  await p.goto(base+'/#finance')
  await button('进入工作台').click()
  await button('全部单据').click()
  await p.getByPlaceholder('搜索事由、单号、商家或工号').fill(id)
  await p.locator('.record').filter({hasText:id}).first().click()
  await button('开始智能审核').waitFor()
  const prior = (await request('/monitor',finance)).calls[0]?.time
  const first=request(path+'/review',finance,{}).then(data=>({data}),error=>({error}))
  let current
  for(let i=0;i<60;i++) {
    current=await request(path,finance)
    if(current.reviewing || current.status!=='received') break
    await delay(60)
  }
  console.log(id,'during',current.status,current.version,'reviewing',current.reviewing)
  assert.equal(current.reviewing,true)
  assert.equal(current.version,0)
  assert.equal('review_token' in current,false)
  const duplicate=p.waitForResponse(r=>r.url().endsWith(path+'/review') && r.request().method()==='POST')
  await button('开始智能审核').click()
  const res=await duplicate
  const conflict=await res.json()
  console.log('second request',res.status(),conflict.error)
  assert.equal(res.status(),409)
  assert.equal(conflict.error,'review_in_progress')
  await button('刷新审核进度').waitFor()
  assert.equal(await button('开始智能审核').count(),0)
  await p.waitForTimeout(450)
  await p.locator('.detail .card').filter({hasText:'无需重复发起'}).screenshot({path:'../target/review-busy.png'})
  const result=await first
  if(result.error) throw result.error
  const {claim,decision}=result.data
  assert.equal(claim.version,1)
  assert.equal(claim.reviewing,false)
  console.log('first request',claim.status,claim.version,'reviewing',claim.reviewing,'model',decision.model_action)
  await button('刷新审核进度').click()
  await p.locator('.detail .decision').first().waitFor()
  await p.getByText('审核依据',{exact:true}).first().waitFor()
  assert.equal(await button('刷新审核进度').count(),0)
  const events=await request(path+'/audit',finance)
  assert.deepEqual(events.map(x=>x.event_type),['claim_submitted','route_decided'])
  const verify=await request(path+'/audit/verify',finance)
  assert.equal(verify.ok,true)
  const calls=(await request('/monitor',finance)).calls.filter(c=>!prior || c.time>prior)
  console.log('audit',JSON.stringify(verify),'global chat requests observed during run',calls.length,[...new Set(calls.map(c=>c.model))])
  assert.deepEqual(errors,[])
  console.log('PASS two finance sessions, one route, UI progress and refresh')
} catch(e) {
  console.error(errors,(await p.locator('body').innerText()).slice(-330))
  await p.screenshot({path:'../target/review-race-fail.png'})
  throw e
} finally {await browser.close()}
