package com.cardarena.server.wallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cardarena.server.support.IntegrationTest;
import com.cardarena.server.wallet.WalletService.Movement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** The chip ledger against real PostgreSQL: its guarantees are about what the database does. */
class WalletServiceIT extends IntegrationTest {

  @Autowired
  private WalletService wallet;

  private long ledgerSum(long userId) {
    return ledgerOf(userId).stream().mapToLong(LedgerRow::amount).sum();
  }

  @Test
  void aNewPlayerStartsWithTheSignUpBonusOnTheLedger() {
    Account account = register("wnew");

    assertThat(balanceOf(account.id())).isEqualTo(1000);
    assertThat(ledgerOf(account.id())).singleElement().satisfies(row -> {
      assertThat(row.type()).isEqualTo("SIGNUP_BONUS");
      assertThat(row.amount()).isEqualTo(1000);
      assertThat(row.balanceAfter()).isEqualTo(1000);
    });
    assertThat(wallet.open(account.id())).as("opening twice grants the bonus once")
        .isEqualTo(1000);

    Response response = get("/api/wallet", account.token());
    assertThat(response.status()).isEqualTo(200);
    assertThat(response.body().get("balance").asLong()).isEqualTo(1000);
    assertThat(response.body().get("dailyBonusAvailable").asBoolean()).isTrue();
    JsonNode entry = response.body().get("transactions").get(0);
    assertThat(entry.get("type").asString()).isEqualTo("SIGNUP_BONUS");
    assertThat(entry.get("amount").asLong()).isEqualTo(1000);
    assertThat(entry.get("balanceAfter").asLong()).isEqualTo(1000);
    assertThat(entry.get("createdAt").asString()).isNotBlank();
    assertThat(get("/api/wallet", null).status()).isEqualTo(401);
  }

  @Test
  void concurrentDebitsCanNeverOverdrawAWallet() throws Exception {
    Account account = register("wrace");
    int attempts = 20;
    AtomicInteger succeeded = new AtomicInteger();
    AtomicInteger refused = new AtomicInteger();
    CountDownLatch go = new CountDownLatch(1);

    try (ExecutorService executor = Executors.newFixedThreadPool(attempts)) {
      List<Future<?>> debits = new ArrayList<>();
      for (int i = 0; i < attempts; i++) {
        String matchKey = "race-" + account.id() + "-" + i;
        debits.add(executor.submit(() -> {
          go.await();
          try {
            wallet.buyIn(matchKey, List.of(account.id()), 100);
            succeeded.incrementAndGet();
          } catch (InsufficientChipsException e) {
            refused.incrementAndGet();
          }
          return null;
        }));
      }
      go.countDown();
      for (Future<?> debit : debits) {
        debit.get(30, TimeUnit.SECONDS);
      }
    }

    // 1,000 chips cover exactly ten buy-ins of 100, however the twenty requests interleave.
    assertThat(succeeded).hasValue(10);
    assertThat(refused).hasValue(10);
    assertThat(balanceOf(account.id())).isZero();
    assertThat(ledgerOf(account.id())).hasSize(11)
        .allSatisfy(row -> assertThat(row.balanceAfter()).isNotNegative());
    assertThat(ledgerSum(account.id())).isEqualTo(balanceOf(account.id()));
  }

  @Test
  void aBatchIsAppliedToEveryWalletOrToNone() {
    Account rich = register("wrich");
    Account poor = register("wpoor");
    wallet.buyIn("drain-" + poor.id(), List.of(poor.id()), 950);

    assertThatThrownBy(() -> wallet.buyIn("both", List.of(rich.id(), poor.id()), 100))
        .isInstanceOfSatisfying(InsufficientChipsException.class, e -> {
          assertThat(e.userId()).isEqualTo(poor.id());
          assertThat(e.needed()).isEqualTo(100);
          assertThat(e.available()).isEqualTo(50);
        });

    assertThat(balanceOf(rich.id())).as("the affordable half was rolled back too")
        .isEqualTo(1000);
    assertThat(ledgerOf(rich.id())).hasSize(1);
    assertThat(balanceOf(poor.id())).isEqualTo(50);
  }

  @Test
  void replayingAMovementChangesNothing() {
    Account account = register("wreplay");
    String matchKey = "replay-" + account.id();

    Map<Long, Long> first = wallet.buyIn(matchKey, List.of(account.id()), 90);
    Map<Long, Long> again = wallet.buyIn(matchKey, List.of(account.id()), 90);
    wallet.payout(matchKey, Map.of(account.id(), 120L));
    Map<Long, Long> paidAgain = wallet.payout(matchKey, Map.of(account.id(), 120L));

    assertThat(first).containsEntry(account.id(), 910L);
    assertThat(again).as("a replay reports the balance but does not debit again")
        .containsEntry(account.id(), 910L);
    assertThat(paidAgain).containsEntry(account.id(), 1030L);
    assertThat(balanceOf(account.id())).isEqualTo(1030);
    assertThat(ledgerOf(account.id())).extracting(LedgerRow::type)
        .containsExactly("SIGNUP_BONUS", "BUY_IN", "PAYOUT");
    assertThat(ledgerSum(account.id())).isEqualTo(1030);
  }

