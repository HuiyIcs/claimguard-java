import { chromium } from 'playwright-core'
import assert from 'node:assert/strict'
const browser = await chromium.launch({ channel: 'msedge', headless: true })
try {
  for (const role of ['employee', 'finance']) {
    const page = await browser.newPage({ viewport: { width: 1440, height: 920 }, locale: 'zh-CN' })
    page.on('pageerror', (e) => console.error(e))
    await page.goto('http://127.0.0.1:5173/#' + role)
    const snap = async (name) => {
      await page.waitForTimeout(850)
      await page.screenshot({ path: '../target/' + name + '.png', fullPage: true })
      assert.equal(
        await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth),
        0,
        name,
      )
    }
    await page.getByRole('button', { name: '进入工作台' }).click()
    await page.locator('.record').first().waitFor({ timeout: 10000 })
    await snap(role + '-desk')
    await page.setViewportSize({ width: 390, height: 844 })
    await snap(role + '-phone')
    await page.setViewportSize({ width: 1024, height: 768 })
    await snap(role + '-tablet')
    await page.getByRole('button', { name: '制度手册' }).click()
    await page.locator('input').fill('餐饮')
    await page.getByText('餐饮费用标准').waitFor({ timeout: 5000 })
    await page.getByText('退出登录').click()
    await page.locator('.entry').waitFor()
    await page.close()
    console.log('PASS', role)
  }
} finally {
  await browser.close()
}
