// Local demo only. Creates a synthetic claim and approves it with a separate browser context.
import { chromium } from 'playwright-core'
import assert from 'node:assert/strict'
const browser = await chromium.launch({ channel: 'msedge', headless: true })
const errors = []
const base = 'http://127.0.0.1:5173/'
async function create(role) {
  const page = await browser.newPage({ viewport: { width: 1440, height: 920 }, locale: 'zh-CN' })
  page.on('pageerror', (e) => {
    errors.push(e.message)
    console.error(e.message)
  })
  page.on('console', (m) => {
    if (m.type() === 'error') console.error(m.text())
  })
  page.setDefaultTimeout(9000)
  await page.goto(base + '#' + role)
  return page
}
async function snap(p, name) {
  await p.waitForTimeout(650)
  await p.screenshot({ path: '../target/' + name + '.png', fullPage: true })
  const overflow = await p.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)
  assert.equal(overflow, 0, name + ' overflows ' + overflow)
}
const click = (p, s) => p.getByRole('button', { name: s, exact: true }).first().click()
const name = '项目交付加班餐 ' + Date.now().toString().slice(-5)
let p
try {
  p = await create('employee')
  await snap(p, 'login')
  await click(p, '进入工作台')
  await p.locator('.hero').waitFor()
  await snap(p, 'employee')
  await click(p, '新建报销')
  await p.getByPlaceholder('例如：杭州客户拜访差旅费用').fill(name)
  await p.locator('form select').first().selectOption('meal')
  await p.getByPlaceholder('0.00').fill('320')
  await p.getByPlaceholder('填写商家或服务方').fill('青禾食堂')
  await p.getByPlaceholder('实际用餐人数').fill('2')
  await p.getByPlaceholder('按制度需提供票据编号').fill('MEAL-' + Date.now())
  await p.getByPlaceholder('这笔费用用于什么业务？').fill('产品评审工作餐')
  await p.getByPlaceholder('具体商品、服务内容或行程').fill('两人晚餐，项目组加班讨论上线方案')
  await snap(p, 'form')
  await click(p, '添加一笔费用')
  assert.equal(await p.getByPlaceholder('0.00').count(), 2)
  await p.getByRole('button', { name: '删除' }).last().click()
  await click(p, '提交报销')
  await click(p, '确认提交')
  await p.locator('.detail').waitFor()
  await snap(p, 'submitted')
  const emp = p
  p = await create('finance')
  await click(p, '进入工作台')
  await p.locator('.hero').waitFor()
  await click(p, '进入审核队列')
  await p.locator('.record').filter({ hasText: name }).click()
  await click(p, '开始智能审核')
  await p.getByRole('button', { name: '通过审批' }).waitFor({ timeout: 300000 })
  await snap(p, 'review')
  await p.locator('textarea').fill('演示单，已核对加班事由及超标说明。')
  await click(p, '通过审批')
  await click(p, '确认通过')
  await p.locator('.detail .pill.approved').waitFor()
  await click(p, '校验审计链')
  await p.getByText('校验通过 · 3 条事件').waitFor()
  await snap(p, 'verified')
  await p.keyboard.press('Escape')
  await click(p, '审核概览')
  await snap(p, 'finance')
  p = emp
  await p.keyboard.press('Escape')
  await click(p, '刷新数据')
  await p.locator('.record').filter({ hasText: name }).locator('.approved').waitFor()
  await click(p, '报销概览')
  await snap(p, 'updated')
  await p.setViewportSize({ width: 390, height: 844 })
  await snap(p, 'mobile')
  await p.locator('.record').filter({ hasText: name }).click()
  await p.getByText('演示单，已核对加班事由及超标说明。').waitFor()
  await snap(p, 'mobile-detail')
  assert.deepEqual(errors, [])
  console.log('PASS', name)
} catch (e) {
  if (p) {
    await snap(p, 'failure')
    console.log((await p.locator('body').innerText()).slice(-650))
  }
  throw e
} finally {
  await browser.close()
}
