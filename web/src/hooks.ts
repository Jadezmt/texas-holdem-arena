import { useCallback, useEffect, useState } from 'react'
import { describeError } from './api/client'
import { useToasts } from './components/toastContext'

/**
 * Runs one user-triggered request at a time. While it is in flight `busy` is true (so the
 * button can be disabled), and a failure is shown as a toast instead of being thrown.
 */
export function useAction(): { busy: boolean; run: (action: () => Promise<void>) => void } {
  const { notify } = useToasts()
  const [busy, setBusy] = useState(false)

  const run = useCallback(
    (action: () => Promise<void>) => {
      setBusy(true)
      action()
        .catch((error: unknown) => notify(describeError(error), 'error'))
        .finally(() => setBusy(false))
    },
    [notify],
  )

  return { busy, run }
}

/** The local clock, re-read on an interval while the component is mounted. Drives countdowns. */
export function useNow(intervalMs = 250): number {
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), intervalMs)
    return () => window.clearInterval(timer)
  }, [intervalMs])
  return now
}
