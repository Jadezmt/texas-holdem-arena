/** 1 -> "1st", 2 -> "2nd", 11 -> "11th". */
export function ordinal(n: number): string {
  const lastTwo = n % 100
  if (lastTwo >= 11 && lastTwo <= 13) {
    return `${n}th`
  }
  switch (n % 10) {
    case 1:
      return `${n}st`
    case 2:
      return `${n}nd`
    case 3:
      return `${n}rd`
    default:
      return `${n}th`
  }
}

/** "3 hands", "1 hand". */
export function plural(count: number, noun: string): string {
  return `${count} ${noun}${count === 1 ? '' : 's'}`
}

/** A signed rating change such as "+12" or "−8" (with a real minus sign). */
export function signed(delta: number): string {
  if (delta > 0) {
    return `+${delta}`
  }
  return delta < 0 ? `−${Math.abs(delta)}` : '±0'
}

const CHIP_COUNT = new Intl.NumberFormat('en-US', { maximumFractionDigits: 0 })

/** A chip amount with thousands separators: 1250 -> "1,250". */
export function formatChips(amount: number): string {
  return CHIP_COUNT.format(amount)
}

/** Chips won or lost: "+1,250", "−30" (with a real minus sign), or "0" for breaking even. */
export function signedChips(delta: number): string {
  if (delta > 0) {
    return `+${formatChips(delta)}`
  }
  return delta < 0 ? `−${formatChips(Math.abs(delta))}` : '0'
}

/** CSS class that colours a gain green and a loss red. */
export function deltaTone(delta: number): string {
  if (delta > 0) {
    return 'delta-up'
  }
  return delta < 0 ? 'delta-down' : 'muted'
}

const DATE_TIME = new Intl.DateTimeFormat(undefined, {
  dateStyle: 'medium',
  timeStyle: 'short',
})

const TIME = new Intl.DateTimeFormat(undefined, { hour: '2-digit', minute: '2-digit' })

export function formatDateTime(iso: string): string {
  return DATE_TIME.format(new Date(iso))
}

export function formatTime(iso: string): string {
  return TIME.format(new Date(iso))
}

/** Seconds as "0:07" or "1:30". */
export function formatCountdown(ms: number): string {
  const totalSeconds = Math.ceil(ms / 1000)
  const minutes = Math.floor(totalSeconds / 60)
  const seconds = totalSeconds % 60
  return `${minutes}:${String(seconds).padStart(2, '0')}`
}
