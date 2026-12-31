// Read-only browser check for the local demo, including a live embedding request.
import { chromium } from 'playwright-core'
import assert from 'node:assert/strict'
const browser = await chromium.launch({ channel: 'msedge', headless: true })
const page = await browser.newPage({ locale: 'zh-CN', viewport: {width:1440,height:950} })
const errors = []
page.setDefaultTimeout(12000)
page.on('pageerror', e => errors.push(e.message))
page.on('response', r => { if (r.status() >= 400) errors.push(r.status()+' '+r.url()) })
const click = name => page.getByRole('button', {name,exact:true}).click()
async function inspect(name) {
  for(const width of [1440,390,1024]){
    await page.setViewportSize({width,height:width===390?844:950})
    await page.waitForTimeout(450)
    await page.screenshot({path:'../target/v2-'+name+'-'+width+'.png',fullPage:true})
    assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth-window.innerWidth),0,name+width)
  }
  console.log('PASS', name)
}
try {
  await page.goto('http://127.0.0.1:5173/#admin')
  await click('进入工作台')
  await page.locator('.account-row').first().waitFor()
  assert.ok(await page.locator('.account-row').count() >= 7)
  assert.equal(await page.getByRole('button',{name:'全部单据'}).count(),0)
  await inspect('accounts')
  await click('新增账号')
  await page.getByText('保存账号').waitFor()
  await page.keyboard.press('Escape')
  await page.getByText('保存账号').waitFor({state:'hidden'})
  await click('模型监控')
  await page.locator('.call-row').first().waitFor()
  await inspect('monitor')
  await page.locator('.rates select').selectOption({index:1})
  await page.locator('.rates input').first().fill('1')
  await page.locator('.rates input').last().fill('2')
  assert.match(await page.locator('.rates strong').innerText(),/^¥[0-9]+[.][0-9]{6}$/)
  await click('制度手册')
  await page.getByPlaceholder('搜索制度名称、编号或正文').fill('住宿每晚上限')
  await click('智能检索')
  await page.getByText(/BM25 与本地向量检索/).waitFor({timeout:110000})
  const first=await page.locator('.semantic summary').first().innerText()
  console.log(first)
  assert.match(first,/住宿/)
  await inspect('hybrid')
  assert.deepEqual(errors,[])
} catch (e) {
  console.error(errors,(await page.locator('body').innerText()).slice(-380))
  throw e
} finally { await browser.close() }
