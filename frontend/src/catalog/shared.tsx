export type Listing = { id: number; title: string; premieredOn: string | null; sourceUrl: string }
export type Page<T> = { items: T[]; page: number; size: number; hasNext: boolean }

export function Pager({ data, change, label }: { data: Page<unknown>; change: (page: number) => void; label: string }) {
  if (!data.page && !data.hasNext) return null
  return <nav className="pager" aria-label={label}>
    <button disabled={!data.page} onClick={() => change(data.page - 1)}>← Previous</button>
    <span aria-live="polite">Page {data.page + 1}</span>
    <button disabled={!data.hasNext} onClick={() => change(data.page + 1)}>Next →</button>
  </nav>
}

export function artwork(show: Listing) {
  if (show.sourceUrl.includes('/shows/169/')) return 'desert'
  if (show.sourceUrl.includes('/shows/31396/')) return 'citadel'
  return 'sunset'
}

const dates = new Intl.DateTimeFormat('en-US', { dateStyle: 'medium', timeZone: 'UTC' })
export function date(value: string | null) {
  return value ? dates.format(new Date(value)) : 'Date unknown'
}

export function Credit({ source = 'https://www.tvmaze.com/' }: { source?: string }) {
  return <p className="credit">Data from <a href={source}>TVmaze</a> · <a href="https://www.tvmaze.com/api#licensing">CC BY-SA</a> · Adapted for display</p>
}
