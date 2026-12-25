import { useEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import type { Session } from '../auth/session'
import { usePrivate } from '../catalog/privateData'
import { useLive } from './useLive'
import './discussion.css'

type Props = { session: Session; episode: number; label: string; show: string }
type Post = {
  id: number; revision: number; body: string; author: string; mine: boolean
  createdAt: string; myReaction: string | null; reactions: number
}
type Review = {
  postId: number; revision: number; body: string; parentId?: number
  id?: number; reason?: string; details?: string
}
type Page<T> = { items: T[]; nextBefore: number | null }
type ReplyAlert = { replyId: number; parentId: number; revision: number }
type Mode = 'posts' | 'pending' | 'reports'
type Send = (path: string, method: string, body: object | undefined, notice: string) => Promise<boolean>

export function Discussion(props: Props) {
  const [open, setOpen] = useState(false)
  return <>
    <button className="discuss" onClick={() => setOpen(true)}>Discuss</button>
    {open && createPortal(<Thread {...props} close={() => setOpen(false)} />, document.body)}
  </>
}

function Thread({ session, episode, label, show, close }: Props & { close: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [mode, setMode] = useState<Mode>('posts')
  const [parent, setParent] = useState<number>()
  const [oldest, setOldest] = useState(false)
  const [history, setHistory] = useState<number[]>([])
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState('')
  const [error, setError] = useState('')
  const [warning, setWarning] = useState(false)
  const base = '/api/discussions/' + episode + '/posts'
  const url = mode === 'posts' ? base + '?sort=' + (oldest ? 'OLDEST' : 'NEWEST')
    + (parent ? '&parentId=' + parent : '') : '/api/moderation/' + mode + '?episodeId=' + episode
  const cursor = history.at(-1)
  const page = usePrivate<Page<Post | Review>>(session, url + '&size=10' + (cursor ? '&before=' + cursor : ''))
  const inbox = '/api/discussions/' + episode + '/notifications'
  const alerts = usePrivate<ReplyAlert[]>(session, inbox, page.version)
  const newest = alerts.data?.[0]
  const next = page.data?.nextBefore
  const live = useLive(session, episode, page.reload)

  useEffect(() => {
    const node = dialog.current!
    node.showModal()
    return () => node.close()
  }, [])

  function navigate(target: Mode, root?: number, pages: number[] = []) {
    setParent(root)
    setMode(target)
    setHistory(pages)
    setNotice('')
    setError('')
    setWarning(false)
    dialog.current?.scrollTo(0, 0)
  }

  const send: Send = async (path, method, body, message) => {
    setBusy(true)
    setNotice('')
    setError('')
    try {
      const result = await session.api(path, method, undefined, body)
      if (!result.ok) {
        setError(result.status === 409 ? 'This version changed. Refresh and review the latest text.'
          : result.status === 403 ? 'You no longer have access.' : 'Couldn’t save. Refresh and try again.')
        page.reload()
        return false
      }
      setNotice(message)
      page.reload()
      return true
    } catch {
      setError('Couldn’t confirm the change. Check your connection and retry.')
      return false
    } finally {
      setBusy(false)
    }
  }

  return <dialog ref={dialog} className="thread" aria-labelledby="thread-title" onCancel={close}>
    <div className="thread-row">
      <strong className="thread-show">{show} · {label}</strong>
      <small className="live-state" role="status" data-live={live === 'Live'}>{live}</small>
      <button onClick={close} aria-label="Close discussion">✕</button>
    </div>
    <h2 id="thread-title">{mode === 'pending' ? 'Pending review' : mode === 'reports' ? 'Reports'
      : parent ? 'Replies' : 'Episode discussion'}</h2>
    <fieldset disabled={busy}>
      <div className="thread-row">
        {(parent || mode !== 'posts') && <button onClick={() => navigate('posts')}>← All posts</button>}
        {mode === 'posts' && <select aria-label="Sort discussion" value={oldest ? 'old' : 'new'}
          onChange={event => { setOldest(event.target.value === 'old'); navigate('posts', parent) }}>
          <option value="new">Newest first</option><option value="old">Oldest first</option>
        </select>}
        <button onClick={() => { setError(''); setNotice(''); page.reload() }}>Refresh</button>
        {mode === 'posts' && ['ADMIN', 'MODERATOR'].includes(session.account.role)
          && <button aria-expanded={warning} onClick={() => setWarning(!warning)}>Moderate</button>}
      </div>
      {mode === 'posts' && !page.error && <div aria-live="polite">
        {alerts.error ? <p>Reply alerts unavailable. Refresh to retry.</p>
          : newest && <aside className="reply-alert">
            <div className="thread-row">
              <strong>New reply to your post</strong>
              <button onClick={() => { setOldest(false); navigate('posts', newest.parentId) }}>
                View replies
              </button>
              <button onClick={() => send(inbox + '/' + newest.replyId + '/' + newest.revision + '/read',
                'PUT', undefined, 'Marked as read.')}>Mark as read</button>
            </div>
          </aside>}
      </div>}
      {warning && <aside>
        <p>Unreviewed text and reports may spoil later episodes.</p>
        <div className="thread-row"><button onClick={() => navigate('pending')}>Review pending</button>
          <button onClick={() => navigate('reports')}>View reports</button></div>
      </aside>}
      {mode === 'posts' && !page.error && <Composer key={parent ?? 'root'} parent={parent} base={base} send={send} />}
      <div aria-live="polite" className="thread-note">{busy ? 'Saving…' : notice}</div>
      {error && <p role="alert">{error}</p>}
      {page.pending && !page.data ? <p role="status">Loading…</p> : page.error || !page.data
        ? <p role="alert">Couldn’t open this page. Check your access and refresh.</p>
        : <>
          {!page.data.items.length && <p>{mode === 'posts' ? 'No approved messages here yet.' : 'Queue clear.'}</p>}
          {page.data.items.map(item => 'author' in item
            ? <Message key={item.id + "-" + item.revision} post={item} base={base} send={send}
              replies={parent ? undefined : () => navigate('posts', item.id)} />
            : <ReviewCard key={item.id ?? item.postId} item={item} send={send} />)}
          <div className="thread-row">
            {cursor && <button onClick={() => navigate(mode, parent, history.slice(0, -1))}>Previous page</button>}
            {next && <button onClick={() => navigate(mode, parent, [...history, next])}>Next page</button>}
          </div>
        </>}
    </fieldset>
  </dialog>
}

function Composer({ base, send, parent, edit, cancel }: {
  base: string; send: Send; parent?: number; edit?: Post; cancel?: () => void
}) {
  const [body, setBody] = useState(edit?.body ?? '')
  const key = useRef('')
  const action = edit ? 'Save edit' : parent ? 'Send reply' : 'Submit post'
  return <form onSubmit={async event => {
    event.preventDefault()
    if (!body.trim()) return
    key.current ||= crypto.randomUUID()
    const ok = edit
      ? await send(base + '/' + edit.id, 'PUT', { body, expectedRevision: edit.revision }, 'Edit awaiting review.')
      : await send(base, 'POST', { body, parentId: parent, requestId: key.current }, 'Submitted for review.')
    if (ok) { setBody(''); key.current = ''; cancel?.() }
  }}>
    <textarea maxLength={4000} required aria-label={edit ? 'Edit message' : parent ? 'Reply' : 'New post'}
      value={body} placeholder="Keep it to this episode or earlier…"
      onChange={event => { setBody(event.target.value); key.current = '' }} />
    <div className="thread-row"><small>Reviewed before appearing</small>
      {cancel && <button type="button" onClick={cancel}>Cancel</button>}
      <button className="save-show" disabled={!body.trim()}>{action}</button></div>
  </form>
}

function Message({ post, base, send, replies }: { post: Post; base: string; send: Send; replies?: () => void }) {
  const [editing, setEditing] = useState(false)
  const [report, setReport] = useState(false)
  const path = base + '/' + post.id
  return <article>
    <div className="thread-row"><strong>@{post.author}</strong>
      <small>{new Date(post.createdAt).toLocaleString()}</small></div>
    {editing ? <Composer base={base} send={send} edit={post} cancel={() => setEditing(false)} />
      : <p>{post.body}</p>}
    <div className="thread-row">
      <button aria-pressed={!!post.myReaction} onClick={() => send(path + '/reaction',
        post.myReaction ? 'DELETE' : 'PUT', post.myReaction ? undefined : { reaction: 'LIKE' },
        post.myReaction ? 'Reaction removed.' : 'Liked.')}>♥ {post.reactions} · {post.myReaction ? 'Undo' : 'Like'}</button>
      {replies && <button onClick={replies}>Replies</button>}
      {post.mine ? <button onClick={() => setEditing(true)}>Edit</button>
        : <button aria-expanded={report} onClick={() => setReport(!report)}>Report</button>}
    </div>
    {report && <form onSubmit={event => {
      event.preventDefault()
      const fields = Object.fromEntries(new FormData(event.currentTarget))
      send(path + '/report', 'POST', { ...fields, revision: post.revision }, 'Report sent.')
    }}>
      <select name="reason" aria-label="Report reason">
        <option value="SPOILER">Spoiler</option><option value="HARASSMENT">Harassment</option>
        <option value="SPAM">Spam</option><option value="OTHER">Other</option>
      </select>
      <textarea name="details" aria-label="Report details" placeholder="Optional details" maxLength={1000} />
      <button className="save-show">Send report</button>
    </form>}
  </article>
}

function ReviewCard({ item, send }: { item: Review; send: Send }) {
  const { id, postId, revision } = item
  function decide(decision: string) {
    if (id) return send('/api/moderation/reports/' + id + '/resolve', 'POST',
      { decision, postId, revision }, 'Report resolved.')
    return send('/api/moderation/posts/' + postId + '/review', 'POST', { decision, revision }, 'Review saved.')
  }
  return <article>
    <small>{item.reason ?? (item.parentId ? 'Reply' : 'Post')} · Version {revision}</small>
    <p>{item.body}</p>
    {item.details && <aside>Report details · {item.details}</aside>}
    <div className="thread-row">{id ? <>
      <button onClick={() => decide('HIDE')}>Hide message</button>
      <button onClick={() => decide('DISMISS')}>Dismiss report</button>
    </> : <>
      <button onClick={() => decide('BLOCKED')}>Block</button>
      <button onClick={() => decide('EPISODE_ONLY')}>Approve for this episode</button>
    </>}</div>
  </article>
}
