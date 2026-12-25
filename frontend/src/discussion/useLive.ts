import { useEffect, useEffectEvent, useState } from 'react'
import type { Session } from '../auth/session'

export function useLive(session: Session, episode: number, reload: () => void) {
  const [status, setStatus] = useState('Connecting…')
  const refresh = useEffectEvent(reload)

  useEffect(() => {
    const controller = new AbortController()
    const { signal } = controller
    let socket: WebSocket | undefined
    let timer: number
    let attempts = 0

    function retry() {
      if (signal.aborted) return
      setStatus('Reconnecting…')
      const delay = Math.min(15000, 500 * 2 ** Math.min(attempts++, 5))
      timer = window.setTimeout(connect, delay + Math.random() * 250)
    }

    async function connect() {
      try {
        const response = await session.api('/api/discussions/' + episode + '/live', 'POST', signal)
        if (signal.aborted) return
        if ([401, 403, 404].includes(response.status)) {
          setStatus('Live access ended')
          refresh()
          return
        }
        if (!response.ok) return retry()
        const { ticket } = await response.json()
        if (signal.aborted) return
        const url = new URL('/ws/discussions', location.href)
        url.protocol = location.protocol === 'https:' ? 'wss:' : 'ws:'
        const ws = new WebSocket(url)
        socket = ws
        timer = window.setTimeout(() => ws.close(), 10000)
        ws.onopen = () => { if (!signal.aborted) ws.send(ticket) }
        ws.onmessage = event => {
          if (signal.aborted) return
          window.clearTimeout(timer)
          timer = window.setTimeout(() => ws.close(), 40000)
          if (event.data === 'ready') {
            attempts = 0
            setStatus('Live')
            // Cover changes committed between the initial GET and subscription, or during downtime.
            refresh()
          } else if (typeof event.data === 'string' && event.data.startsWith('changed:')) {
            refresh()
          }
        }
        ws.onclose = event => {
          window.clearTimeout(timer)
          if (signal.aborted) return
          if (event.code === 1008) refresh()
          retry()
        }
      } catch {
        retry()
      }
    }

    connect()
    return () => {
      controller.abort()
      window.clearTimeout(timer)
      socket?.close()
    }
  }, [session, episode])

  return status
}
