// @vitest-environment jsdom
import { act, cleanup, renderHook } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const STORAGE_KEY = 'cardarena.sound'

/** The module reads the stored choice once, as it loads; each test loads it afresh. */
async function load(): Promise<typeof import('./soundSetting')> {
  vi.resetModules()
  return import('./soundSetting')
}

beforeEach(() => {
  window.localStorage.clear()
})

afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
})

describe('the sound setting', () => {
  it('is on until the player turns it off', async () => {
    expect((await load()).soundEnabled()).toBe(true)
  })

  it('comes back the way the player left it', async () => {
    window.localStorage.setItem(STORAGE_KEY, 'off')
    expect((await load()).soundEnabled()).toBe(false)

    window.localStorage.setItem(STORAGE_KEY, 'on')
    expect((await load()).soundEnabled()).toBe(true)
  })

  it('remembers a change for the next visit', async () => {
    const first = await load()
    first.setSoundEnabled(false)
    expect(first.soundEnabled()).toBe(false)
    expect(window.localStorage.getItem(STORAGE_KEY)).toBe('off')
    expect((await load()).soundEnabled()).toBe(false)

    first.setSoundEnabled(true)
    expect(window.localStorage.getItem(STORAGE_KEY)).toBe('on')
  })

  it('still works for the page when the browser refuses storage', async () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new DOMException('denied', 'SecurityError')
    })
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new DOMException('full', 'QuotaExceededError')
    })
    const setting = await load()
    expect(setting.soundEnabled()).toBe(true)
    setting.setSoundEnabled(false)
    expect(setting.soundEnabled()).toBe(false)
  })

  it('is shared: a change through one component reaches every other one', async () => {
    const { useSoundSetting } = await load()
    const toggle = renderHook(() => useSoundSetting())
    const listener = renderHook(() => useSoundSetting())
    expect(listener.result.current[0]).toBe(true)

    act(() => toggle.result.current[1](false))
    expect(toggle.result.current[0]).toBe(false)
    expect(listener.result.current[0]).toBe(false)
  })
})
