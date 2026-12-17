/**
 * Where seats sit around the oval table. The viewer is always at the bottom centre and the
 * others follow clockwise in seat order, so "who acts after me" is always to my left.
 */

/** A point on the table rim as a unit vector from the centre; y grows downwards. */
export interface SeatPosition {
  x: number
  y: number
  /** Which part of the rim the seat is on; lets the layout hang things off the right side. */
  side: 'bottom' | 'left' | 'top' | 'right'
}

/**
 * Angles in degrees, clockwise on screen, with 90 at the bottom centre. They are hand-picked
 * per table size rather than evenly spread: seats avoid the exact left and right middle,
 * where on a narrow screen they would sit on top of the community cards.
 */
const ANGLES: Record<number, readonly number[]> = {
  1: [90],
  2: [90, 270],
  3: [90, 212, 328],
  4: [90, 210, 270, 330],
  5: [90, 152, 208, 332, 28],
  6: [90, 150, 210, 270, 330, 30],
}

export const MAX_SEATS = 6

function sideOf(angle: number): SeatPosition['side'] {
  const normal = ((angle % 360) + 360) % 360
  if (normal > 45 && normal < 135) {
    return 'bottom'
  }
  if (normal >= 135 && normal <= 225) {
    return 'left'
  }
  if (normal > 225 && normal < 315) {
    return 'top'
  }
  return 'right'
}

/** Positions for a table of `count` seats; index 0 is the bottom centre. */
export function seatPositions(count: number): SeatPosition[] {
  const size = Math.min(MAX_SEATS, Math.max(1, Math.floor(count)))
  return ANGLES[size].map((angle) => {
    const radians = (angle * Math.PI) / 180
    return {
      x: Math.round(Math.cos(radians) * 1000) / 1000,
      y: Math.round(Math.sin(radians) * 1000) / 1000,
      side: sideOf(angle),
    }
  })
}

/**
 * Seat order as drawn: rotated so the viewer comes first, keeping everyone's relative order.
 * A spectator (or an unknown id) sees the table in plain seat order.
 */
export function rotateToViewer<T extends { playerId: string }>(
  players: readonly T[],
  viewerId: string | null,
): T[] {
  const index = viewerId === null ? -1 : players.findIndex((player) => player.playerId === viewerId)
  if (index <= 0) {
    return [...players]
  }
  return [...players.slice(index), ...players.slice(0, index)]
}
