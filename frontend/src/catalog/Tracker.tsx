import { Discussion } from '../discussion/Discussion'
import { createContext, useContext, useEffect, useRef, useState, type ReactNode } from 'react'
import type { Session } from '../auth/session'
import { Meter } from './Library'
import { usePrivate, type Summary } from './privateData'
import { date } from './shared'

type Props = { session: Session; showId: number; children: ReactNode }
type Progress = { saved: boolean; watchedEpisodeIds: number[]; summary: Summary }
type Episode = { id: number; number: number | null; airedOn: string | null }
type Access = { id: number; unlocked: boolean; special: boolean }
type Controls = {
  session: Session
  progress?: Progress
  busy: boolean
  revision: number
  update: (path: string, add: boolean) => void
}
const Tracking = createContext<Controls | null>(null)

export function Tracker({ session, showId, children }: Omit<Props, 'session'> & { session: Session | null }) {
  if (!session) return <><p className="tracking-hint">Log in to save this show, track episodes and unlock titles and discussions.</p>{children}</>
  return <PrivateTracker session={session} showId={showId}>{children}</PrivateTracker>
}

function PrivateTracker({ session, showId, children }: Props) {
  const { data, error, reload, pending, version } = usePrivate<Progress>(session, '/api/progress/shows/' + showId)
  const [saving, setSaving] = useState(false)
  const [failed, setFailed] = useState(false)
  async function update(path: string, add: boolean) {
    if (saving || pending || !data) return
    setSaving(true)
    setFailed(false)
    try {
      const response = await session.api(path, add ? 'PUT' : 'DELETE')
      if (!response.ok) throw new Error()
    } catch {
      setFailed(true)
    } finally {
      reload()
      setSaving(false)
    }
  }
  return <Tracking.Provider value={{ session, progress: data, busy: saving || pending || !data, revision: version, update }}>
    <div className="tracking-box" aria-live="polite">
      {error ? <p className="feedback">Couldn’t load progress. <button onClick={reload}>Retry</button></p> : data ? <>
        <Meter summary={data.summary} />
        <button className="save-show" aria-pressed={data.saved} aria-disabled={saving || pending}
          onClick={() => update('/api/watchlist/' + showId, !data.saved)}>
          {data.saved ? '✓ In watchlist' : '+ Add to watchlist'}
        </button>
      </> : <p>Updating progress…</p>}
    </div>
    {failed && <p role="alert">Couldn’t confirm that change. Check your progress and try again.</p>}
    <p className="tracking-hint">Watch regular episodes in order to unlock titles and discussions. Specials are optional.</p>
    {children}
  </Tracking.Provider>
}

export function TrackedEpisodes({ episodes, children }: { episodes: Episode[]; children: ReactNode }) {
  const controls = useContext(Tracking)
  if (!controls || !episodes.length) return children
  if (!controls.progress) return <div aria-busy="true">{children}</div>
  return <EpisodePage controls={controls} episodes={episodes} />
}

function EpisodePage({ controls, episodes }: { controls: Controls; episodes: Episode[] }) {
  const ids = episodes.map(episode => episode.id).join(',')
  const path = '/api/spoilers/episodes/' + episodes[0].id + '/access?ids=' + ids
  const { data, error, reload, pending } = usePrivate<Access[]>(controls.session, path, controls.revision)
  if (error) return <p className="feedback" role="alert">Couldn’t check episode locks. <button onClick={reload}>Retry</button></p>
  if (!data) return <p className="feedback" role="status">Checking episode locks…</p>
  return <div className="episode-grid tracked">
    {episodes.map(episode => <EpisodeRow key={episode.id} episode={episode} controls={controls}
      access={pending || controls.busy ? undefined : data.find(entry => entry.id === episode.id)} />)}
  </div>
}

function EpisodeRow({ episode, access, controls }: { episode: Episode; access?: Access; controls: Controls }) {
  const watched = controls.progress?.watchedEpisodeIds.includes(episode.id)
  const label = access?.special ? 'Special · ' + date(episode.airedOn)
    : episode.number === null ? 'Unnumbered' : 'Episode ' + episode.number

  return <div>
    <label className="marker">
      <input type="checkbox" aria-label={label + ' watched'} checked={!!watched} aria-disabled={controls.busy || !access}
        onChange={() => access && controls.update('/api/progress/episodes/' + episode.id, !watched)} />
      <span><strong>{label}</strong>{!access?.special && <small>{date(episode.airedOn)}</small>}</span>
    </label>
    {access ? <TitleControl key={controls.revision} session={controls.session} label={label} access={access} />
      : <span role="status">Checking…</span>}
    {access?.unlocked && <Discussion session={controls.session} episode={episode.id} label={label}
      show={controls.progress!.summary.title} />}
  </div>
}

function TitleControl({ session, label, access }: { session: Session; label: string; access: Access }) {
  const [title, setTitle] = useState<string>()
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const dialog = useRef<HTMLDialogElement>(null)
  async function read(reveal: boolean) {
    dialog.current?.close()
    setLoading(true)
    setError('')
    try {
      const response = await session.api('/api/spoilers/episodes/' + access.id + (reveal ? '/reveal' : ''),
        reveal ? 'POST' : 'GET')
      if (response.status === 403) return setError('This title is protected.')
      if (!response.ok) throw new Error()
      const result = await response.json()
      setTitle(result.title || 'Title unavailable')
    } catch {
      setError('Couldn’t load the title. Try again.')
    } finally {
      setLoading(false)
    }
  }

  return <>
    <button className="title-action" disabled={loading}
      onClick={() => title ? setTitle(undefined) : access.unlocked ? read(false) : dialog.current?.showModal()}>
      {loading ? 'Loading…' : title ? 'Hide title' : access.unlocked ? 'Show title' : 'Locked · Reveal'}
    </button>
    {title && <p className="episode-title" role="status">{title}</p>}
    {error && <p role="alert">{error}</p>}
    <dialog ref={dialog} className="reveal" aria-labelledby={'confirm-' + access.id}>
      <h2 id={'confirm-' + access.id}>Reveal this title?</h2>
      <p>{label} may spoil episodes you haven’t seen. Revealing it won’t change your progress.</p>
      <div><button autoFocus onClick={() => dialog.current?.close()}>Keep locked</button>
        <button className="save-show" onClick={() => read(true)}>Reveal once</button></div>
    </dialog>
  </>
}
