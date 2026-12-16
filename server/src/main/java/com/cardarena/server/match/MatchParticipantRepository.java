package com.cardarena.server.match;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MatchParticipantRepository extends JpaRepository<MatchParticipant, Long> {

  /** A player's matches, newest first, with each match fetched in the same query. */
  @EntityGraph(attributePaths = "match")
  Page<MatchParticipant> findByUserIdOrderByMatchIdDesc(Long userId, Pageable pageable);
}
