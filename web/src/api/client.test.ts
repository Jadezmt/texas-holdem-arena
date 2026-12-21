import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError, api, describeError, setAuthToken, setUnauthorizedHandler } from './client'

const fetchMock = vi.fn<(path: string, init: RequestInit) => Promise<Response>>()

function reply(status: number, body?: unknown): Response {
  return new Response(body === undefined ? null : JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

/** What a proxy answers when the server behind it is down: not JSON at all. */
function htmlReply(status: number): Response {
  return new Response('<html><body>Something went wrong</body></html>', { status })
}

/** The path and options of the only request made. */
function request(): { path: string; init: RequestInit } {
  expect(fetchMock).toHaveBeenCalledOnce()
  const [path, init] = fetchMock.mock.calls[0]
  return { path, init }
}

async function failure(call: Promise<unknown>): Promise<ApiError> {
  const error: unknown = await call.then(
    () => null,
    (thrown: unknown) => thrown,
  )
  if (!(error instanceof ApiError)) {
    throw new Error('Expected the call to fail with an ApiError')
  }
  return error
}

beforeEach(() => {
  vi.stubGlobal('fetch', fetchMock)
})

afterEach(() => {
  setAuthToken(null)
  setUnauthorizedHandler(null)
  fetchMock.mockReset()
  vi.unstubAllGlobals()
})

describe('requests', () => {
  it('ask for JSON and send no body on a read', async () => {
    const rooms = [{ code: 'ABC234', name: 'Friday game' }]
    fetchMock.mockResolvedValue(reply(200, rooms))

    await expect(api.listRooms()).resolves.toEqual(rooms)
    expect(request()).toEqual({
      path: '/api/rooms',
      init: { method: 'GET', headers: { Accept: 'application/json' }, body: undefined },
    })
  })

  it('send a command as a JSON body with its content type', async () => {
    fetchMock.mockResolvedValue(reply(200, { token: 't', user: { id: 1 } }))
    await api.login('jade', 'correct horse')

    const { path, init } = request()
    expect(path).toBe('/api/auth/login')
    expect(init.method).toBe('POST')
    expect(init.headers).toEqual({ Accept: 'application/json', 'Content-Type': 'application/json' })
    expect(JSON.parse(String(init.body))).toEqual({ username: 'jade', password: 'correct horse' })
  })

  it('carry the bearer token while signed in and drop it after signing out', async () => {
    fetchMock.mockImplementation(async () => reply(200, {}))

    setAuthToken('abc.def')
    await api.me()
    setAuthToken(null)
    await api.me()

    const [signedIn, signedOut] = fetchMock.mock.calls.map(([, init]) => init.headers)
    expect(signedIn).toEqual({ Accept: 'application/json', Authorization: 'Bearer abc.def' })
    expect(signedOut).toEqual({ Accept: 'application/json' })
  })

  it('escape room codes and seat ids before putting them in a path', async () => {
    fetchMock.mockResolvedValue(reply(200, {}))
    await api.removeBot('A/B?', 'bot 1')

    const { path, init } = request()
    expect(path).toBe('/api/rooms/A%2FB%3F/bots/bot%201')
    expect(init.method).toBe('DELETE')
  })

  it('page through match history with the page and size asked for', async () => {
    fetchMock.mockResolvedValue(reply(200, { content: [], page: 2, size: 10, totalElements: 0, totalPages: 0 }))
    await api.matches(2, 10)
    expect(request().path).toBe('/api/matches?page=2&size=10')
  })
})

describe('replies without a body', () => {
  it('read a 204 as "not seated in any room"', async () => {
    fetchMock.mockResolvedValue(reply(204))
    await expect(api.currentRoom()).resolves.toBeNull()
  })

  it('return the room when the player is seated in one', async () => {
    const view = { room: { code: 'ABC234' }, hand: null }
    fetchMock.mockResolvedValue(reply(200, view))
    await expect(api.currentRoom()).resolves.toEqual(view)
  })

  it('do not trip up leaving a room', async () => {
    fetchMock.mockResolvedValue(reply(204))
    await expect(api.leaveRoom('ABC234')).resolves.toBeUndefined()
    expect(request().path).toBe('/api/rooms/ABC234/leave')
  })
})

describe('failures', () => {
  it("carry the server's own explanation and status", async () => {
    fetchMock.mockResolvedValue(
      reply(409, { type: 'about:blank', title: 'Conflict', status: 409, detail: 'The table is full.' }),
    )
    const error = await failure(api.joinRoom('ABC234'))
    expect(error.status).toBe(409)
    expect(error.message).toBe('The table is full.')
    expect(error.name).toBe('ApiError')
  })

  it.each([
    [401, 'Your session has expired. Please sign in again.'],
    [429, 'Too many attempts. Please wait a minute and try again.'],
    [502, 'The server is unavailable right now. Please try again shortly.'],
    [503, 'The server is unavailable right now. Please try again shortly.'],
    [504, 'The server is unavailable right now. Please try again shortly.'],
    [500, 'Request failed (500)'],
    [404, 'Request failed (404)'],
  ])('explain a %i that came without a problem document', async (status, message) => {
    fetchMock.mockResolvedValue(htmlReply(status))
    const error = await failure(api.wallet())
    expect(error.status).toBe(status)
    expect(error.message).toBe(message)
  })

  it('fall back to the generic text when the problem document has no usable detail', async () => {
    fetchMock.mockResolvedValueOnce(reply(400, { title: 'Bad Request', detail: '' }))
    expect((await failure(api.wallet())).message).toBe('Request failed (400)')

    fetchMock.mockResolvedValueOnce(reply(400, { title: 'Bad Request', detail: 42 }))
    expect((await failure(api.wallet())).message).toBe('Request failed (400)')
  })

  it('report an unreachable server as status 0', async () => {
    fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
    const error = await failure(api.listRooms())
    expect(error.status).toBe(0)
    expect(error.message).toBe('Cannot reach the server. Check your connection.')
  })
})

describe('a rejected session', () => {
  it('is reported when a signed-in request comes back 401', async () => {
    const onUnauthorized = vi.fn()
    setUnauthorizedHandler(onUnauthorized)
    setAuthToken('expired')
    fetchMock.mockResolvedValue(htmlReply(401))

    await failure(api.me())
    expect(onUnauthorized).toHaveBeenCalledOnce()
  })

  it('is not confused with a wrong password on the sign-in form', async () => {
    const onUnauthorized = vi.fn()
    setUnauthorizedHandler(onUnauthorized)
    setAuthToken('still-good')
    fetchMock.mockResolvedValue(reply(401, { detail: 'Wrong username or password.' }))

    const error = await failure(api.login('jade', 'nope'))
    expect(error.message).toBe('Wrong username or password.')
    expect(onUnauthorized).not.toHaveBeenCalled()
  })

  it('is not reported for a visitor who never had a session, or for other errors', async () => {
    const onUnauthorized = vi.fn()
    setUnauthorizedHandler(onUnauthorized)

    fetchMock.mockResolvedValueOnce(htmlReply(401))
    await failure(api.me())

    setAuthToken('good')
    fetchMock.mockResolvedValueOnce(htmlReply(403))
    await failure(api.me())

    expect(onUnauthorized).not.toHaveBeenCalled()
  })
})

describe('describeError', () => {
  it('uses the message of an error and a stock sentence for anything else', () => {
    expect(describeError(new ApiError(409, 'The table is full.'))).toBe('The table is full.')
    expect(describeError(new Error('boom'))).toBe('boom')
    expect(describeError('boom')).toBe('Something went wrong. Please try again.')
    expect(describeError(undefined)).toBe('Something went wrong. Please try again.')
  })
})
