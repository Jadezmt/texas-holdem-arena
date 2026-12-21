// @vitest-environment jsdom
import { cleanup, renderHook } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { player, snapshot, turn } from '../test/fixtures'
import type { RoomSnapshot } from '../types'
import { playCues } from './audio'
import { useTableSounds } from './useTableSounds'

vi.mock('./audio', () => ({ playCues: vi.fn() }))

afterEach(() => {
  cleanup()
  vi.mocked(playCues).mockClear()
})

interface Props {
  room: RoomSnapshot | null
  msLeft: number | null
}

/** Mounts the hook for jade and returns a way to feed it what the page would. */
function listen(initial: Props) {
  const hook = renderHook(({ room, msLeft }: Props) => useTableSounds(room, 'u1', msLeft), {
    initialProps: initial,
  })
  return {
    update: (next: Props) => hook.rerender(next),
    /** Every cue asked for so far, in order. */
    heard: () => vi.mocked(playCues).mock.calls.flatMap(([cues]) => [...cues]),
  }
}

const waiting = snapshot({ version: 1, status: 'WAITING', handNumber: 0, street: null })
const dealt = snapshot({ version: 2, turn: turn({ playerId: 'u2' }) })

describe('useTableSounds', () => {
  it('is quiet for the table as first seen, then plays what changes', () => {
    const table = listen({ room: waiting, msLeft: null })
    expect(table.heard()).toEqual([])

    table.update({ room: dealt, msLeft: null })
    expect(table.heard()).toEqual(['deal'])

    const called = snapshot({
      version: 3,
      players: [player('u1'), player('u2', { lastAction: { type: 'CALL', amount: 10 } }), player('b1')],
      turn: turn({ actionId: 8, playerId: 'u1' }),
    })
    table.update({ room: called, msLeft: null })
    expect(table.heard()).toEqual(['deal', 'chips', 'turn'])
  })

  it('does not replay a snapshot when only the clock moves on', () => {
    const table = listen({ room: waiting, msLeft: null })
    table.update({ room: dealt, msLeft: 20_000 })
    table.update({ room: dealt, msLeft: 19_750 })
    table.update({ room: dealt, msLeft: 19_500 })
    expect(table.heard()).toEqual(['deal'])
  })

  it('starts from silence again after the room goes away', () => {
    const table = listen({ room: waiting, msLeft: null })
    table.update({ room: null, msLeft: null })
    table.update({ room: dealt, msLeft: null })
    expect(table.heard()).toEqual([])
  })

  it("ticks once a second through the last five seconds of the viewer's own turn", () => {
    const mine = snapshot({ version: 5, turn: turn({ playerId: 'u1' }) })
    const table = listen({ room: mine, msLeft: 5_200 })
    expect(table.heard()).toEqual([])

    table.update({ room: mine, msLeft: 4_950 })
    expect(table.heard()).toEqual(['tick'])
    // Still inside the same second: no second tick.
    table.update({ room: mine, msLeft: 4_700 })
    table.update({ room: mine, msLeft: 4_200 })
    expect(table.heard()).toEqual(['tick'])

    table.update({ room: mine, msLeft: 3_950 })
    expect(table.heard()).toEqual(['tick', 'tick'])
    // Time is up: nothing left to count.
    table.update({ room: mine, msLeft: 0 })
    expect(table.heard()).toEqual(['tick', 'tick'])
  })

  it("does not tick on someone else's turn", () => {
    const theirs = snapshot({ version: 5, turn: turn({ playerId: 'u2' }) })
    const table = listen({ room: theirs, msLeft: 5_200 })
    table.update({ room: theirs, msLeft: 3_000 })
    table.update({ room: theirs, msLeft: 1_000 })
    expect(table.heard()).toEqual([])
  })
})
