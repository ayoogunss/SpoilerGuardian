type Tokens = { accessToken: string; refreshToken: string; expiresIn: number }
export type Account = { id: number; username: string; role: string }

export class AuthError extends Error {}

async function request(path: string, body?: object, access?: string) {
  const headers = new Headers()
  if (body) headers.set('Content-Type', 'application/json')
  if (access) headers.set('Authorization', 'Bearer ' + access)
  return fetch('/api/auth/' + path, {
    method: path === 'me' ? 'GET' : 'POST',
    body: body && JSON.stringify(body),
    headers, credentials: 'omit', cache: 'no-store', redirect: 'error',
    signal: AbortSignal.timeout(12000),
  })
}

export async function register(username: string, email: string, password: string) {
  const response = await request('register', { username, email, password })
  if (response.status === 409) throw new AuthError('That username or email is unavailable.')
  if (response.status === 400) throw new AuthError('Check the username, email and password requirements.')
  if (response.status !== 201) throw new Error()
}

async function readTokens(response: Response): Promise<Tokens> {
  if (!response.ok) throw new Error()
  const tokens = await response.json()
  if (!tokens?.accessToken || !tokens.refreshToken || !Number.isFinite(tokens.expiresIn)
      || tokens.expiresIn <= 0) throw new Error()
  return tokens
}

// Each login owns its tokens and timer. A late response cannot update another login.
export async function login(email: string, password: string, onExpired: () => void) {
  const response = await request('login', { email, password })
  if (response.status === 401) throw new AuthError('Incorrect email or password.')
  if (response.status === 400) throw new AuthError('Check your email and password.')
  let tokens = await readTokens(response)
  let pending: Promise<void> | undefined
  let timer: ReturnType<typeof setTimeout>
  let closed = false

  function schedule() {
    const seconds = tokens.expiresIn - Math.min(60, tokens.expiresIn / 2)
    timer = setTimeout(() => {
      renew().catch(() => {
        if (!closed) {
          closed = true
          onExpired()
        }
      })
    }, seconds * 1000)
  }

  // A refresh token can be spent only once. Never retry a failed rotation.
  function renew() {
    if (!pending) {
      clearTimeout(timer)
      pending = request('refresh', { refreshToken: tokens.refreshToken })
        .then(readTokens)
        .then(next => {
          tokens = next
          pending = undefined
          if (!closed) schedule()
        })
    }
    return pending
  }

  async function api(path: string, method = 'GET', signal?: AbortSignal, body?: object) {
    if (!/^\/api\/(watchlist|progress|spoilers|discussions|moderation)([/?]|$)/.test(path)) throw new Error('Invalid private route')
    const timeout = AbortSignal.timeout(12000)
    const send = (token: string) => fetch(path, {
      method, body: body && JSON.stringify(body),
      headers: new Headers({ Authorization: 'Bearer ' + token,
        ...(body && { 'Content-Type': 'application/json' }) }),
      signal: signal ? AbortSignal.any([timeout, signal]) : timeout,
      credentials: 'omit', redirect: 'error', cache: 'no-store',
    })
    await pending
    if (closed) throw new AuthError('Session ended')
    const used = tokens.accessToken
    let result = await send(used)
    if (result.status === 401 && !closed) {
      try {
        if (tokens.accessToken === used) await renew()
      } catch {
        if (!closed) {
          closed = true
          onExpired()
        }
        throw new AuthError('Session ended')
      }
      if (!closed) result = await send(tokens.accessToken)
      if (result.status === 401 && !closed) {
        closed = true
        clearTimeout(timer)
        onExpired()
      }
    }
    if (closed) throw new AuthError('Session ended')
    return result
  }

  async function logout() {
    closed = true
    clearTimeout(timer)
    await pending
    let result = await request('logout', undefined, tokens.accessToken)
    if (result.status === 401) {
      await renew()
      result = await request('logout', undefined, tokens.accessToken)
    }
    if (!result.ok) throw new Error()
  }

  try {
    const profile = await request('me', undefined, tokens.accessToken)
    if (!profile.ok) throw new Error()
    const account: Account = await profile.json()
    if (!account?.username || !account.role) throw new Error()
    schedule()
    return { account, logout, api }
  } catch {
    await logout().catch(() => {})
    throw new AuthError('Could not load your profile. Please log in again.')
  }
}

export type Session = Awaited<ReturnType<typeof login>>
