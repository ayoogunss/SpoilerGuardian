const { chromium } = require('playwright-core')
const assert = require('node:assert/strict')

async function test() {
  const browser = await chromium.launch({ executablePath: process.env.CHROMIUM_PATH })
  try {
    for (const width of [360, 1280]) {
      const page = await browser.newPage({ viewport: { width, height: 860 } })
      const failures = []
      page.on('pageerror', error => failures.push(error.message))
      page.on('response', response => {
        if (!response.ok() || response.url().includes('/api/')) failures.push(response.url())
      })
      page.setDefaultTimeout(6000)
      await page.goto(process.env.DEMO_URL || 'http://127.0.0.1:18117/SpoilerGuardian/')
      await page.getByText('Try spoiler protection').click()
      assert.equal(await page.locator('header .brand').count(), 1)
      assert.equal(await page.locator('header a[href*="github.com"]').count(), 0)
      const buttons = page.getByRole('button', { name: 'Discuss', exact: true })
      assert.equal(await buttons.count(), 2)
      const gap = page.getByLabel('Episode 3')
      await gap.check()
      assert.equal(await buttons.count(), 4)
      await buttons.last().click()
      await page.getByText('Sample discussion').waitFor()
      await gap.uncheck()
      assert.equal(await page.locator('blockquote').count(), 0)
      await page.getByText('Ember Keep').click()
      assert.equal(await buttons.count(), 2)
      await gap.check()
      await page.getByText('Night Signals').click()
      assert.equal(await buttons.count(), 2)
      await page.getByText('Reset demo').click()
      assert(await page.evaluate(() => [...document.images].every(i => i.naturalWidth > 0)
        && document.documentElement.scrollWidth <= innerWidth))
      assert.deepEqual(failures, [])
      console.log('Demo checks passed at', width)
      await page.close()
    }
  } finally { await browser.close() }
}
test().catch(error => { console.error(error); process.exitCode = 1 })
