// Wire types. Each mirrors a record on the server; field names must stay in sync.

export type Suit = 'CLUBS' | 'DIAMONDS' | 'HEARTS' | 'SPADES'

export type Rank =
  | 'TWO'
  | 'THREE'
  | 'FOUR'
  | 'FIVE'
  | 'SIX'
  | 'SEVEN'
  | 'EIGHT'
  | 'NINE'
  | 'TEN'
  | 'JACK'
  | 'QUEEN'
  | 'KING'
  | 'ACE'

export interface Card {
  suit: Suit
  rank: Rank
}

/** Hand categories, weakest to strongest. */
export type HandRank =
  | 'HIGH_CARD'
  | 'PAIR'
  | 'TWO_PAIR'
  | 'THREE_OF_A_KIND'
  | 'STRAIGHT'
  | 'FLUSH'
  | 'FULL_HOUSE'
  | 'FOUR_OF_A_KIND'
  | 'STRAIGHT_FLUSH'
  | 'ROYAL_FLUSH'

export type RoomStatus = 'WAITING' | 'PLAYING' | 'SHOWDOWN'

export type Street = 'PREFLOP' | 'FLOP' | 'TURN' | 'RIVER'

export type ActionType =
  | 'SMALL_BLIND'
  | 'BIG_BLIND'
  | 'FOLD'
  | 'CHECK'
  | 'CALL'
  | 'BET'
  | 'RAISE'
  | 'ALL_IN'

export interface UserProfile {
  id: number
  username: string
  rating: number
  gamesPlayed: number
  gamesWon: number
  rank: number | null
  /** Chips in the player's wallet, not counting any buy-in held by a running match. */
  chips: number
}

export interface AuthResponse {
  token: string
  user: UserProfile
}

export interface RoomSummary {
  code: string
  name: string
  hostName: string
  players: number
  maxPlayers: number
  totalHands: number
  bigBlind: number
  status: RoomStatus
}

/** The latest thing a seat did on the current street. */
export interface SeatAction {
  type: ActionType
  /** The seat's total street bet after the action; 0 for a fold or a check. */
  amount: number
}

export interface PlayerView {
  playerId: string
  userId: number | null
  name: string
  bot: boolean
  connected: boolean
  rating: number
  /** Chips behind; 0 between matches. */
  stack: number
  /** Chips put in on the current street. */
  bet: number
  /** Dealt into the current hand. */
  inHand: boolean
  folded: boolean
  allIn: boolean
  /** Left or long-disconnected: the server checks or folds for them. */
  sittingOut: boolean
  lastAction: SeatAction | null
  /** Hole cards, only once public: during an all-in run-out and for hands shown down. */
  holeCards: Card[] | null
}

/** What the seat to act may do. Public: it reveals nothing about anyone's cards. */
export interface TurnOptions {
  /** Changes with every decision asked for; echoed back so a stale click is rejected. */
  actionId: number
  playerId: string
  /** Chips needed to call, already capped at the actor's stack; 0 means a check is free. */
  toCall: number
  canRaise: boolean
  /** Smallest legal raise-to total (capped at {@link maxRaiseTo}). */
  minRaiseTo: number
  /** The actor's all-in: their street bet plus their whole stack. */
  maxRaiseTo: number
}

export interface PotShare {
  amount: number
  winnerIds: string[]
}

export interface HandEntry {
  playerId: string
  name: string
  bot: boolean
  folded: boolean
  /** False for a fold and for a winner nobody called. */
  shown: boolean
  /** The two hole cards, when shown. */
  cards: Card[] | null
  handRank: HandRank | null
  /** The five cards that make the hand, when shown. */
  bestCards: Card[] | null
  winner: boolean
  /** Chips collected from the pots. */
  won: number
  /** Net result of the hand: chips won minus chips put in. */
  chips: number
}

/** One finished hand. Entries arrive ordered: winners, other shown hands, then folders. */
export interface HandResult {
  handNumber: number
  /** Community cards, as far as they were dealt. */
  board: Card[]
  pot: number
  /** Main pot first, then any side pots. */
  pots: PotShare[]
  entries: HandEntry[]
}

