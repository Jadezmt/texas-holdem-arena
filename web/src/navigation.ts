/**
 * Router state passed when the user deliberately opens the lobby. Without it the lobby
 * sends a player who is still seated straight back to their table (the right thing after
 * a reload or sign-in, but not when they clicked "Lobby").
 */
export const STAY_IN_LOBBY = { stay: true } as const

export function wantsToStayInLobby(state: unknown): boolean {
  return typeof state === 'object' && state !== null && 'stay' in state && state.stay === true
}

export function roomPath(code: string): string {
  return `/rooms/${encodeURIComponent(code)}`
}
