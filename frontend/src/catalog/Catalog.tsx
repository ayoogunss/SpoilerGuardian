import { useEffect, useRef, useState, type ReactNode } from 'react'
import './catalog.css'

type Listing = { id: number; title: string; premieredOn: string | null; sourceUrl: string }
type Details = Listing & { summary: string | null; genres: string[] }
type Season = { id: number; number: number; premieredOn: string | null }
type Episode = { id: number; number: number | null; airedOn: string | null }
type Page<T> = { items: T[]; page: number; size: number; hasNext: boolean }

function Resource<T>({ path, children }: { path: string; children: (data: T) => ReactNode }) {
  const [retry, setRetry] = useState(0)
  const [result, setResult] = useState<{ path: string; data?: T; error?: string }>()
  useEffect(() => {
    const controller = new AbortController()
    async function load() {
      const signal = AbortSignal.any([controller.signal, AbortSignal.timeout(10000)])
      const response = await fetch('/api/shows' + path, { signal })
      if (response.status === 404) return { path, error: 'This show or season is unavailable.' }
      if (!response.ok) throw new Error()
      return { path, data: await response.json() as T }
    }
    load().catch(() => ({ path, error: 'Couldn’t load the catalog. Check your connection.' }))
      .then(value => { if (!controller.signal.aborted) setResult(value) })
    return () => controller.abort()
  }, [path, retry])
  if (!result || result.path !== path) return <p className="feedback" role="status">Loading…</p>
  if (!result.data) return <p className="feedback" role="alert">{result.error}
    <button onClick={() => { setResult(undefined); setRetry(retry + 1) }}>Retry</button></p>
  return children(result.data)
}

function Pager({ data, change, label }: { data: Page<unknown>; change: (page: number) => void; label: string }) {
  if (!data.page && !data.hasNext) return null
  return <nav className="pager" aria-label={label}>
    <button disabled={!data.page} onClick={() => change(data.page - 1)}>← Previous</button>
    <span aria-live="polite">Page {data.page + 1}</span>
    <button disabled={!data.hasNext} onClick={() => change(data.page + 1)}>Next →</button>
  </nav>
}

function artwork(show: Listing) {
  if (show.sourceUrl.includes('/shows/169/')) return 'desert'
  if (show.sourceUrl.includes('/shows/31396/')) return 'citadel'
  return 'sunset'
}

const dates = new Intl.DateTimeFormat('en-US', { dateStyle: 'medium', timeZone: 'UTC' })
function date(value: string | null) {
  return value ? dates.format(new Date(value)) : 'Date unknown'
}

function Credit({ source = 'https://www.tvmaze.com/' }: { source?: string }) {
  return <p className="credit">Data from <a href={source}>TVmaze</a> · <a href="https://www.tvmaze.com/api#licensing">CC BY-SA</a> · Adapted for display</p>
}

export function Discovery() {
  const [term, setTerm] = useState('')
  const [query, setQuery] = useState('')
  const [page, setPage] = useState(0)
  const input = useRef<HTMLInputElement>(null)
  function search(value: string) {
    setQuery(value.trim())
    setPage(0)
  }
  function clear() {
    setTerm('')
    search('')
    input.current?.focus()
  }
  return <section className="catalog" id="discover" aria-labelledby="discover-title" tabIndex={-1}>
    <div className="catalog-bar">
      <h2 id="discover-title">Discover <em>shows</em></h2>
      <form role="search" onSubmit={event => { event.preventDefault(); search(term) }}>
        <svg width="21" height="21" viewBox="0 0 24 24" aria-hidden="true"><circle cx="10" cy="10" r="7"/><path d="M15 15l6 6"/></svg>
        <input type="search" ref={input} aria-label="Search shows" value={term} maxLength={100}
          placeholder="Search TV and anime" onChange={event => {
            setTerm(event.target.value)
            if (!event.target.value) search('')
          }} />
        <button>Search</button>
      </form>
    </div>
    {query && <p className="results" role="status">Results for “{query}” <button onClick={clear}>Clear</button></p>}
    <Resource<Page<Listing>> path={`?query=${encodeURIComponent(query)}&size=8&page=${page}`}>{data => <>
      {!data.items.length && <p className="feedback" role="status">{query
        ? 'No matches. Try another title.' : 'No shows have been imported yet.'}</p>}
      <div className="posters">
        {data.items.map(show => <a key={show.id} className={'poster ' + artwork(show)} href={'#show/' + show.id}>
          <span><small>{show.premieredOn?.slice(0, 4) ?? 'Year unknown'}</small>
            <strong>{show.title}</strong></span>
          <b aria-hidden="true">↗</b>
        </a>)}
      </div>
      <Pager label="Show pages" data={data} change={next => {
        setPage(next)
        document.getElementById('discover')?.focus()
        document.getElementById('discover')?.scrollIntoView()
      }}/>
    </>}</Resource>
    <Credit />
  </section>
}

function Episodes({ path }: { path: string }) {
  const [page, setPage] = useState(0)
  const start = useRef<HTMLDivElement>(null)
  return <div ref={start} tabIndex={-1}>
    <Resource<Page<Episode>> path={path + '?page=' + page}>{data => <>
      {!data.items.length && <p className="feedback">No episodes listed yet.</p>}
      <div className="episode-grid">
        {data.items.map(episode => <div key={episode.id}>
          <strong>{episode.number === null ? 'Unnumbered' : 'Episode ' + episode.number}</strong>
          <span>{date(episode.airedOn)}</span>
        </div>)}
      </div>
      <Pager label="Episode pages" data={data} change={next => {
        setPage(next)
        start.current?.focus()
        start.current?.scrollIntoView({ block: 'start' })
      }}/>
    </>}</Resource>
  </div>
}

function Seasons({ showId }: { showId: number }) {
  const [page, setPage] = useState(0)
  const [number, setNumber] = useState<number>()
  const path = '/' + showId + '/seasons'
  return <Resource<Page<Season>> path={path + '?page=' + page}>{data => {
    if (!data.items.length) return <p className="feedback">No seasons listed yet.</p>
    const selected = number ?? data.items[0].number
    return <>
      <div className="catalog-bar">
        <h2>Episode <em>guide</em></h2>
        <select aria-label="Season" value={selected} onChange={event => setNumber(Number(event.target.value))}>
          {data.items.map(season => <option key={season.id} value={season.number}>Season {season.number}</option>)}
        </select>
      </div>
      <Pager label="Season pages" data={data} change={next => { setNumber(undefined); setPage(next) }} />
      <Episodes key={selected} path={path + '/' + selected + '/episodes'} />
    </>
  }}</Resource>
}

export function ShowDetails({ id }: { id: string }) {
  const section = useRef<HTMLElement>(null)
  useEffect(() => {
    window.scrollTo(0, 0)
    section.current?.focus({ preventScroll: true })
  }, [id])
  return <section className="catalog details" ref={section} tabIndex={-1} aria-label="Show details">
    <a className="back" href="#discover">← Back to shows</a>
    <Resource<Details> path={'/' + id}>{show => <>
      <div className={'cover ' + artwork(show)}>
        <p>{show.genres.join('  /  ')}</p>
        <h1>{show.title}</h1>
        <p>Premiere · {date(show.premieredOn)}</p>
      </div>
      {show.summary && <details><summary>Show overview <span>May contain spoilers</span></summary>
        <p>{show.summary}</p></details>}
      <Credit source={show.sourceUrl} />
      <Seasons showId={show.id} />
    </>}</Resource>
  </section>
}
