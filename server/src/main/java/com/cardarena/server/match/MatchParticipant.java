package com.cardarena.server.match;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** One player's line in a finished match. */
@Entity
@Table(name = "match_participants")
public class MatchParticipant {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "match_id", nullable = false)
  private Match match;

  /** Null for bots. */
  @Column(name = "user_id")
  private Long userId;

  @Column(name = "display_name", nullable = false, length = 24)
  private String displayName;

  @Column(nullable = false)
  private boolean bot;

  @Column(nullable = false)
  private int placement;

  /** Chips won (positive) or lost (negative) over the match. */
  @Column(name = "net_chips", nullable = false)
  private int netChips;

  @Column(name = "rating_before")
  private Integer ratingBefore;

  @Column(name = "rating_after")
  private Integer ratingAfter;

  protected MatchParticipant() {
    // for JPA
  }

  public MatchParticipant(Long userId, String displayName, boolean bot, int placement,
      int netChips, Integer ratingBefore, Integer ratingAfter) {
    this.userId = userId;
    this.displayName = displayName;
    this.bot = bot;
    this.placement = placement;
    this.netChips = netChips;
    this.ratingBefore = ratingBefore;
    this.ratingAfter = ratingAfter;
  }

  void setMatch(Match match) {
    this.match = match;
  }

  public Long getId() {
    return id;
  }

  public Match getMatch() {
    return match;
  }

  public Long getUserId() {
    return userId;
  }

  public String getDisplayName() {
    return displayName;
  }

  public boolean isBot() {
    return bot;
  }

  public int getPlacement() {
    return placement;
  }

  public int getNetChips() {
    return netChips;
  }

  public Integer getRatingBefore() {
    return ratingBefore;
  }

  public Integer getRatingAfter() {
    return ratingAfter;
  }
}
