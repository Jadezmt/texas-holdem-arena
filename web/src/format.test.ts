import { describe, expect, it } from 'vitest'
import {
  deltaTone,
  formatChips,
  formatCountdown,
  ordinal,
  plural,
  signed,
  signedChips,
} from './format'

describe('format helpers', () => {
  it('builds ordinals, including the teens', () => {
    expect([1, 2, 3, 4, 11, 12, 13, 21, 22, 103].map(ordinal)).toEqual([
      '1st',
      '2nd',
      '3rd',
      '4th',
      '11th',
      '12th',
      '13th',
      '21st',
      '22nd',
      '103rd',
    ])
  })

  it('pluralises by count', () => {
    expect(plural(1, 'chip')).toBe('1 chip')
    expect(plural(0, 'chip')).toBe('0 chips')
    expect(plural(3, 'round')).toBe('3 rounds')
  })

  it('signs rating changes', () => {
    expect(signed(12)).toBe('+12')
    expect(signed(-8)).toBe('−8')
    expect(signed(0)).toBe('±0')
  })

  it('groups chip amounts in thousands', () => {
    expect(formatChips(0)).toBe('0')
    expect(formatChips(90)).toBe('90')
    expect(formatChips(1250)).toBe('1,250')
    expect(formatChips(1234567)).toBe('1,234,567')
  })

  it('signs chip changes and leaves breaking even unsigned', () => {
    expect(signedChips(40)).toBe('+40')
    expect(signedChips(1500)).toBe('+1,500')
    expect(signedChips(-30)).toBe('−30')
    expect(signedChips(-2000)).toBe('−2,000')
    expect(signedChips(0)).toBe('0')
  })

  it('colours gains, losses and no change differently', () => {
    expect(deltaTone(5)).toBe('delta-up')
    expect(deltaTone(-5)).toBe('delta-down')
    expect(deltaTone(0)).toBe('muted')
  })

  it('rounds a countdown up so it never shows 0:00 early', () => {
    expect(formatCountdown(30_000)).toBe('0:30')
    expect(formatCountdown(6_100)).toBe('0:07')
    expect(formatCountdown(90_000)).toBe('1:30')
    expect(formatCountdown(0)).toBe('0:00')
  })
})
