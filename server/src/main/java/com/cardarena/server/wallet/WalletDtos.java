package com.cardarena.server.wallet;

import java.time.Instant;
import java.util.List;

/** Read models and messages of the wallet. */
public final class WalletDtos {

  private WalletDtos() {
  }

  /**
   * @param dailyBonusAvailable whether today's free chips are still unclaimed
   * @param transactions        the most recent ledger entries, newest first
   */
  public record WalletView(
      long balance, boolean dailyBonusAvailable, List<TransactionView> transactions) {
  }

  /** @param amount signed; negative when chips left the wallet */
  public record TransactionView(
      long id, LedgerType type, long amount, long balanceAfter, String memo, Instant createdAt) {
  }

  /** Pushed to a player whenever their balance changes. */
  public record WalletBalance(long balance) {
  }
}
