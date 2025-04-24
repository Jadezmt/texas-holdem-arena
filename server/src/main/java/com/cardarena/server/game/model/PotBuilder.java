package com.cardarena.server.game.model;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * Splits the chips of a hand into a main pot and side pots.
 *
 * <p>A seat can only win from each opponent as much as it put in itself. So the chips are
 * cut into layers at every distinct amount a seat still in the hand has committed: the
 * first layer is contested by everyone still in, the next only by those who put in more,
 * and so on. Chips from seats that folded stay in whichever layers they reached.
 */
public final class PotBuilder {

  private PotBuilder() {
  }

  /**
   * What one seat put into the hand.
   *
   * @param seat      the seat's index at the table
   * @param committed chips put in over the whole hand
   * @param folded    whether the seat gave up its claim
   */
  public record Stake(int seat, int committed, boolean folded) {
  }

  /**
   * @param amount   chips in this pot
   * @param eligible indexes of the seats that can win it, in the order they were given
   */
  public record Pot(int amount, List<Integer> eligible) {
  }

  /**
   * Builds the pots for a hand. Every chip committed ends up in exactly one pot, so the pot
   * amounts always add up to the stakes.
   *
   * @return the main pot first, then side pots; empty when nobody still in has chips at stake
   */
  public static List<Pot> build(List<Stake> stakes) {
    TreeSet<Integer> levels = new TreeSet<>();
    for (Stake stake : stakes) {
      if (!stake.folded() && stake.committed() > 0) {
        levels.add(stake.committed());
      }
    }
    List<Pot> pots = new ArrayList<>();
    int previous = 0;
    for (int level : levels) {
      int amount = 0;
      List<Integer> eligible = new ArrayList<>();
      for (Stake stake : stakes) {
        amount += Math.min(stake.committed(), level) - Math.min(stake.committed(), previous);
        if (!stake.folded() && stake.committed() >= level) {
          eligible.add(stake.seat());
        }
      }
      pots.add(new Pot(amount, List.copyOf(eligible)));
      previous = level;
    }
    // A seat that folds on its turn has never put in more than every seat still in. One
    // folded out of turn - its player walked out after betting - can have; those chips are
    // dead money and join the last pot.
    int stranded = 0;
    for (Stake stake : stakes) {
      stranded += Math.max(0, stake.committed() - previous);
    }
    if (stranded > 0 && !pots.isEmpty()) {
      Pot last = pots.remove(pots.size() - 1);
      pots.add(new Pot(last.amount() + stranded, last.eligible()));
    }
    return pots;
  }
}
