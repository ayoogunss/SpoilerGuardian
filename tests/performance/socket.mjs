// Node 24. Run with local.sh socket against an isolated API and database.
import { execFileSync } from 'node:child_process'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { setTimeout as delay } from 'node:timers/promises'
import { randomUUID } from 'node:crypto'

const { tokens, accounts } = JSON.parse(readFileSync(0, 'utf8'))
const [author, reader, moderator, locked] = tokens
const host = '127.0.0.1:18085'
const path = 'discussions/6'
const clients = []
const deadline = setTimeout(() => { throw Error('Socket check timed out') }, 60000)

async function request(token, route, expected, body, method = 'POST', target = host) {
  const headers = { 'Content-Type': 'application/json' }
  if (token) headers.Authorization = 'Bearer ' + token
  const result = await fetch('http://' + target + '/api/' + route, {
    method, headers, body: body && JSON.stringify(body),
  })
  assert.equal(result.status, expected, route)
  if (expected === 200 && route.endsWith('/live')) assert.equal(result.headers.get('cache-control'), 'no-store')
  const text = await result.text()
  return text ? JSON.parse(text) : null
}

async function ticket(token, episode = 6) {
  return (await request(token, 'discussions/' + episode + '/live', 200)).ticket
}

function connect(value, target = host) {
  const socket = new WebSocket('ws://' + target + '/ws/discussions')
  const frames = []
  const ready = Promise.withResolvers()
  const closed = Promise.withResolvers()
  socket.onopen = () => socket.send(value)
  socket.onmessage = ({ data }) => {
    frames.push(data)
    if (data === 'ready') ready.resolve()
  }
  socket.onclose = event => closed.resolve(event.code)
  clients.push(socket)
  return { frames, ready: ready.promise, closed: closed.promise }
}

async function denied(value) {
  const client = connect(value)
  assert.equal(await client.closed, 1008)
  assert.deepEqual(client.frames, [])
}

async function approve(id) {
  await request(moderator, 'moderation/posts/' + id + '/review', 200,
    { revision: 1, decision: 'EPISODE_ONLY' })
}

async function relayCheck() {
  const container = process.env.SG_CACHE_ID
  const channel = 'guardian:v1:discussions'
  const docker = (...args) => execFileSync('docker', args, { encoding: 'utf8', timeout: 10000 }).trim()
  const redis = (...args) => docker('exec', container, 'redis-cli', '--raw', ...args)
  async function subscribers() {
    for (let i = 0; i < 60; i++) {
      if (redis('PUBSUB', 'NUMSUB', channel) === channel + '\n2') return
      await delay(200)
    }
    assert.fail('Expected two Redis subscribers')
  }
  const peer = '127.0.0.1:18086'
  const login = async creds => (await request(null, 'auth/login', 200, creds, 'POST', peer)).accessToken
  const peerToken = await login(accounts.Reader)
  await request(await login(accounts.Locked), path + '/live', 403, undefined, 'POST', peer)
  const remote = connect((await request(peerToken, path + '/live', 200, undefined, 'POST', peer)).ticket, peer)
  const local = connect(await ticket(author))
  const events = client => client.frames.filter(frame => frame !== 'ping')
  await Promise.all([local.ready, remote.ready, subscribers()])
  const { id } = await request(author, path + '/posts', 202, { body: 'relay sentinel', requestId: randomUUID() })
  await delay(500)
  for (const client of [local, remote]) assert.deepEqual(events(client), ['ready'])
  await approve(id)
  while (events(local).length < 2 || events(remote).length < 2) await delay(30)
  const signal = events(local)[1]
  assert.match(signal, /^changed:[0-9a-f-]{36}$/)
  assert.equal(redis('PUBLISH', channel, '6:' + signal.slice(8)), '2')
  redis('PUBLISH', channel, '6:untrusted text')
  await delay(600)
  for (const client of [local, remote]) assert.deepEqual(events(client), ['ready', signal])
  const route = path + '/posts/' + id + '/reaction'
  docker('stop', container)
  await request(moderator, route, 204, { reaction: 'LIKE' }, 'PUT')
  while (events(local).length < 3) await delay(30)
  assert.equal(events(remote).length, 2)
  docker('start', container)
  await subscribers()
  await request(author, route, 204, { reaction: 'LIKE' }, 'PUT')
  while (events(local).length < 4 || events(remote).length < 3) await delay(30)
  assert.deepEqual(events(remote), ['ready', signal, events(local)[3]])
  await measureReplies(peer, peerToken, remote)
  console.log('Two API servers passed authorization, fan-out, replay, outage and recovery checks.')
}

