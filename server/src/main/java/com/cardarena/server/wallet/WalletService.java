package com.cardarena.server.wallet;

import com.cardarena.server.common.ApiException;
import com.cardarena.server.wallet.WalletDtos.TransactionView;
import com.cardarena.server.wallet.WalletDtos.WalletView;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Chip balances and the ledger behind them.
 *
 * <h2>How a balance stays correct</h2>
 * <ul>
 *   <li><b>One writer at a time per wallet.</b> Every change first takes a row lock on the
 *       wallets it touches ({@code SELECT ... FOR UPDATE}), so two concurrent debits cannot
 *       both read the same balance and overdraw it. Locks are always taken in ascending
 *       user id order, so two batches that share players cannot deadlock.</li>
 *   <li><b>Each movement happens once.</b> A movement is identified by
 *       {@code (user, type, reference)}; replaying one that is already in the ledger is a
 *       no-op. Retries are therefore safe, and a match cannot be paid out twice.</li>
 *   <li><b>All or nothing.</b> A batch runs in one transaction. If any wallet in it would go
 *       negative, none of the batch is applied.</li>
 *   <li><b>The ledger is the audit trail.</b> Rows are only ever inserted, and a wallet's
 *       balance always equals the sum of its ledger amounts.</li>
 * </ul>
 *
 * <p>This service talks SQL directly instead of going through JPA entities: balances are
 * only ever changed by statements that run under the row lock, so a stale in-memory copy
 * can never be flushed over a newer value.
 */
@Service
public class WalletService {

  public static final long SIGNUP_BONUS = 1000;
  public static final long DAILY_BONUS = 200;
  static final String SIGNUP_REFERENCE = "signup";
  static final String REFUND_MEMO = "refund";
  private static final int RECENT_TRANSACTIONS = 20;
  private static final Logger log = LoggerFactory.getLogger(WalletService.class);

  private final JdbcClient jdbc;
  private final Clock clock;

  public WalletService(JdbcClient jdbc, Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock;
  }

  /**
   * One change to one wallet.
   *
   * @param reference what the movement belongs to; with user and type it makes the movement
   *                  unique
   * @param amount    signed; negative takes chips out of the wallet
   */
  public record Movement(long userId, LedgerType type, String reference, long amount, String memo) {
  }

  /** What a batch did: every touched wallet's balance, and how many movements were new. */
  private record Applied(Map<Long, Long> balances, int newMovements) {
  }

  // --- Commands --------------------------------------------------------------------------

  /** Creates a new player's wallet with the sign-up bonus. Safe to call more than once. */
  @Transactional
  public long open(long userId) {
    jdbc.sql("insert into wallets (user_id, balance) values (:userId, 0) on conflict do nothing")
        .param("userId", userId)
        .update();
    return apply(List.of(new Movement(
        userId, LedgerType.SIGNUP_BONUS, SIGNUP_REFERENCE, SIGNUP_BONUS, null))).get(userId);
  }

  /**
   * Moves a match's buy-in out of every player's wallet, or out of nobody's.
   *
   * @throws InsufficientChipsException naming the first player who cannot afford it
   */
  @Transactional
  public Map<Long, Long> buyIn(String matchKey, Collection<Long> userIds, long amount) {
    return apply(userIds.stream()
        .map(userId -> new Movement(userId, LedgerType.BUY_IN, matchKey, -amount, null))
        .toList());
  }

  /**
   * Returns chips from a table to its players. A payout of zero is still recorded, so that
   * every buy-in has a matching payout.
   */
  @Transactional
  public Map<Long, Long> payout(String matchKey, Map<Long, Long> amountsByUserId) {
    return apply(amountsByUserId.entrySet().stream()
        .map(e -> new Movement(e.getKey(), LedgerType.PAYOUT, matchKey, e.getValue(), null))
        .toList());
  }

  /** Grants today's free chips, once per UTC day. */
  @Transactional
  public WalletView claimDailyBonus(long userId) {
    Applied applied = applyBatch(List.of(new Movement(
        userId, LedgerType.DAILY_BONUS, today().toString(), DAILY_BONUS, null)));
    if (applied.newMovements() == 0) {
      throw ApiException.conflict("You have already claimed today's bonus. Come back tomorrow.");
    }
    return view(userId);
  }

  /**
   * Applies a batch of movements atomically and idempotently.
   *
   * @return the balance of every wallet named in the batch, after the batch
   * @throws InsufficientChipsException if any wallet would go negative; nothing is applied
   */
  @Transactional
  public Map<Long, Long> apply(List<Movement> movements) {
    return applyBatch(movements).balances();
  }

