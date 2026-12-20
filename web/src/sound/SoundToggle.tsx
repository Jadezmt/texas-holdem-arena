import { playCues } from './audio'
import { useSoundSetting } from './soundSetting'

/** Header button that turns the table sounds on and off. */
export function SoundToggle() {
  const [enabled, setEnabled] = useSoundSetting()
  return (
    <button
      type="button"
      className="btn btn-quiet sound-toggle"
      aria-pressed={enabled}
      aria-label={enabled ? 'Sound on. Turn sound off' : 'Sound off. Turn sound on'}
      title={enabled ? 'Sound on' : 'Sound off'}
      onClick={() => {
        setEnabled(!enabled)
        if (!enabled) {
          // Confirm the change with the sound of a bet.
          playCues(['chips'])
        }
      }}
    >
      <span aria-hidden="true">{enabled ? '🔊' : '🔇'}</span>
    </button>
  )
}