export interface Standing {
  playerId: string
  userId: number | null
  name: string
  bot: boolean
  netChips: number
  placement: number
  ratingBefore: number | null
  ratingAfter: number | null
}

export interface RoomSnapshot {
  code: string
  name: string
  hostPlayerId: string | null
  maxPlayers: number
  totalHands: number
  smallBlind: number
  bigBlind: number
  /** Chips held from each player for the match; also every seat's starting stack. */
  buyIn: number
  status: RoomStatus
  closed: boolean
  version: number
  /** 0 before the first hand of a match. */
  handNumber: number
  street: Street | null
  /** 0-5 community cards. */
  board: Card[]
  /** Every chip in the middle, the current street's bets included. */
  pot: number
  /** Highest street bet so far. */
  currentBet: number
  dealerId: string | null
  smallBlindId: string | null
  bigBlindId: string | null
  /** Null when nobody is to act: a run-out, the showdown, between matches. */
  turn: TurnOptions | null
  /** End of the current turn, showdown pause or run-out step. */
  deadlineEpochMs: number | null
  serverTimeEpochMs: number
  /** Seat order. */
  players: PlayerView[]
  showdown: HandResult | null
  finalStandings: Standing[] | null
}

/** The viewer's private cards; sent on the deal and again on every new street. */
export interface HandView {
  roomCode: string
  handNumber: number
  cards: Card[]
  /** Best hand so far: a pair or high card from the hole cards alone before the flop. */
  handRank: HandRank | null
  bestCards: Card[] | null
}

export interface RoomView {
  room: RoomSnapshot
  hand: HandView | null
}

export interface CreateRoomRequest {
  name: string
  maxPlayers: number
  totalHands: number
  bigBlind: number
}

/** A command sent on the viewer's turn. */
export interface ActionRequest {
  actionId: number
  type: 'FOLD' | 'CHECK' | 'CALL' | 'RAISE'
  /** RAISE only: the total street bet to raise to. */
  amount?: number
}

export interface ChatMessage {
  playerId: string
  name: string
  text: string
  sentAt: string
}

export interface ErrorMessage {
  message: string
}

export interface LeaderboardEntry {
  rank: number
  userId: number
  username: string
  rating: number
  gamesPlayed: number
  gamesWon: number
}

/** THREE_CARD marks matches stored before the game became Texas Hold'em. */
export type Variant = 'THREE_CARD' | 'HOLDEM'

export interface MatchSummary {
  matchId: number
  roomName: string
  finishedAt: string
  playerCount: number
  variant: Variant
  hands: number
  bigBlind: number
  placement: number
  netChips: number
  ratingBefore: number | null
  ratingAfter: number | null
}

export interface ParticipantView {
  userId: number | null
  name: string
  bot: boolean
  placement: number
  netChips: number
  ratingBefore: number | null
  ratingAfter: number | null
}

export interface MatchDetail {
  matchId: number
  roomName: string
  startedAt: string
  finishedAt: string
  variant: Variant
  hands: number
  bigBlind: number
  participants: ParticipantView[]
  /** Always empty for THREE_CARD matches: their stored log has a different shape. */
  handLog: HandResult[]
}

export interface PageResponse<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

export type ChipTransactionType = 'SIGNUP_BONUS' | 'DAILY_BONUS' | 'BUY_IN' | 'PAYOUT'

/** One line of the wallet's ledger. */
export interface ChipTransaction {
  id: number
  type: ChipTransactionType
  /** Signed: negative for chips leaving the wallet. */
  amount: number
  balanceAfter: number
  /** "refund" on a payout that returns an unplayed buy-in; otherwise null. */
  memo: string | null
  createdAt: string
}

export interface Wallet {
  balance: number
  dailyBonusAvailable: boolean
  /** The latest transactions, newest first. */
  transactions: ChipTransaction[]
}

/** Pushed on the player's private queue whenever chips move. */
export interface WalletUpdate {
  balance: number
}