async function measureReplies(peer, recipient, remote) {
  const posts = path + '/posts'
  const inbox = path + '/notifications'
  const changes = () => remote.frames.filter(frame => frame.startsWith('changed:')).length
  const root = await request(recipient, posts, 202, { requestId: randomUUID(), body: 'question' }, 'POST', peer)
  const before = changes()
  await approve(root.id)
  while (changes() === before) await delay(2)
  const samples = []
  for (let i = 0; i < 33; i++) {
    const reply = await request(author, posts, 202, {
      requestId: randomUUID(), parentId: root.id, body: 'answer ' + i,
    })
    // Vary arrival relative to the server's fixed-delay flush.
    await delay((73 * i) % 200)
    const previous = changes()
    const start = performance.now()
    await approve(reply.id)
    while (changes() === previous) await delay(2)
    const alerts = await request(recipient, inbox, 200, undefined, 'GET', peer)
    const elapsed = performance.now() - start
    assert.deepEqual(alerts, [{ parentId: root.id, replyId: reply.id, revision: 1 }])
    if (i >= 3) samples.push(Math.round(elapsed * 10) / 10)
    await request(recipient, inbox + '/' + reply.id + '/1/read', 204, undefined, 'PUT', peer)
  }
  assert.deepEqual(await request(recipient, inbox, 200, undefined, 'GET', peer), [])
  assert(remote.frames.every(frame => /^(ready|ping|changed:[0-9a-f-]{36})$/.test(frame)))
  console.log('Notification ms in run order', JSON.stringify(samples))
  samples.sort((a, b) => a - b)
  console.log('Approval through peer inbox GET, ms', { p50: samples[14], p95: samples[28], max: samples[29] })
}

async function singleServerCheck() {
  await request(null, path + '/live', 401)
  await request(locked, path + '/live', 403)
  await denied(randomUUID())
  const value = await ticket(reader)
  const first = connect(value)
  await first.ready
  await denied(value)
  const second = connect(await ticket(author))
  const unrelated = connect(await ticket(reader, 4))
  await Promise.all([second.ready, unrelated.ready])
  const payload = { body: 'pending sentinel', requestId: randomUUID() }
  const { id } = await request(author, path + '/posts', 202, payload)
  await delay(550)
  assert.deepEqual(first.frames, ['ready'])
  await approve(id)
  while (first.frames.length < 2 || second.frames.length < 2) await delay(25)
  assert.match(first.frames[1], /^changed:[a-f0-9-]{36}$/)
  assert.deepEqual(first.frames, second.frames)
  await approve(id)
  await delay(550)
  assert.equal(first.frames.length, 2)
  const outstanding = await ticket(reader)
  await request(reader, 'progress/episodes/5', 204, undefined, 'DELETE')
  await denied(outstanding)
  await request(author, 'auth/logout', 204)
  await request(moderator, path + '/posts/' + id + '/reaction', 204, { reaction: 'LIKE' }, 'PUT')
  assert.deepEqual(await Promise.all([first.closed, second.closed]), [1008, 1008])
  assert.equal(first.frames.length, 2)
  assert.deepEqual(first.frames, second.frames)
  assert.deepEqual(unrelated.frames, ['ready'])
  console.log('Socket authorization, isolation, safe event, replay, unwatch and logout checks passed.')
}

try {
  if (accounts) await relayCheck()
  else await singleServerCheck()
} finally {
  clearTimeout(deadline)
  for (const socket of clients) socket.close()
}
