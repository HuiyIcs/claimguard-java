// Live demo test. Writes a synthetic application to the local workspace.
import { chromium } from 'playwright-core'
import assert from 'node:assert/strict'
import {writeFileSync} from 'node:fs'
const browser=await chromium.launch({channel:'msedge',headless:true})
let p
const errors=[]
const pages={}
const url='http://127.0.0.1:5173/'
const sample=process.argv[2]==='--receipt-only'
const id=sample?String(process.argv[3]||Date.now()).slice(-7):process.argv[2]||String(Date.now()).slice(-7)
const name='研发工作站采购 '+id
console.log('run',id)
const button=s=>p.getByRole('button',{name:s,exact:true}).first()
const click=s=>button(s).click()
async function shot(s){
 await p.waitForTimeout(650)
 await p.screenshot({path:'../target/v2-'+s+'.png',fullPage:true})
 assert.equal(await p.evaluate(()=>document.documentElement.scrollWidth-window.innerWidth),0,s)
}
async function sign(role){
 console.log('sign',role)
 if(pages[role]){p=pages[role];await p.reload()}
 else{
  p=pages[role]=await browser.newPage({locale:'zh-CN',viewport:{width:1440,height:930}})
  p.setDefaultTimeout(14000)
  p.on('pageerror',e=>{errors.push(e.message); console.error(e.message)})
  p.on('response',r=>{if(r.status()>=400)console.error('HTTP',r.status(),r.url())})
  await p.goto(url+'#'+role)
  await click('进入工作台')
 }
 await p.locator('aside').waitFor()
 if(await p.locator('.detail').count()){
  await p.locator('.detail .nav-back').click()
  await p.locator('.detail').waitFor({state:'hidden'})
 }
}
async function open(role){
 await sign(role)
 if(role!=='employee')await click('全部单据')
 else await click('我的单据')
 await p.locator('.record').filter({hasText:name}).first().click()
 await p.locator('.detail').waitFor()
}
async function fixture(){
 const uri=await p.evaluate(id=>{
  const el=document.createElement('canvas')
  el.width=960;el.height=450
  const c=el.getContext('2d')
  c.fillStyle='white';c.fillRect(0,0,960,450)
  c.fillStyle='#203554';c.font='bold 42px Microsoft YaHei'
  c.fillText('模拟收据   /   仅限系统测试',50,80)
  c.font='38px Arial'
  c.fillText('RECEIPT: '+id,50,170)
  c.fillText('TOTAL: 12800.00',50,250)
  c.font='32px Microsoft YaHei'
  c.fillText('研发工作站一台      合成测试数据',50,350)
  return el.toDataURL()
 },id)
 const buffer=Buffer.from(uri.split(',')[1],'base64')
 writeFileSync(sample?'../target/new-receipt.png':'../target/synthetic-receipt.png',buffer)
 await p.locator('input[type="file"]').setInputFiles({name:'测试收据.png',mimeType:'image/png',buffer})
 await click('识别票据')
 await p.locator('.receipt pre').waitFor({state:'attached',timeout:24000})
 console.log('OCR',await p.locator('.receipt pre').textContent())
 await click('填入金额 ¥12800.00')
 await click('填入编号 '+id)
 assert.equal(Number(await p.getByPlaceholder('0.00').inputValue()),12800)
 assert.equal(await p.getByPlaceholder('按制度需提供票据编号').inputValue(),id)
 if(!sample)await shot('ocr')
}
async function decision(role,info){
 await open(role)
 await p.locator('textarea').fill(info?'请补充设备采购比价说明。':'已核对测试材料，同意。')
 await shot(role+'-approval')
 await click(info?'退回补件':'通过审批')
 await click(info?'确认退回':'确认通过')
 await p.locator('textarea').waitFor({state:'hidden'})
}
async function review(){
 await open('finance')
 await click('开始智能审核')
 await p.locator('.decision').waitFor({timeout:300000})
 await p.getByText(/当前审批节点/).waitFor()
 await click('读取 Agent 检查点')
 await p.getByText(/Redis · [1-9][0-9]* 个检查点/).waitFor()
 console.log('checkpoint',await p.getByText(/Redis ·/).textContent())
 await shot('review')
}
try{
 if(sample){
  await sign('employee')
  await click('新建报销')
  await fixture()
  console.log('PASS receipt only',id)
 }else {
 if(!process.argv[2]){
  await sign('employee')
  await click('新建报销')
  await p.getByPlaceholder('例如：杭州客户拜访差旅费用').fill(name)
  await p.locator('form select').first().selectOption('it_equipment')
  await p.getByPlaceholder('填写商家或服务方').fill('合成设备供应商')
  await p.getByPlaceholder('具体商品、服务内容或行程').fill('研发服务器工作站一台')
  await p.getByPlaceholder('这笔费用用于什么业务？').fill('项目研发测试环境部署')
  await fixture()
  await click('提交报销')
  await click('确认提交')
  await p.locator('.detail').waitFor()
  console.log('submitted')
 }
 const phase=Number(process.argv[3]||0)
 if(phase<=0)await review()
 if(phase<=1)await decision('manager',true)
 if(phase<=2){
  await open('employee')
  await click('补充材料并重提')
  await p.getByPlaceholder('具体商品、服务内容或行程').fill('已完成三方比价，选取最低报价的研发测试工作站一台。')
  await shot('resubmit')
  await click('重新提交');await click('确认提交')
  await p.locator('.detail .received').waitFor()
 }
 if(phase<=3)await review()
 if(phase<=4)await decision('manager',false)
 if(phase<=5)await decision('director',false)
 await clickIfNeeded()
 async function clickIfNeeded(){
  await open('finance')
  await click('校验审计链')
  await p.getByText('校验通过 · 7 条事件').waitFor()
  await p.getByRole('button',{name:/查看明细/}).first().click()
  const receipt=p.locator('dialog img')
  await receipt.waitFor()
  await receipt.evaluate(img=>img.decode())
  assert.equal(await receipt.evaluate(img=>img.naturalWidth),960)
  await shot('receipt')
 }
 await open('employee')
 await p.locator('.detail .approved').waitFor()
 await p.getByText('已核对测试材料，同意。').waitFor()
 await shot('result')
 assert.deepEqual(errors,[])
 console.log('PASS',id)
 }
}catch(e){
 if(p){console.error((await p.locator('body').innerText()).slice(-550));await shot('failure')}
 throw e
}finally{await browser.close()}
