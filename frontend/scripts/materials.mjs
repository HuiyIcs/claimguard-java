// Local demo only. Run "node scripts/materials.mjs check 261230" once per synthetic batch.
// "show" keeps another synthetic example in needs_info for demos.
import assert from 'node:assert/strict'
import { chromium } from 'playwright-core'
const base = 'http://127.0.0.1:5173'
const [mode,batch] = process.argv.slice(2)
assert.match(batch || '', /^\d{6}$/)
assert.ok(['check','show'].includes(mode))
const date = new Date().toLocaleDateString('sv-SE')
async function api(path,token,body,extra={},expected) {
  const res = await fetch(base+'/api/'+path,{
    method:body?'POST':'GET',
    headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{}),...extra},
    body: JSON.stringify(body)
  })
  const data = await res.json()
  assert.ok(expected ? res.status===expected : res.ok,path+' HTTP '+res.status+' '+(data.message||''))
  return data
}
const employee = (await api('login',null,{username:'employee',password:'Claim-2026'})).token
const finance = (await api('login',null,{username:'finance',password:'Review-2026'})).token
const prefix = 'MAT-'+batch+'-'
const id = prefix+(mode==='check'?'02':'03')
const path = 'claims/'+id
const item = {item_id:'01',category:'office_supply',amount:148,expense_date:date,
  vendor:'合成文具供应商',description:'会议用打印纸及笔记本',business_purpose:'用于研发部培训工作坊',receipt_id:null}
const claim = {claim_id:id,employee_id:'EMP-001',department:'研发部',submitted_date:date,
  notes:'补件演示 · 研发部培训物料采购',items:[item]}
if(mode==='check') {
  const invalid = {...claim,claim_id:prefix+'EMPTY',items:[{...item,description:'',amount:65,business_purpose:'',receipt_id:'SIM-'+prefix+'EMPTY'}]}
  const error = await api('claims',employee,invalid,{'Idempotency-Key':'demo-'+invalid.claim_id},400)
  assert.match(error.message,/消费描述/)
  console.log('PASS blank description HTTP 400')
}
const existing = (await api('claims',employee)).find(row=>row.claim.claim_id===id)
if (!existing) await api('claims',employee,claim,{'Idempotency-Key':'demo-'+id})
if(!existing || existing.status==='received' && existing.version===0) {
  const {decision} = await api(path+'/review',finance,{})
  console.log(id,'model',decision.model_action,'route',decision.action)
}
const current = await api(path,employee)
if(current.status==='pending_human_review') {
  console.log('Human review required. Check the synthetic claim in the finance UI, then rerun after requesting the missing receipt.')
  process.exit(2)
}
const feedback = await api(path+'/feedback',employee)
assert.equal(feedback.materials.length,1,JSON.stringify(feedback))
assert.equal(feedback.materials[0].field,'receipt_id')
assert.equal(feedback.materials[0].item_id,'01')
assert.equal(feedback.materials[0].source,'rule')
console.log(id,JSON.stringify(feedback))
const browser = await chromium.launch({channel:'msedge',headless:true})
const p = await browser.newPage({viewport:{width:1440,height:980},locale:'zh-CN'})
const errors=[]
p.on('pageerror',e=>errors.push(e.message))
p.setDefaultTimeout(12000)
const button = name=>p.getByRole('button',{name,exact:true}).first()
try {
  await p.goto(base+'/#employee')
  await button('进入工作台').click()
  await button('我的单据').click()
  await p.getByPlaceholder('搜索事由、单号、商家或工号').fill(id)
  await p.locator('.record').filter({hasText:id}).first().click()
  await p.locator('.checklist .material').waitFor()
  await p.waitForTimeout(400)
  await button('补充材料并重提').click()
  await button('去填写').waitFor()
  assert.equal(await p.locator('header b').innerText(),'补充材料')
  await p.waitForTimeout(400)
  await p.locator('.checklist').screenshot({path:'../target/materials-panel.png'})
  await p.screenshot({path:'../target/materials-form.png',fullPage:true})
  await p.setViewportSize({width:390,height:844})
  await p.waitForTimeout(350)
  assert.equal(await p.evaluate(()=>document.documentElement.scrollWidth-window.innerWidth),0)
  await button('去填写').click()
  assert.deepEqual(await p.evaluate(()=>[document.activeElement.name,document.activeElement.closest('[data-line]')?.dataset.line]),['receipt_id','01'])
  await p.locator('[name=receipt_id]').fill('SIM-'+id)
  await button('已填写').waitFor()
  console.log('PASS 390px, focus 01:receipt_id, filled')
  if(mode==='check') {
    await button('重新提交').click()
    await button('确认提交').click()
    await p.locator('.detail .received').waitFor()
    assert.equal(await p.locator('.checklist').count(),0)
    assert.deepEqual(await api(path+'/feedback',employee),{comment:'',requirements:[],materials:[]})
    const record = await api(path,employee)
    assert.equal(record.status,'received')
    assert.equal(record.claim.items[0].receipt_id,'SIM-'+id)
    const verified = await api(path+'/audit/verify',finance)
    assert.equal(verified.ok,true)
    console.log('PASS resubmit, received, empty feedback, audit',JSON.stringify(verified))
  } else assert.equal((await api(path,employee)).status,'needs_info')
  assert.deepEqual(errors,[])
} catch(e) {
  console.error(errors,(await p.locator('body').innerText()).slice(-320))
  await p.screenshot({path:'../target/materials-fail.png'})
  throw e
} finally { await browser.close() }
