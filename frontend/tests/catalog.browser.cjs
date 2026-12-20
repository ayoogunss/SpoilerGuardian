// Optional integration test against the demo data. See README for browser setup.
const { chromium } = require('playwright-core')
const assert = require('node:assert/strict')

async function check(browser, width) {
  const page = await browser.newPage({ viewport: { width, height: 850 } })
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  page.setDefaultTimeout(10000)
  const checkWidth = async () => assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth))
  const search = page.getByRole('searchbox')
  const episodes = page.locator('.episode-grid')

  await page.goto(process.env.CATALOG_URL || 'http://127.0.0.1:5173/')
  await page.locator('.poster').first().waitFor()
  await page.evaluate(() => document.fonts.ready)
  await checkWidth()
  await page.getByRole('link', { name: 'Discover shows' }).click()
  await search.fill('unmatched8888')
  await search.press('Enter')
  await page.getByText('No matches.', { exact: false }).waitFor()
  await search.fill('clover')
  await search.press('Enter')
  await page.getByRole('link', { name: /Black Clover/i }).click()
  await episodes.waitFor()
  await checkWidth()
  const overview = page.locator('details p')
  assert(!await overview.isVisible())
  await page.locator('summary').click()
  assert(await overview.isVisible())
  await page.getByRole('button', { name: 'Next →' }).click()
  await page.getByText('Page 2', { exact: true }).waitFor()
  const season = page.getByRole('combobox', { name: 'Season' })
  await season.selectOption('2')
  await episodes.waitFor()
  assert.equal(await season.inputValue(), '2')
  await page.getByRole('link', { name: /Back to shows/ }).click()
  await search.waitFor()
  assert.equal(await search.inputValue(), 'clover')
  await page.getByRole('button', { name: 'Clear' }).click()
  await page.getByRole('link', { name: /Breaking Bad/i }).click()
  await episodes.waitFor()
  await page.reload()
  await episodes.waitFor()
  assert.equal(await season.locator('option').count(), 5)
  await page.locator('.brand').click()
  await search.waitFor()

  await page.route('**/api/shows?*', route => route.fulfill({ status: 503 }))
  await search.fill('bad')
  await search.press('Enter')
  await page.locator('.feedback[role=alert]').waitFor()
  await page.unroute('**/api/shows?*')
  await page.locator('.feedback button').click()
  await page.getByRole('link', { name: /Breaking Bad/i }).waitFor()
  assert.deepEqual(errors, [])
  console.log('Catalog passed at', width, 'px')
  await page.close()
}

async function run() {
  const browser = await chromium.launch({ executablePath: process.env.CHROMIUM_PATH })
  try {
    for (const width of [1366, 375, 320]) await check(browser, width)
  } finally {
    await browser.close()
  }
}
run().catch(error => { console.error(error); process.exitCode = 1 })
