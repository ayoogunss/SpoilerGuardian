import { useEffect, useRef, useState } from 'react'
import type { Session } from '../auth/session'
import { artwork, Credit, date, Pager, type Listing, type Page } from './shared'
import { usePrivate, type Summary } from './privateData'
import './library.css'

export function Meter({ summary }: { summary: Summary }) {
  const { totalRegular, watchedRegular, status } = summary
  const labels = { NOT_STARTED: 'Not started', IN_PROGRESS: 'In progress', COMPLETED: 'Completed', UNKNOWN: 'Awaiting episode data' }
  return <div className="meter">
    <div><strong>{labels[status]}</strong><span>{watchedRegular} / {totalRegular} episodes</span></div>
    <progress aria-label="Regular episodes watched" value={watchedRegular} max={totalRegular || 1} />
  </div>
}

type Saved = Listing & { addedAt: string }

function Shelf({ session, history }: { session: Session; history: boolean }) {
  const [page, setPage] = useState(0)
  const [removing, setRemoving] = useState<number>()
  const [message, setMessage] = useState('')
  const path = history ? '/api/progress/shows' : '/api/watchlist'
  const { data, error, reload, pending } = usePrivate<Page<Saved | Summary>>(session, path + '?size=8&page=' + page)

  async function remove(show: Saved) {
    if (!data || removing) return
    setRemoving(show.id)
    try {
      const response = await session.api('/api/watchlist/' + show.id, 'DELETE')
      if (!response.ok) throw new Error()
      setMessage(show.title + ' removed. Viewing history kept.')
      if (page && data.items.length === 1) setPage(page - 1)
      else reload()
    } catch {
      setMessage('Couldn’t confirm removal. Please try again.')
    } finally {
      setRemoving(undefined)
    }
  }

  if (error) return <p className="feedback" role="alert">Couldn’t load your shows. <button onClick={reload}>Retry</button></p>
  if (!data) return <p className="feedback" role="status">Loading your shows…</p>
  return <>
    <p role="status" className="shelf-message">{message}</p>
    {!data.items.length && <div className="empty-shelf">
      <h3>{history ? 'No episodes marked yet' : 'Your watchlist is empty'}</h3>
      <p>{history ? 'Mark an episode watched to track your progress here.' : 'Open a show and select Add to watchlist to save it here.'}</p>
      <a className="back" href="#discover">Discover shows →</a>
    </div>}
    <div className="shelf">
      {data.items.map(item => 'addedAt' in item ?
        <article key={item.id}>
          <a href={'#show/' + item.id} className={'poster ' + artwork(item)}>
            <span><small>Saved {date(item.addedAt)}</small><strong>{item.title}</strong></span><b aria-hidden="true">↗</b>
          </a>
          <button className="remove" aria-label={'Remove ' + item.title} disabled={!!removing || pending}
            onClick={() => remove(item)}>{removing === item.id ? 'Removing…' : '− Remove'}</button>
        </article> :
        <a key={item.showId} className="history-card" href={'#show/' + item.showId}>
          <h3>{item.title} ↗</h3><Meter summary={item} />
        </a>)}
    </div>
    <Pager data={data} label="Library pages" change={next => { setPage(next); setMessage(''); window.scrollTo(0, 0) }} />
  </>
}

export function Library({ session }: { session: Session | null }) {
  const [history, setHistory] = useState(false)
  const title = useRef<HTMLHeadingElement>(null)
  useEffect(() => { title.current?.focus() }, [])
  return <section className="catalog details library">
    <a href="#discover" className="back">← Discover shows</a>
    <h1 ref={title} tabIndex={-1}>My <em>watchlist</em></h1>
    {session ? <>
      <div className="shelf-tabs">
        <button aria-pressed={!history} onClick={() => setHistory(false)}>Saved shows</button>
        <button aria-pressed={history} onClick={() => setHistory(true)}>Viewing history</button>
      </div>
      <Shelf session={session} key={String(history)} history={history} />
      <Credit />
    </> : <p>Log in to see your saved shows and viewing history.</p>}
  </section>
}
