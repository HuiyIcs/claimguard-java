// Destructive account operations are confined to this process's in-memory H2 database.
// Run from frontend after the demo build and Maven package. No cloud credentials or Ollama needed.
import { chromium } from 'playwright-core'
import { preview } from 'vite'
import { spawn } from 'node:child_process'
import { createServer } from 'node:http'
import { join } from 'node:path'
import { once } from 'node:events'
import { setTimeout as delay } from 'node:timers/promises'
import assert from 'node:assert/strict'
import { createWriteStream } from 'node:fs'
const loop = '127.0.0.1'
const base = 'http://'+loop+':5197'
const upstream = 'http://'+loop+':18197'
const date = new Date().toLocaleDateString('sv-SE')
const offline = createServer((req,res)=>{res.writeHead(400,{'Content-Type':'application/json'});res.end('{"error":"test outage"}')})
offline.listen(0,loop)
await once(offline,'listening')
const accounts={EMPLOYEE:'Claim-2026',FINANCE:'Review-2026',MANAGER:'Manager-2026',DIRECTOR:'Director-2026',ADMIN:'Admin-2026',MARKETING:'Market-2026',COLLEAGUE:'Other-2026'}
const env={...process.env,LOADER_PATH:join(process.env.CLAIMGUARD_MAVEN_REPO || join(process.env.USERPROFILE, '.m2', 'repository'), 'com/h2database/h2/2.3.232/h2-2.3.232.jar'),
  SPRING_DATASOURCE_URL:'jdbc:h2:mem:accept;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1',
  SPRING_DATASOURCE_DRIVER_CLASS_NAME:'org.h2.Driver',SPRING_DATASOURCE_USERNAME:'sa',SPRING_DATASOURCE_PASSWORD:'',
  CLAIMGUARD_HYBRID_ENABLED:'false',CLAIMGUARD_REDIS_ENABLED:'false',CLAIMGUARD_AGENT_ENABLED:'true'}
for(const [k,v] of Object.entries(accounts))env['CLAIMGUARD_ACCOUNTS_'+k]=v
const log=createWriteStream('../target/acceptance-server.log')
const java=spawn('java.exe',['-cp','target/claimguard-0.1.0-SNAPSHOT.jar',
  'org.springframework.boot.loader.launch.PropertiesLauncher','--spring.profiles.active=local','--server.port=18197',
  '--server.address='+loop, '--management.health.redis.enabled=false','--claimguard.ollama-chat-port='+offline.address().port],{cwd:'..',env,windowsHide:true})
