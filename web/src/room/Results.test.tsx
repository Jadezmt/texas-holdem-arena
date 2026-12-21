// @vitest-environment jsdom
import { cleanup, render } from '@testing-library/react'
import { afterEach, describe, expect, it } from 'vitest'
import type { Standing } from '../types'
import { Results } from './Results'

afterEach(cleanup)

function standing(playerId: string, name: string, overrides: Partial<Standing> = {}): Standing {
  const bot = playerId.startsWith('b')
  return {
    playerId,
    userId: bot ? null : Number(playerId.slice(1)),
    name,
    bot,
    netChips: 0,
    placement: 1,
    ratingBefore: null,
    ratingAfter: null,
    ...overrides,
  }
}

const STANDINGS: Standing[] = [
  standing('u2', 'Ada', { placement: 1, netChips: 1250, ratingBefore: 1000, ratingAfter: 1016 }),
  standing('b1', 'Bo', { placement: 2, netChips: 0 }),
  standing('u1', 'jade', { placement: 3, netChips: -1250, ratingBefore: 1040, ratingAfter: 1024 }),
]

function renderResults(viewer: string | null = 'u1') {
  const view = render(
    <Results lines={STANDINGS} isMe={(line) => line.playerId === viewer} keyOf={(line) => line.playerId} />,
  )
  const rows = Array.from(view.container.querySelectorAll('tbody tr'))
  const cell = (row: number, selector: string) => rows[row].querySelector(selector)
  return { ...view, rows, cell }
}

describe('Results', () => {
  it('lists the players in the order given, with their place and name', () => {
    const { rows, cell } = renderResults()
    expect(rows).toHaveLength(3)
    expect(rows.map((_, index) => cell(index, '.place')?.textContent)).toEqual(['1st', '2nd', '3rd'])
    expect(rows.map((_, index) => cell(index, 'th')?.firstChild?.textContent)).toEqual(['Ada', 'Bo', 'jade'])
  })

  it('singles out first place', () => {
    const { rows, cell } = renderResults()
    expect(rows.map((_, index) => cell(index, '.place')?.classList.contains('place-first'))).toEqual([
      true,
      false,
      false,
    ])
  })

  it("marks the viewer's own line and nobody else's", () => {
    const { rows, container } = renderResults('u1')
    expect(rows.map((row) => row.classList.contains('is-me'))).toEqual([false, false, true])
    expect(container.querySelectorAll('.tag-me')).toHaveLength(1)
    expect(rows[2].querySelector('.tag-me')?.textContent).toBe('You')
  })

  it('marks no line for a spectator', () => {
    const { container } = renderResults(null)
    expect(container.querySelectorAll('.is-me, .tag-me')).toHaveLength(0)
  })

  it('signs and colours chips won and lost', () => {
    const { cell } = renderResults()
    expect(cell(0, '.results-chips')?.textContent).toBe('+1,250')
    expect(cell(0, '.results-chips')?.classList.contains('delta-up')).toBe(true)
    expect(cell(1, '.results-chips')?.textContent).toBe('0')
    expect(cell(1, '.results-chips')?.classList.contains('muted')).toBe(true)
    expect(cell(2, '.results-chips')?.textContent).toBe('−1,250')
    expect(cell(2, '.results-chips')?.classList.contains('delta-down')).toBe(true)
  })

  it('shows each rating before and after, and a dash for a bot that has none', () => {
    const { cell } = renderResults()
    expect(cell(0, '.rating-change')?.textContent).toBe('1000 → 1016 (+16)')
    expect(cell(0, '.rating-change .delta-up')?.textContent).toBe('(+16)')
    expect(cell(2, '.rating-change')?.textContent).toBe('1040 → 1024 (−16)')
    expect(cell(2, '.rating-change .delta-down')?.textContent).toBe('(−16)')
    expect(cell(1, '.rating-change')).toBeNull()
    expect(cell(1, 'td:last-child')?.textContent).toBe('—')
  })
})
