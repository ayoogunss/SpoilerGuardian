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
    await page.addInitScript(() => {
      window.liveSockets = []
      window.liveFrames = []
      const NativeSocket = window.WebSocket
      window.WebSocket = class extends NativeSocket {
        constructor(...args) {
          super(...args)
          if (new URL(this.url).pathname === '/ws/discussions') {
            window.liveSockets.push(this)
            this.addEventListener('message', event => window.liveFrames.push(event.data))
          }
        }
      }
    })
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
      await wait(page, 'Live')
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
    await wait(reader, 'No approved messages here yet.')
    await reader.getByLabel('New post').fill('Draft survives live updates')
    await approve(mod, 'Opening theme')
    await wait(reader, 'Opening theme')
    assert.equal(await reader.getByLabel('New post').inputValue(), 'Draft survives live updates')
    await reader.getByLabel('Sort discussion').selectOption('old')
    await button(reader, '♥ 0 · Like')
    await wait(reader, '♥ 1 · Undo')
    for (const page of [reader, mod]) {
      assert(await page.locator('.thread').evaluate(el => el.scrollWidth <= el.clientWidth
        && document.documentElement.scrollWidth <= innerWidth))
    }
    await wait(author, '♥ 1 · Like')
    await button(reader, 'Replies')
    await reader.getByLabel('Reply', { exact: true }).fill('Great soundtrack')
    await button(reader, 'Send reply')
    await wait(reader, 'Submitted for review.')
    await approve(mod, 'Great soundtrack')
    await wait(reader, 'Great soundtrack')
    await wait(author, 'New reply to your post')
    assert.equal(await reader.getByText('New reply to your post').count(), 0)
    await button(author, 'Close discussion')
    await button(author.locator('.tracked > div').nth(5), 'Discuss')
    await wait(author, 'New reply to your post')
    await button(author, 'View replies')
    await wait(author, 'Great soundtrack')
    await button(author, 'Mark as read')
    await wait(author, 'Marked as read.')
    await author.locator('.reply-alert').waitFor({ state: 'detached' })
    await button(author, '← All posts')
    await button(reader, '← All posts')
    await button(reader, 'Report')
    await button(reader, 'Send report')
    await wait(reader, 'Report sent.')
    await button(mod, 'Moderate')
    await button(mod, 'View reports')
    await button(mod, 'Dismiss report')
    await wait(mod, 'Queue clear.')
    await button(author, 'Edit')
    await author.getByLabel('Edit message').fill('Unreviewed marker')
    // Hold the next ticket until an edit commits while this reader is disconnected.
    const reconnect = Promise.withResolvers()
    await reader.route('**/api/discussions/6/live', async route => {
      await reconnect.promise
      await route.continue()
    })
    await reader.evaluate(() => window.liveSockets.at(-1).close())
    await wait(reader, 'Reconnecting…')
    await button(author, 'Save edit')
    await wait(author, 'Edit awaiting review.')
    reconnect.resolve()
    await wait(reader, 'Live')
    await wait(reader, 'No approved messages here yet.')
    assert.equal(await reader.getByText('Unreviewed marker').count(), 0)
    for (const page of [author, reader, mod]) {
      const frames = await page.evaluate(() => window.liveFrames)
      assert(frames.some(frame => frame.startsWith('changed:')))
      assert(frames.every(frame => /^(ready|ping|changed:[0-9a-f-]{36})$/.test(frame)))
    }
    await reader.keyboard.press('Escape')
    await reader.locator('.thread').waitFor({ state: 'detached' })
    assert.deepEqual(errors, [])
    console.log('Four-account discussion browser check passed.')
  } finally { await browser.close() }
}
run().catch(error => { console.error(error); process.exitCode = 1 })
