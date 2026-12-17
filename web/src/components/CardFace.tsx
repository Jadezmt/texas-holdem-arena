import { cardImage, cardName } from '../game/cards'
import type { Card } from '../types'

export type CardSize = 'xs' | 'sm' | 'md' | 'lg'

interface CardFaceProps {
  card: Card
  size?: CardSize
  /**
   * Points the card out as part of a hand: `made` is the quiet mark on the viewer's own best
   * hand while playing, `win` the loud one on a winning hand at showdown.
   */
  mark?: 'made' | 'win'
  /** Not part of the hand being pointed out: faded. */
  dim?: boolean
}

/** A face-up playing card. */
export function CardFace({ card, size = 'md', mark, dim = false }: CardFaceProps) {
  const classes = ['card', `card-${size}`]
  if (mark !== undefined) {
    classes.push(`is-${mark}`)
  }
  if (dim) {
    classes.push('is-dim')
  }
  return (
    <img
      className={classes.join(' ')}
      src={cardImage(card)}
      alt={cardName(card)}
      width={500}
      height={726}
      draggable={false}
    />
  )
}

/** A face-down card, drawn in CSS. Purely decorative: the text beside it says who holds it. */
export function CardBack({ size = 'sm' }: { size?: CardSize }) {
  return <span className={`card card-back card-${size}`} aria-hidden="true" />
}
