import { useSyncExternalStore } from 'react'

const STORAGE_KEY = 'cardarena.sound'
const listeners = new Set<() => void>()

function read(): boolean {
  try {
    return window.localStorage.getItem(STORAGE_KEY) !== 'off'
  } catch {
    return true
  }
}

let enabled = typeof window === 'undefined' ? true : read()

/** Whether table sounds are on. Readable outside React, so the audio code can check it. */
export function soundEnabled(): boolean {
  return enabled
}

export function setSoundEnabled(next: boolean): void {
  enabled = next
  try {
    window.localStorage.setItem(STORAGE_KEY, next ? 'on' : 'off')
  } catch {
    // Private browsing can refuse storage; the choice then lasts for this page only.
  }
  listeners.forEach((listener) => listener())
}

function subscribe(listener: () => void): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

/** The sound preference, kept in localStorage and shared by every component that asks. */
export function useSoundSetting(): [boolean, (next: boolean) => void] {
  return [useSyncExternalStore(subscribe, soundEnabled), setSoundEnabled]
}
