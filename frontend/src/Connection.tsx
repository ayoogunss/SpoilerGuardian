import { useEffect, useState } from 'react'

async function checkBackend(signal: AbortSignal) {
  const [about, health] = await Promise.all(
    ['/api/about', '/actuator/health'].map(async path => {
      const response = await fetch(path, { signal, cache: 'no-store' })
      if (!response.ok) throw new Error('Service unavailable')
      return response.json()
    }),
  )
  return about?.name === 'SpoilerGuardian' && health?.status === 'UP'
}

export default function Connection() {
  const [status, setStatus] = useState<'checking' | 'online' | 'offline'>('checking')
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    const controller = new AbortController()
    const signal = AbortSignal.any([controller.signal, AbortSignal.timeout(5000)])
    checkBackend(signal).catch(() => false).then(online => {
      if (!controller.signal.aborted) setStatus(online ? 'online' : 'offline')
    })
    return () => controller.abort()
  }, [attempt])

  return (
    <div className="connection" role="status">
      <span className={status} />
      {status === 'online' ? 'API online' : status === 'checking' ? 'Checking API…' : 'API offline'}
      {status === 'offline' && (
        <button onClick={() => { setStatus('checking'); setAttempt(attempt + 1) }}>Retry</button>
      )}
    </div>
  )
}
