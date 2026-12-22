// Run via tests/performance/local.sh browser against disposable accounts.
const { chromium } = require('playwright-core')
const assert = require('node:assert/strict')
const accounts = JSON.parse(require('node:fs').readFileSync(0, 'utf8'))
const button = (page, name) => page.getByRole('button', { name, exact: true }).click()
const wait = (page, text) => page.getByText(text, { exact: true }).waitFor()

async function run() {
  const browser = await chromium.launch({ executablePath: process.env.CHROMIUM_PATH })
  const errors = []
  async function open(name, width) {
    const page = await browser.newPage({ viewport: { width, height: 850 } })
    page.setDefaultTimeout(15000)
    page.on('pageerror', error => errors.push(error.message))
    await page.goto('http://127.0.0.1:5173/#show/1')
    await page.locator('.login-button').click()
    const form = page.locator('.account-dialog form')
    await form.locator('[name=email]').fill(accounts[name].email)
    await form.locator('[name=password]').fill(accounts[name].password)
    await button(form, 'Log in')
    const row = page.locator('.tracked > div').nth(5)
    if (name === 'Locked') {
      await wait(row, 'Locked · Reveal')
      assert.equal(await row.locator('.discuss').count(), 0)
    } else {
      await button(row, 'Discuss')
      await wait(page, 'No approved messages here yet.')
    }
    return page
  }
  async function approve(page, text) {
    await button(page, 'Moderate')
    await button(page, 'Review pending')
    await wait(page, text)
    await button(page, 'Approve for this episode')
    await wait(page, 'Queue clear.')
    await button(page, '← All posts')
    await page.locator('.thread article').first().waitFor()
  }
  try {
    const author = await open('Author', 1280)
    const reader = await open('Reader', 320)
    const mod = await open('Moderator', 1024)
    await open('Locked', 390)
    await author.getByLabel('New post').fill('Opening theme')
    await button(author, 'Submit post')
    await wait(author, 'Submitted for review.')
    await button(reader, 'Refresh')
    await wait(reader, 'No approved messages here yet.')
    await approve(mod, 'Opening theme')
    await button(reader, 'Refresh')
    await wait(reader, 'Opening theme')
    await reader.getByLabel('Sort discussion').selectOption('old')
    await button(reader, '♥ 0 · Like')
    await wait(reader, '♥ 1 · Undo')
    for (const page of [reader, mod]) {
      assert(await page.locator('.thread').evaluate(el => el.scrollWidth <= el.clientWidth
        && document.documentElement.scrollWidth <= innerWidth))
    }
    await button(reader, 'Replies')
    await reader.getByLabel('Reply', { exact: true }).fill('Great soundtrack')
    await button(reader, 'Send reply')
    await wait(reader, 'Submitted for review.')
    await approve(mod, 'Great soundtrack')
    await button(reader, 'Refresh')
    await wait(reader, 'Great soundtrack')
    await button(reader, '← All posts')
    await button(reader, 'Report')
    await button(reader, 'Send report')
    await wait(reader, 'Report sent.')
    await button(mod, 'Moderate')
    await button(mod, 'View reports')
    await button(mod, 'Dismiss report')
    await wait(mod, 'Queue clear.')
    await button(author, 'Refresh')
    await button(author, 'Edit')
    await author.getByLabel('Edit message').fill('Unreviewed marker')
    await button(author, 'Save edit')
    await wait(author, 'Edit awaiting review.')
    await button(reader, 'Refresh')
    await wait(reader, 'No approved messages here yet.')
    assert.equal(await reader.getByText('Unreviewed marker').count(), 0)
    await reader.keyboard.press('Escape')
    await reader.locator('.thread').waitFor({ state: 'detached' })
    assert.deepEqual(errors, [])
    console.log('Four-account discussion browser check passed.')
  } finally { await browser.close() }
}
run().catch(error => { console.error(error); process.exitCode = 1 })
