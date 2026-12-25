// Node 24. Run with local.sh socket against an isolated API and database.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { setTimeout as delay } from 'node:timers/promises'
import { randomUUID } from 'node:crypto'

const [author, reader, moderator, locked] = JSON.parse(readFileSync(0, 'utf8'))
const host = '127.0.0.1:18085'
const path = 'discussions/6'
const clients = []
const deadline = setTimeout(() => { throw Error('Socket check timed out') }, 30000)

async function request(token, route, expected, body, method = 'POST') {
  const headers = { 'Content-Type': 'application/json' }
  if (token) headers.Authorization = 'Bearer ' + token
  const result = await fetch('http://' + host + '/api/' + route, {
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

function connect(value) {
  const socket = new WebSocket('ws://' + host + '/ws/discussions')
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

try {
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
} finally {
  clearTimeout(deadline)
  for (const socket of clients) socket.close()
}
