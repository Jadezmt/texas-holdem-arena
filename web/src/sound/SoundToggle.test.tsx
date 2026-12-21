// @vitest-environment jsdom
import { act, cleanup, fireEvent, render } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { playCues } from './audio'
import { setSoundEnabled, soundEnabled } from './soundSetting'
import { SoundToggle } from './SoundToggle'

vi.mock('./audio', () => ({ playCues: vi.fn() }))

beforeEach(() => {
  setSoundEnabled(true)
})

afterEach(() => {
  cleanup()
  vi.mocked(playCues).mockClear()
})

describe('SoundToggle', () => {
  it('says that sound is on and what pressing it will do', () => {
    const button = render(<SoundToggle />).getByRole('button')
    expect(button.getAttribute('aria-pressed')).toBe('true')
    expect(button.getAttribute('aria-label')).toBe('Sound on. Turn sound off')
    expect(button.title).toBe('Sound on')
  })

  it('turns the sound off without a sound', () => {
    const button = render(<SoundToggle />).getByRole('button')
    fireEvent.click(button)
    expect(soundEnabled()).toBe(false)
    expect(button.getAttribute('aria-pressed')).toBe('false')
    expect(button.getAttribute('aria-label')).toBe('Sound off. Turn sound on')
    expect(playCues).not.toHaveBeenCalled()
  })

  it('confirms turning the sound back on with the sound of a bet', () => {
    setSoundEnabled(false)
    const button = render(<SoundToggle />).getByRole('button')
    fireEvent.click(button)
    expect(soundEnabled()).toBe(true)
    expect(button.getAttribute('aria-pressed')).toBe('true')
    expect(playCues).toHaveBeenCalledExactlyOnceWith(['chips'])
  })

  it('follows a change made somewhere else on the page', () => {
    const button = render(<SoundToggle />).getByRole('button')
    act(() => setSoundEnabled(false))
    expect(button.getAttribute('aria-pressed')).toBe('false')
    expect(button.title).toBe('Sound off')
  })
})
