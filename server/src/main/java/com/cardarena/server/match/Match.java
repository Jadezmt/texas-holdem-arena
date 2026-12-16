package com.cardarena.server.match;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A finished match. Written once when the last hand ends and never updated. */
@Entity
@Table(name = "matches")
public class Match {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "room_code", nullable = false, length = 8)
  private String roomCode;

  @Column(name = "room_name", nullable = false, length = 30)
  private String roomName;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  private MatchVariant variant;

  /** Hands played. */
  @Column(nullable = false)
  private int hands;

  @Column(name = "player_count", nullable = false)
  private int playerCount;

  @Column(name = "big_blind", nullable = false)
  private int bigBlind;

  /** The serialized list of hand results, stored as a PostgreSQL {@code jsonb} document. */
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "hand_log", nullable = false, columnDefinition = "jsonb")
  private String handLog;

  @Column(name = "started_at", nullable = false)
  private Instant startedAt;

  @Column(name = "finished_at", nullable = false)
  private Instant finishedAt;

  @OneToMany(mappedBy = "match", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderBy("placement ASC, id ASC")
  private List<MatchParticipant> participants = new ArrayList<>();

  protected Match() {
    // for JPA
  }

  public Match(String roomCode, String roomName, int hands, int bigBlind, String handLog,
      Instant startedAt, Instant finishedAt) {
    this.roomCode = roomCode;
    this.roomName = roomName;
    this.variant = MatchVariant.HOLDEM;
    this.hands = hands;
    this.bigBlind = bigBlind;
    this.handLog = handLog;
    this.startedAt = startedAt;
    this.finishedAt = finishedAt;
  }

  public void addParticipant(MatchParticipant participant) {
    participant.setMatch(this);
    participants.add(participant);
    playerCount = participants.size();
  }

  public Long getId() {
    return id;
  }

  public String getRoomCode() {
    return roomCode;
  }

  public String getRoomName() {
    return roomName;
  }

  public MatchVariant getVariant() {
    return variant;
  }

  public int getHands() {
    return hands;
  }

  public int getPlayerCount() {
    return playerCount;
  }

  public int getBigBlind() {
    return bigBlind;
  }

  public String getHandLog() {
    return handLog;
  }

  public Instant getStartedAt() {
    return startedAt;
  }

  public Instant getFinishedAt() {
    return finishedAt;
  }

  public List<MatchParticipant> getParticipants() {
    return participants;
  }
}
