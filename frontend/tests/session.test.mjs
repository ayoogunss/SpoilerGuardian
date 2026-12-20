import test from 'node:test'
import assert from 'node:assert/strict'
import { login } from '../src/auth/session.ts'

const tokens = { accessToken: 'first', refreshToken: 'single-use', expiresIn: 600 }
const profile = { id: 1, username: 'viewer', role: 'USER' }

function mockApi(t, handle) {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  t.mock.method(globalThis, 'fetch', async (url, options) => {
    const route = url.split('/').at(-1)
    assert.equal(options.credentials, 'omit')
    if (route === 'login') return Response.json(tokens)
    if (route === 'me') {
      assert.equal(options.headers.get('Authorization'), 'Bearer first')
      return Response.json(profile)
    }
    return handle(route, options)
  })
}

test('logout waits for a pending rotation and revokes the replacement without restarting renewal', async t => {
  const rotation = Promise.withResolvers()
  const calls = []
  mockApi(t, (route, options) => {
    calls.push(route)
    if (route === 'refresh') {
      assert.deepEqual(JSON.parse(options.body), { refreshToken: 'single-use' })
      return rotation.promise
    }
    assert.equal(options.headers.get('Authorization'), 'Bearer new')
    return new Response(null, { status: 204 })
  })
  const session = await login('viewer@example.com', 'test password', assert.fail)
  assert.deepEqual(session.account, profile)
  t.mock.timers.tick(540000)
  const ending = session.logout()
  assert.deepEqual(calls, ['refresh'])
  rotation.resolve(Response.json({ ...tokens, accessToken: 'new', refreshToken: 'new-refresh' }))
  await ending
  t.mock.timers.tick(600000)
  assert.deepEqual(calls, ['refresh', 'logout'])
})

test('lost refresh response ends the session without retrying a possibly spent token', async t => {
  let attempts = 0
  const ended = Promise.withResolvers()
  mockApi(t, () => {
    attempts++
    throw new TypeError('offline')
  })
  await login('viewer@example.com', 'test password', ended.resolve)
  t.mock.timers.tick(540000)
  await ended.promise
  t.mock.timers.tick(600000)
  assert.equal(attempts, 1)
})

test('logout after access expiry renews once before retrying', async t => {
  const calls = []
  mockApi(t, (route, options) => {
    calls.push(route)
    if (route === 'refresh') return Response.json({ ...tokens, accessToken: 'next' })
    return new Response(null, { status: options.headers.get('Authorization') === 'Bearer next' ? 204 : 401 })
  })
  const session = await login('viewer@example.com', 'test password', assert.fail)
  await session.logout()
  assert.deepEqual(calls, ['logout', 'refresh', 'logout'])
})

test('concurrent private reads share one renewal and use the replacement token', async t => {
  let rotations = 0
  mockApi(t, (route, options) => {
    if (route === 'refresh') {
      rotations++
      return Response.json({ ...tokens, accessToken: 'next' })
    }
    assert.equal(options.cache, 'no-store')
    assert.equal(options.redirect, 'error')
    return options.headers.get('Authorization') === 'Bearer next'
      ? Response.json({}) : new Response(null, { status: 401 })
  })
  const session = await login('viewer@example.com', 'test password', assert.fail)
  const results = await Promise.all([session.api('/api/watchlist'), session.api('/api/progress/shows')])
  assert(results.every(result => result.ok))
  assert.equal(rotations, 1)
  await assert.rejects(session.api('https://example.org/api/watchlist'))
})

test('a late private response cannot return data after logout', async t => {
  const late = Promise.withResolvers()
  mockApi(t, route => route === 'logout' ? new Response(null, { status: 204 }) : late.promise)
  const session = await login('viewer@example.com', 'test password', assert.fail)
  const read = session.api('/api/watchlist')
  await Promise.resolve()
  await session.logout()
  late.resolve(Response.json({ title: 'private' }))
  await assert.rejects(read, /Session ended/)
})