  private Applied applyBatch(List<Movement> movements) {
    if (movements.isEmpty()) {
      return new Applied(Map.of(), 0);
    }
    Map<Long, Long> balances = lockWallets(
        movements.stream().map(Movement::userId).distinct().sorted().toList());
    int newMovements = 0;
    for (Movement movement : movements) {
      Long balance = balances.get(movement.userId());
      if (balance == null) {
        throw new IllegalStateException("User " + movement.userId() + " has no wallet");
      }
      if (alreadyApplied(movement.userId(), movement.type(), movement.reference())) {
        continue;
      }
      long next = balance + movement.amount();
      if (next < 0) {
        throw new InsufficientChipsException(movement.userId(), -movement.amount(), balance);
      }
      jdbc.sql("""
              insert into chip_transactions (user_id, type, reference, amount, balance_after, memo)
              values (:userId, :type, :reference, :amount, :balanceAfter, :memo)
              """)
          .param("userId", movement.userId())
          .param("type", movement.type().name())
          .param("reference", movement.reference())
          .param("amount", movement.amount())
          .param("balanceAfter", next)
          .param("memo", movement.memo())
          .update();
      jdbc.sql("update wallets set balance = :balance, updated_at = :now where user_id = :userId")
          .param("balance", next)
          .param("now", Timestamp.from(clock.instant()))
          .param("userId", movement.userId())
          .update();
      balances.put(movement.userId(), next);
      newMovements++;
    }
    return new Applied(balances, newMovements);
  }

  /**
   * Row-locks the wallets, lowest user id first, and returns their balances. Holding these
   * locks until commit is what serialises all changes to one wallet.
   */
  private Map<Long, Long> lockWallets(List<Long> sortedUserIds) {
    Map<Long, Long> balances = new LinkedHashMap<>();
    jdbc.sql("""
            select user_id, balance from wallets
            where user_id in (:userIds)
            order by user_id
            for update
            """)
        .param("userIds", sortedUserIds)
        .query(rs -> {
          balances.put(rs.getLong("user_id"), rs.getLong("balance"));
        });
    return balances;
  }

  private boolean alreadyApplied(long userId, LedgerType type, String reference) {
    return jdbc.sql("""
            select exists (select 1 from chip_transactions
                           where user_id = :userId and type = :type and reference = :reference)
            """)
        .param("userId", userId)
        .param("type", type.name())
        .param("reference", reference)
        .query(Boolean.class)
        .single();
  }

  // --- Recovery --------------------------------------------------------------------------

  /** Runs the orphan refund once the application is up. */
  @EventListener(ApplicationReadyEvent.class)
  @Transactional
  public void refundOrphanedBuyInsOnStartup() {
    int refunded = refundOrphanedBuyIns();
    if (refunded > 0) {
      log.warn("Refunded {} buy-ins left behind by matches that never finished", refunded);
    }
  }

  /**
   * Returns the buy-in of every match that was started but never paid out.
   *
   * <p>Chips on a table live in server memory while a match runs. If the server stops
   * mid-match those chips would be stranded, so on startup every buy-in without a payout is
   * refunded in full. The refund is itself a {@link LedgerType#PAYOUT} for the same match
   * key, so it shares the "pay once" guarantee: a refund and a normal payout for one match
   * can never both be applied.
   *
   * <p><b>Single-node assumption:</b> this treats every unpaid buy-in as abandoned, which is
   * only true when this is the one server running matches. With several game servers the
   * query would have to be limited to the buy-ins owned by the instance that restarted.
   *
   * @return how many buy-ins were refunded
   */
  @Transactional
  public int refundOrphanedBuyIns() {
    List<Movement> refunds = jdbc.sql("""
            select b.user_id, b.reference, -b.amount as amount
            from chip_transactions b
            where b.type = 'BUY_IN'
              and not exists (select 1 from chip_transactions p
                              where p.user_id = b.user_id
                                and p.type = 'PAYOUT'
                                and p.reference = b.reference)
            order by b.id
            """)
        .query((rs, rowNum) -> new Movement(rs.getLong("user_id"), LedgerType.PAYOUT,
            rs.getString("reference"), rs.getLong("amount"), REFUND_MEMO))
        .list();
    return applyBatch(new ArrayList<>(refunds)).newMovements();
  }

  // --- Queries ---------------------------------------------------------------------------

  /** The player's balance, or zero if they have no wallet. */
  @Transactional(readOnly = true)
  public long balance(long userId) {
    return jdbc.sql("select balance from wallets where user_id = :userId")
        .param("userId", userId)
        .query(Long.class)
        .optional()
        .orElse(0L);
  }

  @Transactional(readOnly = true)
  public WalletView view(long userId) {
    List<TransactionView> transactions = jdbc.sql("""
            select id, type, amount, balance_after, memo, created_at
            from chip_transactions
            where user_id = :userId
            order by id desc
            limit :limit
            """)
        .param("userId", userId)
        .param("limit", RECENT_TRANSACTIONS)
        .query((rs, rowNum) -> new TransactionView(rs.getLong("id"),
            LedgerType.valueOf(rs.getString("type")), rs.getLong("amount"),
            rs.getLong("balance_after"), rs.getString("memo"),
            rs.getTimestamp("created_at").toInstant()))
        .list();
    boolean bonusAvailable =
        !alreadyApplied(userId, LedgerType.DAILY_BONUS, today().toString());
    return new WalletView(balance(userId), bonusAvailable, transactions);
  }

  private LocalDate today() {
    return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
  }
}
