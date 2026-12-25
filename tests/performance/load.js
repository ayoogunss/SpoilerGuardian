// Local disposable fixtures only. The private input is removed by local.sh.
import http from 'k6/http'
import { sleep } from 'k6'
import { SharedArray } from 'k6/data'
import { Counter, Trend } from 'k6/metrics'

const tokens = new SharedArray('sessions', () => JSON.parse(open(__ENV.SG_WORK + '/sessions.json')))
const feed = __ENV.PROFILE === 'feed'
const success = new Counter('valid_reads')
const denied = new Counter('valid_denials')
const invalid = new Counter('invalid_responses')
const leaks = new Counter('unexpected_content')
const latency = new Trend('read_ms', true)
const starts = new Counter('participating_vus')
const ids = []
for (let i = 4999; ids.length < 20; i--) if (i % 5 >= 2) ids.push(i)

export const options = {
  vus: Number(__ENV.USERS),
  duration: __ENV.SECONDS_PER_RUN + 's',
  summaryTrendStats: ['p(50)', 'p(95)', 'p(99)', 'max'],
  thresholds: { invalid_responses: ['count==0'], unexpected_content: ['count==0'] },
}

export default function () {
  if (__ITER === 0) starts.add(1)
  const locked = feed && __VU % 10 === 0
  const url = 'http://127.0.0.1:18085/api/' + (feed ? 'discussions/6/posts?size=20&before=5000' : 'shows/1')
  const response = http.get(url, {
    headers: feed ? { Authorization: 'Bearer ' + tokens[__VU - 1] } : {},
    responseCallback: http.expectedStatuses(locked ? 403 : 200),
    timeout: '5s', redirects: 0,
  })
  const body = response.body || ''
  const leak = body.includes('protected') || (locked && (body.length > 0 || response.status === 200))
  let valid = locked && response.status === 403 && !body
  if (!locked && response.status === 200) {
    try {
      const value = response.json()
      valid = feed
        ? value.items.length === 20 && value.nextBefore === ids[19] &&
          value.items.every((item, i) => item.id === ids[i] && item.body === 'visible ' + ids[i])
        : value.id === 1 && value.title === 'Night Signals'
    } catch { valid = false }
  }
  invalid.add(!valid || leak ? 1 : 0)
  leaks.add(leak ? 1 : 0)
  if (valid && !leak) {
    if (locked) denied.add(1)
    else {
      success.add(1)
      latency.add(response.timings.duration)
    }
  }
  sleep(0.25)
}

export function handleSummary(data) {
  const values = key => data.metrics[key]?.values || {}
  const result = {
    profile: __ENV.PROFILE, users: Number(__ENV.USERS), seconds: Number(__ENV.SECONDS_PER_RUN),
    started: values('participating_vus').count, requests: values('http_reqs').count,
    reads: values('valid_reads').count,
    denials: values('valid_denials').count || 0, errors: values('invalid_responses').count,
    unexpectedContent: values('unexpected_content').count, ms: values('read_ms'),
  }
  return { stdout: JSON.stringify(result) + '\n' }
}
