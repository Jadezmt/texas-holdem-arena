package com.cardarena.server.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/** A registered player and their lifetime statistics. */
@Entity
@Table(name = "users")
public class User {

  public static final int INITIAL_RATING = 1000;

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, length = 16)
  private String username;

  @Column(name = "password_hash", nullable = false, length = 72)
  private String passwordHash;

  @Column(nullable = false)
  private int rating = INITIAL_RATING;

  @Column(name = "games_played", nullable = false)
  private int gamesPlayed;

  @Column(name = "games_won", nullable = false)
  private int gamesWon;

  /** Optimistic lock: two matches can never silently overwrite each other's rating update. */
  @Version
  private long version;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  protected User() {
    // for JPA
  }

  public User(String username, String passwordHash, Instant createdAt) {
    this.username = username;
    this.passwordHash = passwordHash;
    this.createdAt = createdAt;
  }

  /** Applies the result of one finished match. */
  public void recordMatch(int newRating, boolean won) {
    this.rating = newRating;
    this.gamesPlayed++;
    if (won) {
      this.gamesWon++;
    }
  }

  public Long getId() {
    return id;
  }

  public String getUsername() {
    return username;
  }

  public String getPasswordHash() {
    return passwordHash;
  }

  public int getRating() {
    return rating;
  }

  public int getGamesPlayed() {
    return gamesPlayed;
  }

  public int getGamesWon() {
    return gamesWon;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
