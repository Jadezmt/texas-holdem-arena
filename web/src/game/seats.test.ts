import { describe, expect, it } from 'vitest'
import { MAX_SEATS, rotateToViewer, seatPositions } from './seats'

const players = ['u1', 'u2', 'b1', 'u4'].map((playerId) => ({ playerId }))
const ids = (list: { playerId: string }[]) => list.map((player) => player.playerId)

describe('rotateToViewer', () => {
  it('puts the viewer first and keeps everyone else in seat order', () => {
    expect(ids(rotateToViewer(players, 'b1'))).toEqual(['b1', 'u4', 'u1', 'u2'])
    expect(ids(rotateToViewer(players, 'u4'))).toEqual(['u4', 'u1', 'u2', 'b1'])
  })

  it('leaves the order alone for the first seat, a spectator or an unknown id', () => {
    expect(ids(rotateToViewer(players, 'u1'))).toEqual(['u1', 'u2', 'b1', 'u4'])
    expect(ids(rotateToViewer(players, null))).toEqual(['u1', 'u2', 'b1', 'u4'])
    expect(ids(rotateToViewer(players, 'nobody'))).toEqual(['u1', 'u2', 'b1', 'u4'])
  })

  it('returns a copy, never the array it was given', () => {
    expect(rotateToViewer(players, null)).not.toBe(players)
  })
})

describe('seatPositions', () => {
  it('always puts the first seat at the bottom centre', () => {
    for (let count = 1; count <= MAX_SEATS; count++) {
      const [first] = seatPositions(count)
      expect(first.x).toBeCloseTo(0)
      expect(first.y).toBeCloseTo(1)
      expect(first.side).toBe('bottom')
    }
  })

  it('gives every seat its own place on the rim', () => {
    for (let count = 1; count <= MAX_SEATS; count++) {
      const positions = seatPositions(count)
      expect(positions).toHaveLength(count)
      const distinct = new Set(positions.map((position) => `${position.x},${position.y}`))
      expect(distinct.size).toBe(count)
      for (const position of positions) {
        expect(Math.hypot(position.x, position.y)).toBeCloseTo(1, 2)
      }
    }
  })

  it("seats the next player to the viewer's left, going clockwise", () => {
    // On screen, clockwise from the bottom means the second seat is on the left half.
    for (let count = 3; count <= MAX_SEATS; count++) {
      const positions = seatPositions(count)
      expect(positions[1].x).toBeLessThan(0)
      expect(positions[count - 1].x).toBeGreaterThan(0)
    }
  })

  it('puts a heads-up opponent directly opposite', () => {
    const [, opponent] = seatPositions(2)
    expect(opponent.y).toBeCloseTo(-1)
    expect(opponent.side).toBe('top')
  })

  it('mirrors the layout left to right', () => {
    for (let count = 2; count <= MAX_SEATS; count++) {
      const positions = seatPositions(count)
      for (let index = 1; index < count; index++) {
        const mirror = positions[count - index]
        expect(positions[index].x).toBeCloseTo(-mirror.x, 1)
        expect(positions[index].y).toBeCloseTo(mirror.y, 1)
      }
    }
  })

  it('clamps table sizes it has no layout for', () => {
    expect(seatPositions(0)).toHaveLength(1)
    expect(seatPositions(9)).toHaveLength(MAX_SEATS)
  })
})

describe('the side of the rim a seat is on', () => {
  const sides = (count: number) => seatPositions(count).map((position) => position.side)

  it('follows the seats clockwise from the bottom', () => {
    expect(sides(2)).toEqual(['bottom', 'top'])
    expect(sides(4)).toEqual(['bottom', 'left', 'top', 'right'])
    expect(sides(6)).toEqual(['bottom', 'left', 'left', 'top', 'right', 'right'])
  })

  it('leaves the top of an odd-sized table empty, with the seats split left and right', () => {
    expect(sides(3)).toEqual(['bottom', 'left', 'right'])
    expect(sides(5)).toEqual(['bottom', 'left', 'left', 'right', 'right'])
  })
})