java.stdout.pipe(log,{end:false})
java.stderr.pipe(log,{end:false})
let server,browser,p
const errors=[]
const button = name=>p.getByRole('button',{name,exact:true}).first()
const click = name=>button(name).click()
const shot = name=>p.screenshot({path:'../target/accept-'+name+'.png',fullPage:true})
async function request(url,token,body,extra={},expected) {
  const r=await fetch(base+'/api'+url,{method:body?'POST':'GET',
    headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{}),...extra},body:JSON.stringify(body)})
  if(expected){ assert.equal(r.status,expected,url);return }
  assert.ok(r.ok,url+' HTTP '+r.status)
  return r.json()
}
async function token(name,pass=accounts[name.toUpperCase()]){
  return (await request('/login',null,{username:name,password:pass})).token
}
async function login(role) {
  if(p)await p.close()
  p=await browser.newPage({locale:'zh-CN',viewport:{width:1440,height:960}})
  p.setDefaultTimeout(15000)
  p.on('pageerror',e=>errors.push(e.message))
  await p.goto(base+'/#'+role)
  await click('进入工作台')
  await p.locator('aside .user').waitFor()
}
async function submit(id,amount) {
  await request('/claims',await token('employee'),{claim_id:id,employee_id:'EMP-001',department:'研发部',
    submitted_date:date,notes:amount>3000?'研发工作站采购':'研发培训资料印刷',
    items:[{item_id:'01',category:amount>3000?'it_equipment':'office_supply',amount,expense_date:date,
      vendor:'合成供应商',description:amount>3000?'图形工作站':'培训教材印制',receipt_id:'SIM-'+id,business_purpose:'研发中心技术培训'}]
  },{'Idempotency-Key':'test-'+id})
}
async function open(id,employee=false) {
  await click(employee?'我的单据':'全部单据')
  await p.getByPlaceholder('搜索事由、单号、商家或工号').fill(id)
  await p.locator('.record').filter({hasText:id}).first().click()
}
async function narrow() {
  await p.setViewportSize({width:390,height:844})
  await delay(420)
  assert.equal(await p.evaluate(()=>document.documentElement.scrollWidth-innerWidth),0)
}
try {
  let ready=false
  for(let i=0;i<150 && java.exitCode===null;i++) {
    await delay(500)
    try {
      if((await (await fetch(upstream+'/actuator/health')).json()).status==='UP'){ ready=true; break }
    }catch{}
  }
  assert.ok(ready && java.exitCode===null,'Isolated Java startup failed')
  server=await preview({configFile:false,preview:{host:loop,port:5197,strictPort:true,proxy:{'/api':{target:upstream}}}})
  browser=await chromium.launch({channel:'msedge',headless:true})
  const admin=await token('admin'), finance=await token('finance'), employee=await token('employee')
  await request('/admin/coverage',finance,undefined,{},403)
  await submit('QA-01',175)
  const path='/claims/QA-01'
  await login('employee')
  await open('QA-01',true)
  await click('撤回申请')
  await click('确认撤回')
  await button('修改并重新提交').waitFor()
  await delay(380)
  await shot('withdraw')
  await click('修改并重新提交')
  await p.locator('[name=description]').fill('印制 35 份研发培训教材')
  await click('重新提交')
  await click('确认提交')
  await p.locator('.detail .received').waitFor()
  assert.equal((await request(path,employee)).version,2)
  await p.locator('.detail .nav-back').click()
  await p.locator('nav button').filter({hasText:'消息中心'}).click()
  await p.locator('.mail-row').first().waitFor()
  assert.equal(await p.locator('.mail-row').count(),3)
  await p.locator('.el-message').first().waitFor({state:'hidden'})
  await shot('inbox')
  await narrow()
  await shot('inbox-mobile')
  await p.locator('.mail-row').first().click()
  await p.locator('.detail').waitFor()
  assert.equal((await request('/notices',employee))[0].unread,false)
  console.log('PASS employee withdrawal, correction, resubmit, 3 messages, read receipt, desktop and 390px')
  await login('finance')
  await open('QA-01')
  await click('开始智能审核')
  await button('重试智能审核').waitFor({timeout:60000})
  await p.getByText(/达到 100 元门槛/).waitFor()
  await delay(500)
  await shot('retry')
  await click('重试智能审核')
  const retryResponse=p.waitForResponse(r=>r.url().endsWith('/QA-01/retry') && r.request().method()==='POST',{timeout:60000})
  await click('确认重试')
  assert.equal((await retryResponse).status(),200)
  await p.getByText(/财务重试/).first().waitFor()
  await button('重试智能审核').waitFor({state:'hidden',timeout:60000})
  const failed=await request(path,finance)
  assert.equal(failed.retryable,false)
  assert.equal(failed.version,5)
  assert.equal(failed.status,'pending_human_review')
  await click('通过审批')
  await click('确认通过')
  await p.locator('.detail .approved').waitFor()
  const audit=await request(path+'/audit/verify',finance)
  assert.equal(audit.ok,true)
  assert.equal(audit.checked_events,7)
  console.log('PASS isolated model HTTP error, one retry, second failure to human, approval, audit 7/7')
  const big='/claims/QA-02'
  await submit('QA-02',12800)
  await request(big+'/review',finance,{})
  const lead = await token('manager')
  const mgr=(await request('/admin/accounts',admin)).find(a=>a.id==='MGR-001')
  assert.equal(mgr.name,'方宁')
  await request('/admin/accounts/MGR-001',admin,{...mgr,active:false,password:''})
  await request('/notices',lead,undefined,{},401)
  await login('admin')
  await button('补配人员').waitFor()
  await shot('gap')
  await narrow()
  await click('补配人员')
  const form=p.locator('.el-drawer form')
  assert.equal(await form.locator('select').first().inputValue(),'MANAGER')
  assert.equal(await form.locator('input[list]').inputValue(),'研发部')
  await form.locator('input').nth(0).fill('standin')
  await form.locator('input').nth(1).fill('接替主管')
  await form.locator('input[type=password]').fill('test-standin')
  await click('保存账号')
  await p.getByText('当前待处理单据均有可用的审核人员。').waitFor()
  const replacement=await token('standin','test-standin')
  assert.equal((await request('/notices',replacement))[0].claim_id,'QA-02')
  const next=await request(big+'/decision',replacement,{decision:'approve',expected_version:1})
  assert.equal(next.approval_role,'DIRECTOR')
  assert.equal((await request('/notices',replacement)).length,0)
  const director=await token('director')
  assert.equal((await request('/notices',director))[0].claim_id,'QA-02')
  const final=await request(big+'/decision',director,{decision:'approve',expected_version:2})
  assert.equal(final.status,'approved')
  assert.equal((await request(big+'/audit/verify',finance)).ok,true)
  console.log('PASS disabled account denied, administrator coverage and prefill, replacement manager, director handoff, final approval')
  assert.deepEqual(errors,[])
} catch(e) {
  if(p && !p.isClosed()){
    console.error(errors,(await p.locator('body').innerText()).slice(-520))
    await shot('fail')
  }
  throw e
} finally {
  if(browser)await browser.close()
  if(server)await server.close()
  offline.close()
  if(java.exitCode===null)java.kill()
  log.end()
}

