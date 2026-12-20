import { useEffect, useState } from 'react'
import type { Session } from '../auth/session'

export type Summary = {
  showId: number
  title: string
  watchedRegular: number
  totalRegular: number
  status: 'NOT_STARTED' | 'IN_PROGRESS' | 'COMPLETED' | 'UNKNOWN'
}

export function usePrivate<T>(session: Session, path: string, revision = 0) {
  const [version, refresh] = useState(0)
  const [state, setState] = useState<{ path: string; version: number; revision: number; value?: T; error?: boolean }>()
  useEffect(() => {
    const controller = new AbortController()
    const { signal } = controller
    session.api(path, 'GET', signal).then(async response => {
      if (!response.ok) throw new Error()
      const value: T = await response.json()
      if (!signal.aborted) setState({ path, version, revision, value })
    }).catch(() => { if (!signal.aborted) setState({ path, version, revision, error: true }) })
    return () => controller.abort()
  }, [session, path, version, revision])
  const current = state?.path === path ? state : undefined
  const pending = current?.version !== version || current.revision !== revision
  return {
    data: current?.value,
    pending,
    error: !pending && current?.error,
    version,
    reload: () => refresh(n => n + 1),
  }
}