  @Test
  void aPayoutOfNothingIsStillRecordedSoEveryBuyInHasItsPayout() {
    Account account = register("wzero");
    String matchKey = "zero-" + account.id();
    wallet.buyIn(matchKey, List.of(account.id()), 90);

    wallet.payout(matchKey, Map.of(account.id(), 0L));

    assertThat(balanceOf(account.id())).isEqualTo(910);
    assertThat(ledgerOf(account.id())).last().satisfies(row -> {
      assertThat(row.type()).isEqualTo("PAYOUT");
      assertThat(row.amount()).isZero();
    });
  }

  @Test
  void theDailyBonusCanBeClaimedOncePerDay() {
    Account account = register("wdaily");

    Response claimed = post("/api/wallet/daily-bonus", account.token(), null);
    Response again = post("/api/wallet/daily-bonus", account.token(), null);

    assertThat(claimed.status()).isEqualTo(200);
    assertThat(claimed.body().get("balance").asLong()).isEqualTo(1200);
    assertThat(claimed.body().get("dailyBonusAvailable").asBoolean()).isFalse();
    assertThat(claimed.body().get("transactions").get(0).get("type").asString())
        .isEqualTo("DAILY_BONUS");
    assertThat(again.status()).isEqualTo(409);
    assertThat(again.body().get("detail").asString()).contains("already claimed");
    assertThat(balanceOf(account.id())).isEqualTo(1200);
    assertThat(get("/api/users/me", account.token()).body().get("chips").asLong())
        .isEqualTo(1200);
  }

  @Test
  void aBuyInLeftBehindByACrashIsRefundedExactlyOnce() {
    Account account = register("wcrash");
    String matchKey = "crashed-" + account.id();
    wallet.buyIn(matchKey, List.of(account.id()), 300);
    assertThat(balanceOf(account.id())).isEqualTo(700);

    // What startup does after the server died with this match still in memory.
    assertThat(wallet.refundOrphanedBuyIns()).isGreaterThanOrEqualTo(1);

    assertThat(balanceOf(account.id())).isEqualTo(1000);
    assertThat(ledgerOf(account.id())).last().satisfies(row -> {
      assertThat(row.type()).isEqualTo("PAYOUT");
      assertThat(row.reference()).isEqualTo(matchKey);
      assertThat(row.amount()).isEqualTo(300);
      assertThat(row.memo()).isEqualTo("refund");
    });

    // Running recovery again, or a late payout for the same match, must not pay twice.
    wallet.refundOrphanedBuyIns();
    wallet.payout(matchKey, Map.of(account.id(), 450L));

    assertThat(balanceOf(account.id())).isEqualTo(1000);
    assertThat(ledgerOf(account.id())).hasSize(3);
  }

  @Test
  void aSettledMatchIsLeftAloneByRecovery() {
    Account account = register("wdone");
    String matchKey = "settled-" + account.id();
    wallet.buyIn(matchKey, List.of(account.id()), 300);
    wallet.payout(matchKey, Map.of(account.id(), 250L));

    wallet.refundOrphanedBuyIns();

    assertThat(balanceOf(account.id())).isEqualTo(950);
    assertThat(ledgerOf(account.id())).extracting(LedgerRow::memo).containsOnlyNulls();
  }

  @Test
  void batchesThatShareWalletsInOppositeOrderDoNotDeadlock() throws Exception {
    Account first = register("wlock");
    Account second = register("wlock");
    int rounds = 40;

    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      Future<?> forwards = executor.submit(() -> {
        for (int i = 0; i < rounds; i++) {
          wallet.apply(List.of(move(first, "fwd-" + i, -1), move(second, "fwd-" + i, -1)));
        }
      });
      Future<?> backwards = executor.submit(() -> {
        for (int i = 0; i < rounds; i++) {
          wallet.apply(List.of(move(second, "bwd-" + i, -1), move(first, "bwd-" + i, -1)));
        }
      });
      forwards.get(30, TimeUnit.SECONDS);
      backwards.get(30, TimeUnit.SECONDS);
    }

    assertThat(balanceOf(first.id())).isEqualTo(1000 - 2 * rounds);
    assertThat(balanceOf(second.id())).isEqualTo(1000 - 2 * rounds);
    assertThat(ledgerSum(first.id())).isEqualTo(balanceOf(first.id()));
    // Settle these so they are not mistaken for crashed matches by other tests' recovery.
    for (int i = 0; i < rounds; i++) {
      for (String key : List.of("fwd-" + i, "bwd-" + i)) {
        wallet.payout(key + "-" + first.id(), Map.of(first.id(), 0L, second.id(), 0L));
      }
    }
  }

  private static Movement move(Account account, String key, long amount) {
    return new Movement(account.id(), LedgerType.BUY_IN, key + "-" + account.id(), amount, null);
  }
}
