import type {
  AuthResponse,
  CreateRoomRequest,
  LeaderboardEntry,
  MatchDetail,
  MatchSummary,
  PageResponse,
  RoomSummary,
  RoomView,
  UserProfile,
  Wallet,
} from '../types'

/** A failed API call. `status` is 0 when the server could not be reached at all. */
export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.name = 'ApiError'
    this.status = status
  }
}

let authToken: string | null = null
let onUnauthorized: (() => void) | null = null

/** Sets the bearer token attached to every request, or clears it. */
export function setAuthToken(token: string | null): void {
  authToken = token
}

/** Registers what to do when the server rejects the stored token (it expired or was revoked). */
export function setUnauthorizedHandler(handler: (() => void) | null): void {
  onUnauthorized = handler
}

/** The server reports every error as an RFC 9457 problem document; `detail` is for people. */
async function errorMessage(response: Response): Promise<string> {
  try {
    const problem: unknown = await response.json()
    if (typeof problem === 'object' && problem !== null && 'detail' in problem) {
      const detail = problem.detail
      if (typeof detail === 'string' && detail.length > 0) {
        return detail
      }
    }
  } catch {
    // Not JSON (for example a proxy error page); fall through to a generic message.
  }
  if (response.status === 401) {
    return 'Your session has expired. Please sign in again.'
  }
  if (response.status === 429) {
    return 'Too many attempts. Please wait a minute and try again.'
  }
  if (response.status >= 502 && response.status <= 504) {
    return 'The server is unavailable right now. Please try again shortly.'
  }
  return `Request failed (${response.status})`
}

async function send(method: string, path: string, body?: unknown): Promise<Response> {
  const headers: Record<string, string> = { Accept: 'application/json' }
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json'
  }
  if (authToken !== null) {
    headers.Authorization = `Bearer ${authToken}`
  }
  let response: Response
  try {
    response = await fetch(path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    })
  } catch {
    throw new ApiError(0, 'Cannot reach the server. Check your connection.')
  }
  if (!response.ok) {
    const error = new ApiError(response.status, await errorMessage(response))
    // A 401 from the login form just means wrong credentials, not a dead session.
    if (response.status === 401 && authToken !== null && !path.startsWith('/api/auth/')) {
      onUnauthorized?.()
    }
    throw error
  }
  return response
}

async function json<T>(method: string, path: string, body?: unknown): Promise<T> {
  const response = await send(method, path, body)
  return (await response.json()) as T
}

const room = (code: string) => `/api/rooms/${encodeURIComponent(code)}`

export const api = {
  register: (username: string, password: string) =>
    json<AuthResponse>('POST', '/api/auth/register', { username, password }),

  login: (username: string, password: string) =>
    json<AuthResponse>('POST', '/api/auth/login', { username, password }),

  me: () => json<UserProfile>('GET', '/api/users/me'),

  listRooms: () => json<RoomSummary[]>('GET', '/api/rooms'),

  createRoom: (request: CreateRoomRequest) => json<RoomView>('POST', '/api/rooms', request),

  /** The room the caller is seated in, or null when they are not in one. */
  currentRoom: async (): Promise<RoomView | null> => {
    const response = await send('GET', '/api/rooms/current')
    return response.status === 204 ? null : ((await response.json()) as RoomView)
  },

  getRoom: (code: string) => json<RoomView>('GET', room(code)),

  joinRoom: (code: string) => json<RoomView>('POST', `${room(code)}/join`),

  leaveRoom: async (code: string): Promise<void> => {
    await send('POST', `${room(code)}/leave`)
  },

  startMatch: (code: string) => json<RoomView>('POST', `${room(code)}/start`),

  addBot: (code: string) => json<RoomView>('POST', `${room(code)}/bots`),

  removeBot: (code: string, playerId: string) =>
    json<RoomView>('DELETE', `${room(code)}/bots/${encodeURIComponent(playerId)}`),

  leaderboard: (limit: number) => json<LeaderboardEntry[]>('GET', `/api/leaderboard?limit=${limit}`),

  matches: (page: number, size: number) =>
    json<PageResponse<MatchSummary>>('GET', `/api/matches?page=${page}&size=${size}`),

  match: (matchId: number) => json<MatchDetail>('GET', `/api/matches/${matchId}`),

  wallet: () => json<Wallet>('GET', '/api/wallet'),

  /** Adds the once-a-day bonus; rejected with a 409 if it was already claimed today. */
  claimDailyBonus: () => json<Wallet>('POST', '/api/wallet/daily-bonus'),
}

/** Text to show a person for any thrown value. */
export function describeError(error: unknown): string {
  return error instanceof Error ? error.message : 'Something went wrong. Please try again.'
}
