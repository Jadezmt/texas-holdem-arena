import { deltaTone, ordinal, signed, signedChips } from '../format'

/** One line of a final result; satisfied by both live standings and stored participants. */
export interface ResultLine {
  name: string
  bot: boolean
  placement: number
  netChips: number
  ratingBefore: number | null
  ratingAfter: number | null
}

/** Final placements of a match with each player's net chips and rating change. */
export function Results<T extends ResultLine>({
  lines,
  isMe,
  keyOf,
}: {
  lines: T[]
  isMe: (line: T) => boolean
  keyOf: (line: T) => string
}) {
  return (
    <table className="results">
      <thead>
        <tr>
          <th scope="col">Place</th>
          <th scope="col">Player</th>
          <th scope="col" className="num">
            Chips
          </th>
          <th scope="col" className="num">
            Rating
          </th>
        </tr>
      </thead>
      <tbody>
        {lines.map((line) => (
          <tr key={keyOf(line)} className={isMe(line) ? 'is-me' : undefined}>
            <td>
              <span className={line.placement === 1 ? 'place place-first' : 'place'}>
                {ordinal(line.placement)}
              </span>
            </td>
            <th scope="row">
              {line.name}
              {isMe(line) && <span className="tag tag-me">You</span>}
            </th>
            <td className={`num results-chips ${deltaTone(line.netChips)}`}>
              {signedChips(line.netChips)}
            </td>
            <td className="num">
              <RatingChange before={line.ratingBefore} after={line.ratingAfter} />
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function RatingChange({ before, after }: { before: number | null; after: number | null }) {
  if (before === null || after === null) {
    return <span className="muted">—</span>
  }
  const delta = after - before
  return (
    <span className="rating-change">
      <span className="rating-from">{before} → </span>
      <strong>{after}</strong>{' '}
      <span className={deltaTone(delta)}>({signed(delta)})</span>
    </span>
  )
}
