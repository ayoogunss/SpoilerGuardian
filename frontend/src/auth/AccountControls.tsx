import { useEffect, useRef, useState, type SubmitEvent } from 'react'
import { AuthError, login, register, type Session } from './session'
import './account.css'

type Mode = 'login' | 'register' | 'account'
type Props = { session: Session | null; setSession: (value: Session | null) => void }

export default function AccountControls({ session, setSession }: Props) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [mode, setMode] = useState<Mode | null>(null)
  const [email, setEmail] = useState('')
  const [visible, setVisible] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [created, setCreated] = useState(false)
  const signingUp = mode === 'register'

  useEffect(() => {
    if (mode) {
      dialog.current?.showModal()
      dialog.current?.querySelector('input')?.focus()
    } else {
      dialog.current?.close()
    }
  }, [mode])

  function change(next: Mode | null) {
    setError('')
    setCreated(false)
    setVisible(false)
    setNotice('')
    if (!next) setEmail('')
    setMode(next)
  }

  function finish(message: string) {
    setSession(null)
    change(null)
    setNotice(message)
  }

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    if (busy) return
    setError('')
    setCreated(false)
    const fields = new FormData(event.currentTarget)
    const password = String(fields.get('password'))
    if (!password.trim() || (signingUp && password.length < 15)) {
      setError(signingUp ? 'Use at least 15 characters, including something other than spaces.' : 'Enter a password.')
      return
    }
    setBusy(true)
    try {
      if (signingUp) {
        await register(String(fields.get('username')), email.trim(), password)
        change('login')
        setCreated(true)
      } else {
        const active = await login(email.trim(), password, () => finish('Session ended. Please log in again.'))
        setSession(active)
        change(null)
        setNotice('Signed in as ' + active.account.username)
      }
    } catch (err) {
      setError(err instanceof AuthError ? err.message : 'Couldn’t reach the service. Please try again.')
    } finally {
      setBusy(false)
    }
  }

  async function signOut() {
    if (!session || busy) return
    setBusy(true)
    try {
      await session.logout()
      finish('You’re logged out.')
    } catch {
      finish('Signed out locally. Server logout could not be confirmed.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="account-controls">
      {session && <a href="#watchlist" className="library-link">Watchlist</a>}
      {session ? (
        <button className="account-button" aria-label={session.account.username} aria-haspopup="dialog" onClick={() => change('account')}>
          <b aria-hidden="true">{session.account.username[0].toUpperCase()}</b>
          <span>{session.account.username}</span>
        </button>
      ) : (
        <>
          <button className="login-button" onClick={() => change('login')}>Log in</button>
          <button className="primary" onClick={() => change('register')}>Sign up</button>
        </>
      )}
      <div className="notice" role="status">{notice}</div>
      <dialog ref={dialog} className="account-dialog" aria-labelledby="auth-title"
        onCancel={event => { event.preventDefault(); if (!busy) change(null) }}>
        <button className="close-dialog" aria-label="Close" disabled={busy} onClick={() => change(null)}>×</button>
        {mode === 'account' && session ? (
          <>
            <p className="label">Your account</p>
            <h2 id="auth-title">{session.account.username}</h2>
            <p>Role · {session.account.role}</p>
            <button className="primary" disabled={busy} onClick={signOut}>{busy ? 'Logging out…' : 'Log out'}</button>
          </>
        ) : mode && (
          <>
            <p className="label">SpoilerGuardian</p>
            <h2 id="auth-title">{signingUp ? 'Create an account' : 'Welcome back'}</h2>
            {created && <p role="status">Account created. Log in with your new password.</p>}
            <form key={mode} onSubmit={submit}>
              {signingUp && <label>Username
                <input name="username" autoComplete="username" required pattern="[A-Za-z0-9_]{3,30}"
                  maxLength={30} aria-describedby="name-rule" disabled={busy} />
                <small id="name-rule">3–30 letters, numbers or underscores.</small>
              </label>}
              <label>Email
                <input name="email" type="email" autoComplete={signingUp ? 'email' : 'username'}
                  required maxLength={254} disabled={busy} value={email} onChange={e => setEmail(e.target.value)} />
              </label>
              <label htmlFor="auth-password">Password</label>
              <div className="password-field">
                <input name="password" id="auth-password" type={visible ? 'text' : 'password'}
                  autoComplete={signingUp ? 'new-password' : 'current-password'} required maxLength={128}
                  aria-describedby={signingUp ? 'password-rule' : undefined} disabled={busy} />
                <button type="button" onClick={() => setVisible(!visible)}
                  aria-label={visible ? 'Hide password' : 'Show password'}>{visible ? 'Hide' : 'Show'}</button>
              </div>
              {signingUp && <small id="password-rule">Use 15–128 characters. Spaces are welcome.</small>}
              {error && <p role="alert">{error}</p>}
              <button className="primary" disabled={busy}>
                {busy ? 'Please wait…' : signingUp ? 'Create account' : 'Log in'}
              </button>
            </form>
            <div className="switch-mode">
              {signingUp ? 'Already a member?' : 'New here?'}{' '}
              <button disabled={busy} onClick={() => change(signingUp ? 'login' : 'register')}>
                {signingUp ? 'Log in' : 'Sign up'}
              </button>
            </div>
          </>
        )}
      </dialog>
    </div>
  )
}
