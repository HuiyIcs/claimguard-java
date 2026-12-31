// Local demo only. Run after scripts/upgrade.mjs with a receipt number from the approved claim.
// Adds at most one pending synthetic claim per receipt through the employee API.
import assert from 'node:assert/strict'
import { chromium } from 'playwright-core'
const receipt = process.argv[2]
assert.match(receipt || '', /^\d{7}$/)
const base = 'http://127.0.0.1:5173'
const browser = await chromium.launch({channel:'msedge',headless:true})
const p = await browser.newPage({viewport:{width:1440,height:950},locale:'zh-CN'})
const errors = []
p.on('pageerror', e => errors.push(e.message))
const id = 'DUP-' + receipt
const button = text => p.getByRole('button',{name:text,exact:true}).first()
const url = '/api/claims/' + id
async function request(path, auth, body, headers = {}) {
  const res = await p.request.fetch(base + '/api/' + path, {
    method: body ? 'POST' : 'GET',
    data: body,
    headers: auth ? { Authorization:'Bearer '+auth, ...headers } : headers,
  })
  assert.ok(res.ok(), path + ' HTTP ' + res.status())
  return res.json()
}
try {
  const finance = (await request('login',null,{username:'finance',password:'Review-2026'})).token
  const existing = await request('claims',finance)
  const original = existing.find(r => r.status === 'approved' && r.claim.items.some(i => i.receipt_id === receipt))
  assert.ok(original, 'Requires an approved synthetic receipt')
  const target = existing.find(r => r.claim.claim_id === id)
  if (!target) {
    const employee = (await request('login',null,{username:'colleague',password:'Other-2026'})).token
    const date = new Date().toLocaleDateString('sv-SE')
    await request('claims',employee,{
      claim_id:id, employee_id:'EMP-006',department:'市场部', submitted_date:date,notes:'票据核对演示 · 市场部物料采购',
      items:[{item_id:'01',category:'office_supply',amount:280,expense_date:date,
        vendor:'合成印刷服务商',description:'展会宣传册印刷',business_purpose:'市场活动布展',receipt_id:receipt}],
    },{'Idempotency-Key':'demo-receipt-'+receipt})
  }
  const run = await p.request.get(base+url+'/receipt-matches',{headers:{Authorization:'Bearer '+finance}})
  assert.ok((await run.json()).some(m => m.claim_id===original.claim.claim_id))
  await p.goto(base+'/#finance')
  await button('进入工作台').click()
  await button('全部单据').click()
  await p.getByPlaceholder('搜索事由、单号、商家或工号').fill(id)
  await p.locator('.record').filter({hasText:id}).first().click()
  if (!target || target.status === 'received') await button('开始智能审核').click()
  await button('查找关联单据').click({timeout:240000})
  await p.locator('.pair').filter({hasText:original.claim.claim_id}).click()
  const panel = p.locator('.comparison')
  await panel.locator('.receipt-lines').waitFor()
  const body = await panel.innerText()
  assert.ok(body.includes('市场部') && body.includes('研发部') && body.includes('280.00') && body.includes('12,800.00'))
  await panel.getByRole('button',{name:/查看明细/}).first().click()
  const image = panel.locator('dialog[open] img[src]')
  await image.waitFor({state:'visible'})
  await image.evaluate(img => img.decode())
  assert.ok(await image.evaluate(img => img.naturalWidth > 0))
  await panel.getByText('关闭预览').click()
  for (const width of [1440,768,390]) {
    await p.setViewportSize({width,height:width===390?870:950})
    await panel.evaluate(el => el.scrollIntoView({block:'center'}))
    await p.waitForTimeout(500)
    assert.equal(await panel.locator('.receipt-lines > div:visible').count(), 2)
    assert.ok((await panel.innerText()).includes('12,800.00'))
    assert.ok(await p.locator('.detail .el-drawer__body').evaluate(el=>el.scrollWidth<=el.clientWidth))
    await p.screenshot({path:'../target/receipt-match-'+width+'.png'})
    if(width===1440)await panel.screenshot({path:'../target/receipt-panel.png'})
  }
  await button('刷新关联单').click()
  await p.locator('.pair').first().waitFor()
  assert.equal(await panel.locator('.receipt-lines').count(),0)
  assert.deepEqual(errors,[])
  console.log('PASS comparison, image, desktop and mobile, refresh:', id,original.claim.claim_id)
} catch(e) {
  console.log((await p.locator('body').innerText()).slice(-480))
  await p.screenshot({path:'../target/receipt-error.png'})
  throw e
} finally {
  await browser.close()
}
