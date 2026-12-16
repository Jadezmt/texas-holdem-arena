package com.cardarena.server.wallet;

/** Why chips moved. Stored by name in {@code chip_transactions.type}. */
public enum LedgerType {
  /** One-time grant when an account is created. */
  SIGNUP_BONUS,
  /** Free chips a player may claim once per UTC day. */
  DAILY_BONUS,
  /** Chips moved out of the wallet and onto a table when a match starts. */
  BUY_IN,
  /** Chips returned from a table: the buy-in plus or minus the match result. */
  PAYOUT
}
